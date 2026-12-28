package com.playmusic63.offline.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.databinding.ActivityMainBinding
import com.playmusic63.offline.ui.adapters.CardGridAdapter
import com.playmusic63.offline.ui.adapters.CardModel
import com.playmusic63.offline.ui.adapters.TrackAdapter

class MainActivity : AppCompatActivity(), PlaybackService.Listener {

    private lateinit var binding: ActivityMainBinding
    private var service: PlaybackService? = null
    private var bound = false
    private var currentScreen = "listen_now"
    private var currentLibTab = 0 // 0=PLAYLISTS, 1=ARTISTS, 2=ALBUMS, 3=SONGS, 4=GENRES
    private var searchMode = false

    private val repo get() = PlayMusicApp.instance.repository

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as PlaybackService.LocalBinder).getService()
            bound = true
            service?.addListener(this@MainActivity)
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service?.removeListener(this@MainActivity)
            service = null
            bound = false
        }
    }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        var added = 0
        uris.forEach { uri -> if (repo.importSafUri(uri) != null) added++ }
        if (added > 0) {
            Toast.makeText(this, "Imported $added offline track(s)", Toast.LENGTH_SHORT).show()
            refreshDrawerStats()
            renderCurrentScreen()
        }
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        repo.reloadAll(includeMediaStore = true)
        refreshDrawerStats()
        renderCurrentScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowInsetsHelper.applySystemBarPadding(
            root = binding.drawerLayout,
            topView = binding.appBar,
            bottomView = binding.miniPlayer,
            applyHorizontalOnRoot = true
        )
        WindowInsetsHelper.applyTopInset(binding.navigationView.getHeaderView(0))
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.contentHost) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            (v.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(60) + bars.bottom
                v.layoutParams = lp
            }
            (binding.fabNewPlaylist.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(76) + bars.bottom
                binding.fabNewPlaylist.layoutParams = lp
            }
            insets
        }

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        val toggle = ActionBarDrawerToggle(
            this, binding.drawerLayout, binding.toolbar,
            R.string.app_name, R.string.app_name
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        // Exact GPM 6.0-6.3 Library Tab order: Playlists first!
        listOf(
            R.string.tab_playlists, R.string.tab_artists,
            R.string.tab_albums, R.string.tab_songs, R.string.tab_genres
        ).forEach { binding.tabLayout.addTab(binding.tabLayout.newTab().setText(it)) }

        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabReselected(tab: TabLayout.Tab?) {}
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabSelected(tab: TabLayout.Tab?) {
                currentLibTab = tab?.position ?: 0
                if (currentScreen == "library") renderCurrentScreen()
            }
        })

        binding.navigationView.setCheckedItem(R.id.nav_listen_now)
        binding.navigationView.setNavigationItemSelectedListener { item ->
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            when (item.itemId) {
                R.id.nav_listen_now -> { currentScreen = "listen_now"; renderCurrentScreen() }
                R.id.nav_recents -> { currentScreen = "recents"; renderCurrentScreen() }
                R.id.nav_library -> { currentScreen = "library"; renderCurrentScreen() }
                R.id.nav_mixes -> { currentScreen = "mixes"; renderCurrentScreen() }
                R.id.nav_import -> importPicker.launch(arrayOf("audio/*"))
                R.id.nav_equalizer -> startActivity(Intent(this, EqualizerActivity::class.java))
                R.id.nav_sleep_timer -> Dialogs.showSleepTimer(this, service)
                R.id.nav_settings -> { currentScreen = "settings"; renderCurrentScreen() }
            }
            true
        }

        binding.switchOfflineOnly.setOnCheckedChangeListener { sw, _ ->
            if (!sw.isChecked) {
                Toast.makeText(this, "Offline-only mode is always enabled", Toast.LENGTH_SHORT).show()
                sw.isChecked = true
            }
        }

        binding.btnEqTop.setOnClickListener { startActivity(Intent(this, EqualizerActivity::class.java)) }
        binding.btnSearch.setOnClickListener { toggleSearch() }
        binding.btnOverflow.setOnClickListener { showTopOverflow(it) }
        binding.fabNewPlaylist.setOnClickListener {
            Dialogs.showCreatePlaylist(this, emptyList()) { renderCurrentScreen() }
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                if (searchMode) renderSearch(s?.toString().orEmpty())
            }
        })

        binding.miniPlayer.setOnClickListener { startActivity(Intent(this, NowPlayingActivity::class.java)) }
        binding.btnMiniPlay.setOnClickListener { service?.togglePlayPause() }
        binding.btnMiniNext.setOnClickListener { service?.skipNext() }

        requestAudioPermissionIfNeeded()
        refreshDrawerStats()
        renderCurrentScreen()

        repo.onReady {
            runOnUiThread {
                refreshDrawerStats()
                if (!searchMode) renderCurrentScreen()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.drawerLayout.isDrawerOpen(GravityCompat.START) -> binding.drawerLayout.closeDrawer(GravityCompat.START)
                    searchMode -> toggleSearch()
                    currentScreen != "listen_now" -> {
                        currentScreen = "listen_now"
                        binding.navigationView.setCheckedItem(R.id.nav_listen_now)
                        renderCurrentScreen()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun requestAudioPermissionIfNeeded() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED)
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (perms.isNotEmpty()) permLauncher.launch(perms.toTypedArray())
    }

    private fun refreshDrawerStats() {
        val header = binding.navigationView.getHeaderView(0)
        val tv = header.findViewById<TextView>(R.id.tvDrawerStats)
        tv?.text = "Offline v6.3 UI · ${repo.allTracks.size} tracks · ${repo.getUserPlaylists().size} playlists"
    }

    private fun toggleSearch() {
        searchMode = !searchMode
        binding.tvToolbarTitle.visibility = if (searchMode) View.GONE else View.VISIBLE
        binding.etSearch.visibility = if (searchMode) View.VISIBLE else View.GONE
        binding.btnSearch.setImageResource(if (searchMode) R.drawable.ic_close else R.drawable.ic_search)
        if (searchMode) {
            binding.tabLayout.visibility = View.GONE
            binding.fabNewPlaylist.visibility = View.GONE
            binding.etSearch.requestFocus()
            renderSearch(binding.etSearch.text.toString())
        } else {
            binding.etSearch.setText("")
            renderCurrentScreen()
        }
    }

    private fun showTopOverflow(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Shuffle all")
            menu.add("Import audio files")
            menu.add("Rescan device storage")
            menu.add("Equalizer")
            menu.add("Sleep timer")
            menu.add("Settings")
            setOnMenuItemClickListener { m ->
                when (m.title.toString()) {
                    "Shuffle all" -> {
                        service?.playQueue(repo.buildLuckyMix(), 0, "Shuffled Library")
                        startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                    }
                    "Import audio files" -> importPicker.launch(arrayOf("audio/*"))
                    "Rescan device storage" -> {
                        repo.reloadAll(true); refreshDrawerStats(); renderCurrentScreen()
                        Toast.makeText(this@MainActivity, "Library scanned (${repo.allTracks.size} tracks)", Toast.LENGTH_SHORT).show()
                    }
                    "Equalizer" -> startActivity(Intent(this@MainActivity, EqualizerActivity::class.java))
                    "Sleep timer" -> Dialogs.showSleepTimer(this@MainActivity, service)
                    "Settings" -> { currentScreen = "settings"; renderCurrentScreen() }
                }
                true
            }
            show()
        }
    }

    private fun renderCurrentScreen() {
        searchMode = false
        binding.tvToolbarTitle.visibility = View.VISIBLE
        binding.etSearch.visibility = View.GONE
        binding.btnSearch.setImageResource(R.drawable.ic_search)
        binding.tabLayout.visibility = if (currentScreen == "library") View.VISIBLE else View.GONE
        binding.fabNewPlaylist.visibility = if (currentScreen == "library" && currentLibTab == 0) View.VISIBLE else View.GONE

        binding.tvToolbarTitle.text = when (currentScreen) {
            "listen_now" -> "Listen Now"
            "recents" -> "Recents"
            "library" -> "My Library"
            "mixes" -> "Offline Mixes"
            "settings" -> "Settings"
            else -> "PLAY"
        }

        when (currentScreen) {
            "listen_now" -> renderListenNow()
            "recents" -> renderRecents()
            "library" -> renderLibraryTab()
            "mixes" -> renderMixes()
            "settings" -> renderSettings()
        }
    }

    private fun showScrollMode() {
        binding.scrollView.visibility = View.VISIBLE
        binding.rvMainList.visibility = View.GONE
        binding.pageContainer.removeAllViews()
    }

    private fun showRecyclerMode(gridCols: Int) {
        binding.scrollView.visibility = View.GONE
        binding.rvMainList.visibility = View.VISIBLE
        binding.rvMainList.layoutManager = if (gridCols > 1) GridLayoutManager(this, gridCols) else LinearLayoutManager(this)
    }

    private fun addSectionHeader(text: String) {
        binding.pageContainer.addView(TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#F3F3F5"))
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(16), dp(18), dp(16), dp(8))
        })
    }

    private fun renderListenNow() {
        showScrollMode()
        // Iconic GPM "I'm Feeling Lucky" hero card
        val lucky = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_lucky_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(16), dp(14), dp(16), dp(4))
            }
            setOnClickListener {
                service?.playQueue(repo.buildLuckyMix(), 0, "I'm Feeling Lucky Mix")
                startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
            }
        }
        lucky.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_dice)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(14) }
        })
        lucky.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.feeling_lucky); setTextColor(Color.WHITE); textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "${repo.allTracks.size} offline tracks · instant smart mix"; setTextColor(Color.parseColor("#DDFFFFFF")); textSize = 12.5f
            })
        })
        binding.pageContainer.addView(lucky)

        addSectionHeader("Recent activity")
        val albums = repo.getAlbums()
        val albumGrid = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            layoutManager = GridLayoutManager(this@MainActivity, 2)
            isNestedScrollingEnabled = false
            setPadding(dp(7), 0, dp(7), 0)
            adapter = CardGridAdapter(
                albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                onClick = { DetailActivity.open(this@MainActivity, "album", it.id) },
                onPlay = { m ->
                    val alb = albums.find { it.name == m.id }
                    if (alb != null) { service?.playQueue(alb.tracks, 0, alb.name) }
                }
            )
        }
        binding.pageContainer.addView(albumGrid)

        addSectionHeader("Top tracks in your library")
        val top = repo.allTracks.sortedByDescending { it.playCount }
        val trackRv = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            layoutManager = LinearLayoutManager(this@MainActivity)
            isNestedScrollingEnabled = false
            adapter = TrackAdapter(
                top, service?.currentTrack()?.id,
                onClick = { _, pos ->
                    service?.playQueue(top, pos, "Top Tracks")
                    startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                },
                onMore = { t -> Dialogs.showTrackMenu(this@MainActivity, t, service) { renderCurrentScreen() } }
            )
        }
        binding.pageContainer.addView(trackRv)
    }

    private fun renderRecents() {
        showRecyclerMode(2)
        val albums = repo.getAlbums()
        binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
        binding.rvMainList.adapter = CardGridAdapter(
            albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
            onClick = { DetailActivity.open(this, "album", it.id) },
            onPlay = { m ->
                albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) }
            }
        )
    }

    private fun renderLibraryTab() {
        when (currentLibTab) {
            0 -> { // PLAYLISTS (Auto + User with 2x2 collage!)
                showRecyclerMode(2)
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                val autos = repo.getAutoPlaylists()
                val users = repo.getUserPlaylists()
                val cards = (autos + users).map { pl ->
                    val tracks = pl.trackIds.mapNotNull { repo.trackById(it) }
                    CardModel(
                        id = if (pl.isAuto) "auto:${pl.id}" else "pl:${pl.id}",
                        title = pl.name,
                        subtitle = "${pl.trackIds.size} songs" + if (pl.isAuto) " · Auto" else "",
                        fallbackRes = tracks.firstOrNull()?.fallbackArtRes ?: R.drawable.drawer_vinyl_bg,
                        collageTracks = tracks,
                        showMore = !pl.isAuto
                    )
                }
                binding.rvMainList.adapter = CardGridAdapter(
                    cards,
                    onClick = { m ->
                        val kind = if (m.id.startsWith("auto:")) "auto" else "playlist"
                        DetailActivity.open(this, kind, m.id.substringAfter(":"))
                    },
                    onPlay = { m ->
                        val id = m.id.substringAfter(":")
                        val pl = (autos + users).find { it.id == id } ?: return@CardGridAdapter
                        service?.playQueue(pl.trackIds.mapNotNull { repo.trackById(it) }, 0, pl.name)
                    },
                    onMore = { m ->
                        val pl = users.find { it.id == m.id.substringAfter(":") } ?: return@CardGridAdapter
                        Dialogs.showPlaylistMenu(this, pl, service) { renderCurrentScreen() }
                    }
                )
            }
            1 -> { // ARTISTS
                showRecyclerMode(2)
                val artists = repo.getArtists()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    artists.map { CardModel(it.name, it.name, "${it.albumCount} albums · ${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "artist", it.id) },
                    onPlay = { m -> artists.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            2 -> { // ALBUMS
                showRecyclerMode(2)
                val albums = repo.getAlbums()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "album", it.id) },
                    onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            3 -> { // SONGS
                showRecyclerMode(1)
                val songs = repo.allTracks.sortedBy { it.title }
                binding.rvMainList.setPadding(0, 0, 0, dp(88))
                binding.rvMainList.adapter = TrackAdapter(
                    songs, service?.currentTrack()?.id,
                    onClick = { _, pos ->
                        service?.playQueue(songs, pos, "All Songs")
                        startActivity(Intent(this, NowPlayingActivity::class.java))
                    },
                    onMore = { t -> Dialogs.showTrackMenu(this, t, service) { renderCurrentScreen() } }
                )
            }
            4 -> { // GENRES
                showRecyclerMode(2)
                val genres = repo.getGenres()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    genres.map { CardModel(it.name, it.name, "${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "genre", it.id) },
                    onPlay = { m -> genres.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
        }
    }

    private fun renderMixes() {
        showRecyclerMode(2)
        val genres = repo.getGenres()
        binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
        binding.rvMainList.adapter = CardGridAdapter(
            genres.map { CardModel(it.name, "${it.name} Radio", "Offline instant mix", it.artUri, it.fallbackArtRes) },
            onClick = { m ->
                val seed = repo.allTracks.firstOrNull { it.genre == m.id } ?: return@CardGridAdapter
                service?.playQueue(repo.buildOfflineMix(seed), 0, "${m.id} Radio")
                startActivity(Intent(this, NowPlayingActivity::class.java))
            },
            onPlay = { m ->
                val seed = repo.allTracks.firstOrNull { it.genre == m.id } ?: return@CardGridAdapter
                service?.playQueue(repo.buildOfflineMix(seed), 0, "${m.id} Radio")
            }
        )
    }

    private fun renderSearch(query: String) {
        showRecyclerMode(1)
        val q = query.trim().lowercase()
        val matches = if (q.isEmpty()) repo.allTracks else repo.allTracks.filter {
            "${it.title} ${it.artist} ${it.album} ${it.genre}".lowercase().contains(q)
        }
        binding.rvMainList.setPadding(0, 0, 0, dp(88))
        binding.rvMainList.adapter = TrackAdapter(
            matches, service?.currentTrack()?.id,
            onClick = { _, pos ->
                service?.playQueue(matches, pos, "Search")
                startActivity(Intent(this, NowPlayingActivity::class.java))
            },
            onMore = { t -> Dialogs.showTrackMenu(this, t, service) { renderSearch(query) } }
        )
    }

    private fun renderSettings() {
        showScrollMode()
        addSectionHeader("Appearance")
        val tintRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = "Dynamic Now Playing Tint"; setTextColor(Color.parseColor("#F3F3F5")); textSize = 14.5f })
                addView(TextView(this@MainActivity).apply { text = "Extract album-art palette colors on Now Playing"; setTextColor(Color.parseColor("#A9A9B2")); textSize = 12f })
            })
            addView(SwitchMaterial(this@MainActivity).apply {
                isChecked = PlayMusicApp.instance.db.dynamicTintEnabled
                setOnCheckedChangeListener { _, checked -> PlayMusicApp.instance.db.dynamicTintEnabled = checked }
            })
        }
        binding.pageContainer.addView(tintRow)

        addSectionHeader("Audio & Offline Library")
        val eqRow = TextView(this).apply {
            text = "Open 5-Band Equalizer & Bass Boost"
            setTextColor(Color.parseColor("#FF7043")); textSize = 14.5f
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { startActivity(Intent(this@MainActivity, EqualizerActivity::class.java)) }
        }
        val importRow = TextView(this).apply {
            text = "Import Local Audio Files (MP3, FLAC, M4A, WAV, OGG)"
            setTextColor(Color.parseColor("#F3F3F5")); textSize = 14.5f
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { importPicker.launch(arrayOf("audio/*")) }
        }
        val batteryRow = TextView(this).apply {
            text = "Keep Playing in Background (Battery Settings)"
            setTextColor(Color.parseColor("#FF7043")); textSize = 14.5f
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }.onFailure {
                    Toast.makeText(this@MainActivity, "Open App Info → Battery → Unrestricted", Toast.LENGTH_LONG).show()
                }
            }
        }
        val aboutRow = TextView(this).apply {
            text = "PLAY · Offline v6.3 UI · Zero internet permission · Zero ads"
            setTextColor(Color.parseColor("#A9A9B2")); textSize = 12.5f
            setPadding(dp(16), dp(18), dp(16), dp(14))
        }
        binding.pageContainer.addView(eqRow)
        binding.pageContainer.addView(importRow)
        binding.pageContainer.addView(batteryRow)
        binding.pageContainer.addView(aboutRow)
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, PlaybackService::class.java).apply { action = PlaybackService.ACTION_LOCAL_BIND }
        runCatching { startService(Intent(this, PlaybackService::class.java)) }
        bindService(intent, conn, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        super.onStop()
        if (bound) {
            service?.removeListener(this)
            unbindService(conn)
            bound = false
        }
    }

    private var lastMiniTrackId: String? = null

    override fun onPlaybackStateChanged() {
        runOnUiThread {
            val svc = service ?: return@runOnUiThread
            val t = svc.currentTrack() ?: return@runOnUiThread
            binding.tvMiniTitle.text = t.title
            binding.tvMiniArtist.text = t.artist
            if (lastMiniTrackId != null && lastMiniTrackId != t.id) {
                binding.ivMiniArt.animate().translationX(-28f).alpha(0.35f).setDuration(110L).withEndAction {
                    ArtworkLoader.loadInto(binding.ivMiniArt, t.artUri, t.fallbackArtRes)
                    binding.ivMiniArt.translationX = 28f
                    binding.ivMiniArt.animate().translationX(0f).alpha(1f).setDuration(180L).start()
                }.start()
            } else {
                ArtworkLoader.loadInto(binding.ivMiniArt, t.artUri, t.fallbackArtRes)
            }
            lastMiniTrackId = t.id
            binding.btnMiniPlay.setImageResource(if (svc.player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        }
    }

    override fun onProgressUpdate(positionMs: Long, durationMs: Long) {
        runOnUiThread {
            binding.miniProgress.progress = if (durationMs > 0) ((positionMs * 1000L) / durationMs).toInt() else 0
        }
    }

    override fun onSleepTimerChanged(remainingMs: Long?, endOfTrack: Boolean) {}

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
