package com.playmusic63.offline.ui

import android.Manifest
import android.annotation.SuppressLint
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.AppUpdater
import com.playmusic63.offline.data.RadioBrowserClient
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.databinding.ActivityMainBinding
import com.playmusic63.offline.ui.adapters.CardGridAdapter
import com.playmusic63.offline.ui.adapters.CardModel
import com.playmusic63.offline.ui.adapters.TrackAdapter
import kotlinx.coroutines.launch
import kotlin.math.abs

class MainActivity : AppCompatActivity(), PlaybackService.Listener {

    private lateinit var binding: ActivityMainBinding
    private var service: PlaybackService? = null
    private var bound = false
    private var currentScreen = "listen_now"
    private var currentLibTab = 0 // 0=PLAYLISTS, 1=ARTISTS, 2=ALBUMS, 3=SONGS, 4=GENRES, 5=FOLDERS
    private var searchMode = false

    // Live Radio state
    private var radioTabActive = false
    private var radioCategorySpec = "country:IN"
    private var radioStations: List<Track> = emptyList()
    private var radioLoading = false
    private var radioError: String? = null
    private var radioSearchText = ""

    private val repo get() = PlayMusicApp.instance.repository
    private val db get() = PlayMusicApp.instance.db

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
            Toast.makeText(this, "Imported $added local track(s)", Toast.LENGTH_SHORT).show()
            refreshDrawerStats()
            renderCurrentScreen()
        }
    }

    private val backupExportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(db.exportBackupJson())
            }
            Toast.makeText(this, "Backup saved successfully", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private val backupImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Empty file")
            val msg = db.importBackupJson(json)
            applyThemeColors()
            refreshDrawerStats()
            renderCurrentScreen()
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Restore failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private var openSongsAfterScan = false

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (repo.hasAudioPermission(this)) {
            scanDeviceAudio(navigateToSongs = openSongsAfterScan)
            openSongsAfterScan = false
        } else {
            openSongsAfterScan = false
            Toast.makeText(this, "Allow audio permission to scan device files", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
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
        ViewCompat.setOnApplyWindowInsetsListener(binding.contentHost) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(60) + bars.bottom
                v.layoutParams = lp
            }
            (binding.fabNewPlaylist.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(76) + bars.bottom
                binding.fabNewPlaylist.layoutParams = lp
            }
            insets
        }

        applyThemeColors()

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        val toggle = ActionBarDrawerToggle(
            this, binding.drawerLayout, binding.toolbar,
            R.string.app_name, R.string.app_name
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        // Classic GPM 6.x tab order + Folders!
        listOf(
            R.string.tab_playlists, R.string.tab_artists,
            R.string.tab_albums, R.string.tab_songs,
            R.string.tab_genres, R.string.tab_folders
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
                R.id.nav_import -> showScanOrImportDialog()
                R.id.nav_equalizer -> startActivity(Intent(this, EqualizerActivity::class.java))
                R.id.nav_sleep_timer -> Dialogs.showSleepTimer(this, service)
                R.id.nav_settings -> { currentScreen = "settings"; renderCurrentScreen() }
            }
            true
        }

        binding.switchOfflineOnly.setOnCheckedChangeListener { _, isChecked ->
            Toast.makeText(
                this,
                if (isChecked) "Showing local offline library" else "Live Radio unlocked in Mixes & Radio",
                Toast.LENGTH_SHORT
            ).show()
            if (!isChecked) {
                currentScreen = "mixes"
                radioTabActive = true
                renderCurrentScreen()
                if (radioStations.isEmpty()) loadRadioCategory(radioCategorySpec)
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

        // Mini-player tap to open Now Playing + SWIPE left/right to skip track!
        var downX = 0f
        var downY = 0f
        binding.miniPlayer.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; false }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    when {
                        abs(dx) > dp(56) && abs(dx) > abs(dy) -> {
                            if (dx < 0) service?.skipNext() else service?.skipPrevious()
                            true
                        }
                        dy < -dp(56) && abs(dy) > abs(dx) -> {
                            startActivity(Intent(this, NowPlayingActivity::class.java))
                            true
                        }
                        else -> false
                    }
                }
                else -> false
            }
        }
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
        checkForUpdates(manual = false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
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

    override fun onResume() {
        super.onResume()
        applyThemeColors()
        AppUpdater.resumePendingInstallIfPermitted(this)
    }

    private fun showScanOrImportDialog() {
        val options = arrayOf(
            "Scan all audio files on device",
            "Import specific audio files (file picker)"
        )
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Scan / Import Audio")
            .setItems(options) { _, which ->
                if (which == 0) triggerFullDeviceScan()
                else importPicker.launch(arrayOf("audio/*"))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun triggerFullDeviceScan() {
        if (!repo.hasAudioPermission(this)) {
            openSongsAfterScan = true
            requestAudioPermissionIfNeeded()
            return
        }
        scanDeviceAudio(navigateToSongs = true)
    }

    private fun scanDeviceAudio(navigateToSongs: Boolean) {
        Toast.makeText(this, "Scanning all audio files on device…", Toast.LENGTH_SHORT).show()
        repo.scanDeviceAsync { scannedLocal, _ ->
            refreshDrawerStats()
            if (navigateToSongs) {
                currentScreen = "library"
                currentLibTab = 3 // SONGS
                binding.navigationView.setCheckedItem(R.id.nav_library)
                binding.tabLayout.getTabAt(3)?.select()
            }
            renderCurrentScreen()
            val msg = if (scannedLocal > 0) {
                "Found $scannedLocal audio file(s) on device"
            } else {
                "No local audio files found — showing demo tracks"
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        if (!manual && !AppUpdater.shouldRunAutoCheck(db)) return
        if (manual) {
            Toast.makeText(this, "Checking for updates…", Toast.LENGTH_SHORT).show()
        }
        lifecycleScope.launch {
            val res = AppUpdater.fetchLatestUpdate(this@MainActivity)
            db.lastUpdateCheckMs = System.currentTimeMillis()
            res.onSuccess { info ->
                if (info != null) {
                    AppUpdater.showUpdateDialog(this@MainActivity, info) {
                        lifecycleScope.launch {
                            AppUpdater.downloadAndInstall(this@MainActivity, info)
                        }
                    }
                } else if (manual) {
                    val cur = AppUpdater.installedVersionName(this@MainActivity)
                    Toast.makeText(this@MainActivity, "You're up to date (PLAY v$cur)", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                if (manual) {
                    Toast.makeText(this@MainActivity, "Update check failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun applyThemeColors() {
        val bg = db.getWindowBgColorInt()
        val bar = if (db.amoledBlack) Color.BLACK else Color.parseColor("#1D1D20")
        val mini = if (db.amoledBlack) Color.parseColor("#0A0A0C") else Color.parseColor("#232327")
        val accent = db.getAccentColorInt()

        binding.drawerLayout.setBackgroundColor(bg)
        binding.contentHost.setBackgroundColor(bg)
        binding.appBar.setBackgroundColor(bar)
        binding.toolbar.setBackgroundColor(bar)
        binding.tabLayout.setBackgroundColor(bar)
        binding.tabLayout.setSelectedTabIndicatorColor(accent)
        binding.miniPlayer.setBackgroundColor(mini)
        binding.miniProgress.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        binding.fabNewPlaylist.backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        window.statusBarColor = bar
        window.navigationBarColor = mini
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
        val favCount = db.getFavoriteStations().size
        tv?.text = "${repo.allTracks.size} offline · ${repo.getUserPlaylists().size} playlists · $favCount radio ★"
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
            menu.add("Live Radio")
            menu.add("Listening stats (PLAY Replay)")
            menu.add("Scan all device audio")
            menu.add("Import audio files")
            menu.add("Smart filters…")
            menu.add("Equalizer")
            menu.add("Sleep timer")
            menu.add("Check for updates")
            menu.add("Settings")
            setOnMenuItemClickListener { m ->
                when (m.title.toString()) {
                    "Shuffle all" -> {
                        service?.playQueue(repo.buildLuckyMix(), 0, "Shuffled Library")
                        startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                    }
                    "Live Radio" -> {
                        currentScreen = "mixes"; radioTabActive = true; renderCurrentScreen()
                        if (radioStations.isEmpty()) loadRadioCategory(radioCategorySpec)
                    }
                    "Listening stats (PLAY Replay)" -> FeatureDialogs.showListeningStats(this@MainActivity)
                    "Scan all device audio" -> triggerFullDeviceScan()
                    "Import audio files" -> importPicker.launch(arrayOf("audio/*"))
                    "Smart filters…" -> FeatureDialogs.showSmartFiltersDialog(this@MainActivity) {
                        refreshDrawerStats(); renderCurrentScreen()
                    }
                    "Equalizer" -> startActivity(Intent(this@MainActivity, EqualizerActivity::class.java))
                    "Sleep timer" -> Dialogs.showSleepTimer(this@MainActivity, service)
                    "Check for updates" -> checkForUpdates(manual = true)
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
            "mixes" -> "Mixes & Radio"
            "settings" -> "Settings"
            else -> "PLAY"
        }

        when (currentScreen) {
            "listen_now" -> renderListenNow()
            "recents" -> renderRecents()
            "library" -> renderLibraryTab()
            "mixes" -> renderMixesAndRadio()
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
                text = "${repo.allTracks.size} offline tracks · tap Mixes & Radio for Live Radio"; setTextColor(Color.parseColor("#DDFFFFFF")); textSize = 12f
            })
        })
        binding.pageContainer.addView(lucky)

        addSectionHeader("Recent activity")
        val albums = repo.getAlbums()
        val albumGrid = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            layoutManager = GridLayoutManager(this@MainActivity, 2)
            isNestedScrollingEnabled = false
            setPadding(dp(7), 0, dp(7), 0)
            adapter = CardGridAdapter(
                albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                onClick = { DetailActivity.open(this@MainActivity, "album", it.id) },
                onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
            )
        }
        binding.pageContainer.addView(albumGrid)

        addSectionHeader("Top tracks in your library")
        val top = repo.allTracks.sortedByDescending { it.playCount }
        val trackRv = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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
            onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
        )
    }

    private fun renderLibraryTab() {
        when (currentLibTab) {
            0 -> {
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
            1 -> {
                showRecyclerMode(2)
                val artists = repo.getArtists()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    artists.map { CardModel(it.name, it.name, "${it.albumCount} albums · ${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "artist", it.id) },
                    onPlay = { m -> artists.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            2 -> {
                showRecyclerMode(2)
                val albums = repo.getAlbums()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "album", it.id) },
                    onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            3 -> {
                showRecyclerMode(1)
                val songs = repo.allTracks.sortedBy { it.title.lowercase() }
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
            4 -> {
                showRecyclerMode(2)
                val genres = repo.getGenres()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    genres.map { CardModel(it.name, it.name, "${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "genre", it.id) },
                    onPlay = { m -> genres.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            5 -> { // FOLDERS!
                showRecyclerMode(2)
                val folders = repo.getFolders()
                binding.rvMainList.setPadding(dp(7), dp(10), dp(7), dp(88))
                binding.rvMainList.adapter = CardGridAdapter(
                    folders.map { CardModel(it.name, it.name, "${it.tracks.size} songs · Folder", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "folder", it.id) },
                    onPlay = { m -> folders.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
        }
    }

    private fun loadRadioCategory(spec: String) {
        radioCategorySpec = spec
        radioError = null
        if (spec == "favorites") {
            radioLoading = false
            radioStations = db.getFavoriteStations()
            if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
            return
        }
        radioLoading = true
        if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
        lifecycleScope.launch {
            val res = RadioBrowserClient.fetchCategory(spec, limit = 30)
            radioLoading = false
            res.onSuccess {
                radioStations = it
                radioError = null
            }.onFailure {
                radioError = it.message ?: "No internet connection"
            }
            if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
        }
    }

    private fun searchRadio(query: String) {
        val q = query.trim()
        if (q.isEmpty()) { loadRadioCategory(radioCategorySpec); return }
        radioSearchText = q
        radioLoading = true
        radioError = null
        renderMixesAndRadio()
        lifecycleScope.launch {
            val res = RadioBrowserClient.searchStations(q, limit = 30)
            radioLoading = false
            res.onSuccess {
                radioStations = it
                radioError = null
            }.onFailure {
                radioError = it.message ?: "Unable to search stations"
            }
            if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
        }
    }

    private fun renderMixesAndRadio() {
        showScrollMode()
        val accent = db.getAccentColorInt()

        // Segmented toggle: OFFLINE MIXES | LIVE RADIO
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(6))
        }
        fun segBtn(label: String, active: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(if (active) Color.WHITE else Color.parseColor("#A9A9B2"))
            setBackgroundColor(if (active) accent else Color.parseColor("#242429"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener { onClick() }
        }
        seg.addView(segBtn("OFFLINE MIXES", !radioTabActive) {
            radioTabActive = false; renderMixesAndRadio()
        })
        seg.addView(segBtn("● LIVE RADIO", radioTabActive) {
            radioTabActive = true
            renderMixesAndRadio()
            if (radioStations.isEmpty() && !radioLoading) loadRadioCategory(radioCategorySpec)
        })
        binding.pageContainer.addView(seg)

        if (!radioTabActive) {
            addSectionHeader("Instant Offline Genre Mixes")
            val genres = repo.getGenres()
            val grid = RecyclerView(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                layoutManager = GridLayoutManager(this@MainActivity, 2)
                isNestedScrollingEnabled = false
                setPadding(dp(7), 0, dp(7), dp(12))
                adapter = CardGridAdapter(
                    genres.map { CardModel(it.name, "${it.name} Mix", "Offline instant radio", it.artUri, it.fallbackArtRes) },
                    onClick = { m ->
                        val seed = repo.allTracks.firstOrNull { it.genre == m.id } ?: return@CardGridAdapter
                        service?.playQueue(repo.buildOfflineMix(seed), 0, "${m.id} Mix")
                        startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                    },
                    onPlay = { m ->
                        val seed = repo.allTracks.firstOrNull { it.genre == m.id } ?: return@CardGridAdapter
                        service?.playQueue(repo.buildOfflineMix(seed), 0, "${m.id} Mix")
                    }
                )
            }
            binding.pageContainer.addView(grid)
            return
        }

        // LIVE RADIO UI (powered by Radio Browser — free & ad-free!)
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        val etRadio = EditText(this).apply {
            hint = "Search live radio (e.g. Mirchi, Lofi, BBC)…"
            setText(radioSearchText)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#888894"))
            setBackgroundColor(Color.parseColor("#232329"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
            textSize = 13.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        val btnGo = Button(this).apply {
            text = "Find"
            setTextColor(Color.WHITE)
            setBackgroundColor(accent)
            textSize = 12f
            setOnClickListener { searchRadio(etRadio.text.toString()) }
        }
        searchRow.addView(etRadio); searchRow.addView(btnGo)
        binding.pageContainer.addView(searchRow)

        // Horizontal category chips (India first, plus Hindi/Bollywood/Tamil/Telugu/Global/Favorites!)
        val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(4), dp(12), dp(8))
        }
        RadioBrowserClient.QUICK_CATEGORIES.forEach { (label, spec) ->
            val selected = spec == radioCategorySpec
            chipRow.addView(TextView(this).apply {
                text = if (spec == "favorites") "★ $label" else label
                textSize = 12f
                setTextColor(if (selected) Color.WHITE else Color.parseColor("#C6C6CE"))
                setBackgroundColor(if (selected) accent else Color.parseColor("#26262C"))
                setPadding(dp(13), dp(7), dp(13), dp(7))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(7)
                }
                setOnClickListener {
                    radioSearchText = ""
                    loadRadioCategory(spec)
                }
            })
        }
        chipScroll.addView(chipRow)
        binding.pageContainer.addView(chipScroll)

        if (radioLoading) {
            binding.pageContainer.addView(ProgressBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(40)
                }
            })
            binding.pageContainer.addView(TextView(this).apply {
                text = "Tuning Radio Browser stations…"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#A9A9B2"))
                setPadding(dp(16), dp(12), dp(16), dp(24))
            })
            return
        }

        if (radioError != null) {
            binding.pageContainer.addView(TextView(this).apply {
                text = "Could not load live stations ($radioError).\nYour offline library still works normally."
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E5A39B"))
                setPadding(dp(20), dp(28), dp(20), dp(10))
            })
            binding.pageContainer.addView(Button(this).apply {
                text = "Retry"
                setBackgroundColor(accent); setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                setOnClickListener { loadRadioCategory(radioCategorySpec) }
            })
            return
        }

        if (radioStations.isEmpty()) {
            binding.pageContainer.addView(TextView(this).apply {
                text = if (radioCategorySpec == "favorites") "No favorite stations saved yet.\nTap the ⋮ menu or 👍 on any live station to save it here."
                else "No matching stations found."
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#A9A9B2"))
                setPadding(dp(24), dp(36), dp(24), dp(24))
            })
            return
        }

        addSectionHeader("Live stations (${radioStations.size}) · Powered by Radio Browser")
        val stationCards = radioStations.map { s ->
            val fav = if (db.isFavoriteStation(s.id)) "★ " else ""
            CardModel(s.id, "${fav}${s.title}", "${s.format} · ${s.bitrate} · ${s.streamCountry}", s.artUri, s.fallbackArtRes, showMore = true)
        }
        val grid = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            layoutManager = GridLayoutManager(this@MainActivity, 2)
            isNestedScrollingEnabled = false
            setPadding(dp(7), 0, dp(7), dp(16))
            adapter = CardGridAdapter(
                stationCards,
                onClick = { m ->
                    val idx = radioStations.indexOfFirst { it.id == m.id }.coerceAtLeast(0)
                    service?.playQueue(radioStations, idx, "Live Radio")
                    startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                },
                onPlay = { m ->
                    val idx = radioStations.indexOfFirst { it.id == m.id }.coerceAtLeast(0)
                    service?.playQueue(radioStations, idx, "Live Radio")
                },
                onMore = { m ->
                    val st = radioStations.find { it.id == m.id } ?: return@CardGridAdapter
                    Dialogs.showTrackMenu(this@MainActivity, st, service) {
                        refreshDrawerStats()
                        renderMixesAndRadio()
                    }
                }
            )
        }
        binding.pageContainer.addView(grid)
    }

    private fun renderSearch(query: String) {
        showRecyclerMode(1)
        val q = query.trim().lowercase()
        val matches = if (q.isEmpty()) repo.allTracks else repo.allTracks.filter {
            "${it.title} ${it.artist} ${it.album} ${it.genre} ${it.folder}".lowercase().contains(q)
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

    private fun addSettingRow(title: String, subtitle: String, accentText: Boolean = false, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isClickable = true; isFocusable = true
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(if (accentText) db.getAccentColorInt() else Color.parseColor("#F3F3F5"))
                textSize = 14.5f
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextColor(Color.parseColor("#A9A9B2"))
                textSize = 12f
            })
        }
        binding.pageContainer.addView(row)
    }

    private fun renderSettings() {
        showScrollMode()
        addSectionHeader("Appearance")
        addSettingRow("Theme Accent Color", "Current: ${db.themeAccent.replaceFirstChar { it.uppercase() }}") {
            FeatureDialogs.showThemePicker(this) { applyThemeColors(); renderSettings() }
        }
        val amoledRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = "Pure AMOLED Black"; setTextColor(Color.parseColor("#F3F3F5")); textSize = 14.5f })
                addView(TextView(this@MainActivity).apply { text = "True #000000 background for OLED battery savings"; setTextColor(Color.parseColor("#A9A9B2")); textSize = 12f })
            })
            addView(SwitchMaterial(this@MainActivity).apply {
                isChecked = db.amoledBlack
                setOnCheckedChangeListener { _, checked -> db.amoledBlack = checked; applyThemeColors() }
            })
        }
        binding.pageContainer.addView(amoledRow)

        val tintRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = "Dynamic Now Playing Tint"; setTextColor(Color.parseColor("#F3F3F5")); textSize = 14.5f })
                addView(TextView(this@MainActivity).apply { text = "Extract album-art palette colors on Now Playing"; setTextColor(Color.parseColor("#A9A9B2")); textSize = 12f })
            })
            addView(SwitchMaterial(this@MainActivity).apply {
                isChecked = db.dynamicTintEnabled
                setOnCheckedChangeListener { _, checked -> db.dynamicTintEnabled = checked }
            })
        }
        binding.pageContainer.addView(tintRow)

        addSectionHeader("Audio & Playback")
        addSettingRow("Equalizer & Per-Output Profiles", "Separate EQ for Speaker, Wired, and Bluetooth", accentText = true) {
            startActivity(Intent(this, EqualizerActivity::class.java))
        }
        addSettingRow("Crossfade", if (db.crossfadeSec == 0) "Off (Gapless)" else "${db.crossfadeSec}s smooth volume ramp") {
            FeatureDialogs.showCrossfadeDialog(this)
        }
        addSettingRow("Playback Speed", "Current: ${db.playbackSpeed}×") {
            FeatureDialogs.showPlaybackSpeedDialog(this, service)
        }
        addSettingRow("Keep Playing in Background (Battery Settings)", "Set PLAY to Unrestricted for non-stop background audio", accentText = true) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                Toast.makeText(this, "Open App Info → Battery → Unrestricted", Toast.LENGTH_LONG).show()
            }
        }

        addSectionHeader("Library, Filters & Backup")
        addSettingRow(
            "Scan All Audio Files on Device",
            "Finds music, recordings, downloads, WhatsApp & Telegram audio and opens SONGS",
            accentText = true
        ) {
            triggerFullDeviceScan()
        }
        val filterMin = if (db.minDurationSec == 0) "All durations (0s min)" else "Min ${db.minDurationSec}s"
        val filterFolders = if (db.hiddenFolders.isEmpty()) "all folders visible" else "${db.hiddenFolders.size} hidden folders"
        val includeMode = if (db.includeAllAudioFiles) "all audio" else "music only"
        addSettingRow("Smart Library Filters", "$filterMin · $includeMode · $filterFolders") {
            FeatureDialogs.showSmartFiltersDialog(this) { refreshDrawerStats(); renderSettings() }
        }
        addSettingRow("Import Specific Audio Files", "MP3, FLAC, M4A, WAV, OGG, AAC, OPUS") {
            importPicker.launch(arrayOf("audio/*"))
        }
        addSettingRow("Listening Stats (PLAY Replay)", "Total plays, top artists, top tracks, unplayed gems") {
            FeatureDialogs.showListeningStats(this)
        }
        addSettingRow("Export Backup (.json)", "Save playlists, ratings, and favorite radio stations") {
            backupExportPicker.launch("play_backup_${System.currentTimeMillis()}.json")
        }
        addSettingRow("Restore Backup (.json)", "Restore from a previous PLAY backup file") {
            backupImportPicker.launch(arrayOf("application/json", "text/*"))
        }

        addSectionHeader("Updates & About")
        val autoUpdateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = "Auto-Check for Updates"; setTextColor(Color.parseColor("#F3F3F5")); textSize = 14.5f })
                addView(TextView(this@MainActivity).apply { text = "Check GitHub Releases automatically for new PLAY APKs"; setTextColor(Color.parseColor("#A9A9B2")); textSize = 12f })
            })
            addView(SwitchMaterial(this@MainActivity).apply {
                isChecked = db.autoCheckUpdates
                setOnCheckedChangeListener { _, checked -> db.autoCheckUpdates = checked }
            })
        }
        binding.pageContainer.addView(autoUpdateRow)
        addSettingRow(
            "Check for Updates Now",
            "Current version: v${AppUpdater.installedVersionName(this)} · Downloads & installs latest APK",
            accentText = true
        ) {
            checkForUpdates(manual = true)
        }
        addSettingRow(
            "PLAY v${AppUpdater.installedVersionName(this)}",
            "Offline local library + free Live Internet Radio (Radio Browser) · Zero ads, zero tracking"
        ) {}
        addSettingRow("Creator", "Sai sandeep Dinakari", accentText = true) {}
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
            binding.tvMiniTitle.text = if (t.isLiveStream) "● ${t.title}" else t.title
            binding.tvMiniArtist.text = if (t.isLiveStream) "LIVE · ${t.streamCountry.ifBlank { t.genre }}" else t.artist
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
            val cur = service?.currentTrack()
            binding.miniProgress.progress = when {
                cur?.isLiveStream == true -> 1000
                durationMs > 0 -> ((positionMs * 1000L) / durationMs).toInt()
                else -> 0
            }
        }
    }

    override fun onSleepTimerChanged(remainingMs: Long?, endOfTrack: Boolean) {}

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
