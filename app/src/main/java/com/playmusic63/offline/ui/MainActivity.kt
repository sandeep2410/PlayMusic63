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
    private var ignoreBottomNavCallback = false

    // Live Radio state
    private var radioTabActive = false
    private var radioCategorySpec = "country:IN"
    private var radioBitrateFilter = RadioBrowserClient.BitrateFilter.ALL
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
        if (uris.isEmpty()) return@registerForActivityResult
        Toast.makeText(this, "Importing ${uris.size} file(s)…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val added = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var count = 0
                uris.forEach { uri -> if (repo.importSafUri(uri) != null) count++ }
                count
            }
            if (added > 0) {
                Toast.makeText(this@MainActivity, "Imported $added local track(s)", Toast.LENGTH_SHORT).show()
                refreshDrawerStats()
                renderCurrentScreen()
            } else {
                Toast.makeText(this@MainActivity, "Could not import selected audio", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val backupExportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val json = db.exportBackupJson()
                    contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                        ?: error("Could not open output file")
                }
            }
            res.onSuccess {
                Toast.makeText(this@MainActivity, "Backup saved successfully", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this@MainActivity, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val backupImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Empty file")
                    db.importBackupJson(json)
                }
            }
            res.onSuccess { msg ->
                applyThemeColors()
                refreshDrawerStats()
                renderCurrentScreen()
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(this@MainActivity, "Restore failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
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

        if (savedInstanceState != null) {
            currentScreen = savedInstanceState.getString("screen", "listen_now")
            currentLibTab = savedInstanceState.getInt("lib_tab", 0)
            radioTabActive = savedInstanceState.getBoolean("radio_tab", false)
            radioCategorySpec = savedInstanceState.getString("radio_cat", "country:IN")
            radioBitrateFilter = RadioBrowserClient.BitrateFilter.fromKey(
                savedInstanceState.getString("radio_bitrate", "all")
            )
        }

        WindowInsetsHelper.applySystemBarPadding(
            root = binding.drawerLayout,
            topView = binding.appBar,
            bottomView = binding.bottomNav,
            applyHorizontalOnRoot = true
        )
        WindowInsetsHelper.applyTopInset(binding.navigationView.getHeaderView(0))
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.contentHost) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // Keep scroll/list bottom padding clear of floating mini-player + bottom nav + gesture bar
            val bottomClear = dp(136) + bars.bottom
            binding.pageContainer.setPadding(
                binding.pageContainer.paddingLeft,
                binding.pageContainer.paddingTop,
                binding.pageContainer.paddingRight,
                bottomClear
            )
            binding.rvMainList.setPadding(
                binding.rvMainList.paddingLeft,
                binding.rvMainList.paddingTop,
                binding.rvMainList.paddingRight,
                bottomClear
            )
            (binding.fabNewPlaylist.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(142) + bars.bottom
                binding.fabNewPlaylist.layoutParams = lp
            }
            insets
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            if (ignoreBottomNavCallback) return@setOnItemSelectedListener true
            when (item.itemId) {
                R.id.bnav_home -> { currentScreen = "listen_now"; binding.navigationView.setCheckedItem(R.id.nav_listen_now); renderCurrentScreen() }
                R.id.bnav_library -> { currentScreen = "library"; binding.navigationView.setCheckedItem(R.id.nav_library); renderCurrentScreen() }
                R.id.bnav_radio -> {
                    currentScreen = "mixes"
                    radioTabActive = true
                    binding.navigationView.setCheckedItem(R.id.nav_mixes)
                    renderCurrentScreen()
                    if (radioStations.isEmpty() && !radioLoading) loadRadioCategory(radioCategorySpec)
                }
                R.id.bnav_settings -> { currentScreen = "settings"; binding.navigationView.setCheckedItem(R.id.nav_settings); renderCurrentScreen() }
            }
            true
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
                R.id.nav_youtube -> YouTubePlayerActivity.open(this)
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

        binding.btnCastTop.setOnClickListener {
            CastOutputDialog.show(this, service) { updateCastIcons() }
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
        val bar = if (db.amoledBlack) Color.BLACK else Color.parseColor("#131318")
        val mini = if (db.amoledBlack) Color.parseColor("#0E0E12") else Color.parseColor("#202028")
        val navBg = if (db.amoledBlack) Color.BLACK else Color.parseColor("#121217")
        val accent = db.getAccentColorInt()

        binding.drawerLayout.setBackgroundColor(bg)
        binding.contentHost.setBackgroundColor(bg)
        binding.appBar.setBackgroundColor(bar)
        binding.toolbar.setBackgroundColor(bar)
        binding.tabLayout.setBackgroundColor(bar)
        binding.tabLayout.setSelectedTabIndicatorColor(accent)
        binding.miniPlayer.background = ResponsiveUi.roundedBg(
            mini,
            dp(16).toFloat(),
            Color.parseColor("#26FFFFFF"),
            1
        )
        binding.miniProgress.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        binding.fabNewPlaylist.backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        binding.fabNewPlaylist.imageTintList = android.content.res.ColorStateList.valueOf(
            ResponsiveUi.onAccentColor(accent)
        )
        binding.bottomNav.setBackgroundColor(navBg)
        val navColors = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, Color.parseColor("#9A9AA6"))
        )
        binding.bottomNav.itemIconTintList = navColors
        binding.bottomNav.itemTextColor = navColors
        @Suppress("DEPRECATION")
        window.statusBarColor = bar
        @Suppress("DEPRECATION")
        window.navigationBarColor = navBg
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
        if (perms.isEmpty()) return
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Permissions for PLAY")
            .setMessage(
                "PLAY needs Audio access to scan and play files stored on your device, " +
                    "and Notification access (optional) to show lock-screen playback controls. " +
                    "Your audio never leaves your device."
            )
            .setPositiveButton("Continue") { _, _ -> permLauncher.launch(perms.toTypedArray()) }
            .setNegativeButton("Not now", null)
            .show()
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
            menu.add("YouTube (Official Embed)")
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
                    "YouTube (Official Embed)" -> YouTubePlayerActivity.open(this@MainActivity)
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
            "listen_now" -> "PLAY"
            "recents" -> "Recents"
            "library" -> "My Library"
            "mixes" -> "Mixes & Radio"
            "settings" -> "Settings"
            else -> "PLAY"
        }

        // Keep Bottom Navigation Bar synced without firing recursive listener
        ignoreBottomNavCallback = true
        binding.bottomNav.selectedItemId = when (currentScreen) {
            "library" -> R.id.bnav_library
            "mixes" -> R.id.bnav_radio
            "settings" -> R.id.bnav_settings
            else -> R.id.bnav_home
        }
        ignoreBottomNavCallback = false

        when (currentScreen) {
            "listen_now" -> renderListenNow()
            "recents" -> renderRecents()
            "library" -> renderLibraryTab()
            "mixes" -> renderMixesAndRadio()
            "settings" -> renderSettings()
        }
    }

    private fun pagePadH(): Int = resources.getDimensionPixelSize(R.dimen.page_pad_h)
    private fun listBottomPad(): Int = binding.rvMainList.paddingBottom.coerceAtLeast(
        resources.getDimensionPixelSize(R.dimen.list_bottom_pad)
    )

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
        val ph = pagePadH()
        binding.pageContainer.addView(TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(ph, dp(20), ph, dp(10))
        })
    }

    private fun renderListenNow() {
        showScrollMode()
        val accent = db.getAccentColorInt()
        val ph = pagePadH()
        val span = ResponsiveUi.gridSpanCount(this)
        val quickSpan = ResponsiveUi.quickGridSpanCount(this)

        // 1. Universal Time-of-Day Greeting Header
        binding.pageContainer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ph, dp(16), ph, dp(6))
            addView(TextView(this@MainActivity).apply {
                text = ResponsiveUi.greetingForNow()
                setTextColor(Color.WHITE)
                textSize = if (ResponsiveUi.isTablet(this@MainActivity)) 28f else 24f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "${repo.allTracks.size} tracks ready · Offline & Live Radio"
                setTextColor(Color.parseColor("#B4B4BE"))
                textSize = 13f
                setPadding(0, dp(2), 0, 0)
            })
        })

        // 2. Quick Action Pills (accessible across all ages & listening styles)
        val actionsScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(ph, dp(10), ph, dp(4))
            clipToPadding = false
        }
        val actionsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun quickActionPill(label: CharSequence, highlighted: Boolean = false, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(if (highlighted) ResponsiveUi.onAccentColor(accent) else Color.WHITE)
            setPadding(dp(15), dp(9), dp(15), dp(9))
            background = if (highlighted) {
                ResponsiveUi.roundedBg(accent, dp(20).toFloat())
            } else {
                ResponsiveUi.roundedBg(Color.parseColor("#1D1D26"), dp(20).toFloat(), Color.parseColor("#22FFFFFF"), 1)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { onClick() }
        }
        actionsRow.addView(quickActionPill("▶ Shuffle All", highlighted = true) {
            service?.playQueue(repo.buildLuckyMix(), 0, "Shuffled Library")
            startActivity(Intent(this, NowPlayingActivity::class.java))
        })
        actionsRow.addView(quickActionPill("↻ Scan Audio") { triggerFullDeviceScan() })
        actionsRow.addView(quickActionPill(ResponsiveUi.liveDotText("Live Radio")) {
            currentScreen = "mixes"; radioTabActive = true; renderCurrentScreen()
            if (radioStations.isEmpty() && !radioLoading) loadRadioCategory(radioCategorySpec)
        })
        actionsRow.addView(quickActionPill("▶ YouTube") { YouTubePlayerActivity.open(this) })
        actionsRow.addView(quickActionPill("Equalizer") { startActivity(Intent(this, EqualizerActivity::class.java)) })
        actionsRow.addView(quickActionPill("Favorites") { DetailActivity.open(this, "auto", "auto-thumbs") })
        actionsScroll.addView(actionsRow)
        binding.pageContainer.addView(actionsScroll)

        // 3. Quick Resume Compact Tile Grid (universally intuitive Spotify-style jump-in!)
        val albums = repo.getAlbums()
        val quickItems = buildList {
            albums.take(quickSpan * 2).forEach { a ->
                add(Triple(a.name, a.artUri ?: "", a.fallbackArtRes))
            }
        }
        if (quickItems.isNotEmpty()) {
            val quickGrid = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ph - dp(4), dp(10), ph - dp(4), 0)
            }
            quickItems.chunked(quickSpan).forEach { rowItems ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { (albumName, art, fbRes) ->
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = ResponsiveUi.roundedBg(
                            db.getCardBgColorInt(), dp(12).toFloat(), Color.parseColor("#18FFFFFF"), 1
                        )
                        layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                            setMargins(dp(4), dp(4), dp(4), dp(4))
                        }
                        isClickable = true; isFocusable = true
                        setOnClickListener { DetailActivity.open(this@MainActivity, "album", albumName) }
                        addView(com.google.android.material.card.MaterialCardView(this@MainActivity).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
                            radius = dp(12).toFloat()
                            cardElevation = 0f
                            addView(ImageView(this@MainActivity).apply {
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                ArtworkLoader.loadInto(this, art.ifBlank { null }, fbRes, maxDimPx = 180)
                            })
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = albumName
                            setTextColor(Color.WHITE)
                            textSize = 12.5f
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setPadding(dp(10), 0, dp(8), 0)
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        })
                    }
                    row.addView(tile)
                }
                repeat(quickSpan - rowItems.size) {
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
                    })
                }
                quickGrid.addView(row)
            }
            binding.pageContainer.addView(quickGrid)
        }

        // 4. Universal Genre & Mood Explorer (appeals to every listener!)
        addSectionHeader("Explore by mood & genre")
        val moodScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(ph, 0, ph, dp(2))
            clipToPadding = false
        }
        val moodRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val universalMoods = listOf(
            "India" to "country:IN",
            "Bollywood" to "tag:bollywood",
            "Pop" to "tag:pop",
            "Rock" to "tag:rock",
            "Lo-Fi" to "tag:lofi",
            "Classical" to "tag:classical",
            "Jazz" to "tag:jazz",
            "Chill" to "tag:chill",
            "Tamil" to "tag:tamil",
            "Telugu" to "tag:telugu",
            "Ambient" to "tag:ambient",
            "Acoustic" to "tag:acoustic"
        )
        universalMoods.forEach { (label, spec) ->
            moodRow.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                setTextColor(Color.parseColor("#E8E8F0"))
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = ResponsiveUi.roundedBg(
                    Color.parseColor("#1D1D26"), dp(18).toFloat(), Color.parseColor("#22FFFFFF"), 1
                )
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    currentScreen = "mixes"
                    radioTabActive = true
                    renderCurrentScreen()
                    loadRadioCategory(spec)
                }
            })
        }
        moodScroll.addView(moodRow)
        binding.pageContainer.addView(moodScroll)

        // 5. Modern Hero "I'm Feeling Lucky" Mix Card (dynamic accent gradient)
        val lucky = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ResponsiveUi.heroGradientBg(accent, dp(20).toFloat())
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(ph, dp(16), ph, dp(2))
            }
            setOnClickListener {
                service?.playQueue(repo.buildLuckyMix(), 0, "I'm Feeling Lucky Mix")
                startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
            }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_dice)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = getString(R.string.feeling_lucky)
                    setTextColor(Color.WHITE)
                    textSize = 17f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Instant mix tailored from your ${repo.allTracks.size} tracks"
                    setTextColor(Color.parseColor("#E6FFFFFF"))
                    textSize = 12.5f
                    setPadding(0, dp(2), 0, 0)
                })
            })
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_play)
                setColorFilter(accent)
                background = ResponsiveUi.roundedBg(Color.WHITE, dp(22).toFloat())
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            })
        }
        binding.pageContainer.addView(lucky)

        // 6. Responsive Multi-Column Album Showcase
        addSectionHeader("Albums & collections")
        val albumGrid = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            layoutManager = GridLayoutManager(this@MainActivity, span)
            isNestedScrollingEnabled = false
            setPadding(ph - dp(5), 0, ph - dp(5), 0)
            adapter = CardGridAdapter(
                albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                onClick = { DetailActivity.open(this@MainActivity, "album", it.id) },
                onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
            )
        }
        binding.pageContainer.addView(albumGrid)

        // 7. Top Tracks in Library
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
        val span = ResponsiveUi.gridSpanCount(this)
        val ph = pagePadH()
        showRecyclerMode(span)
        val albums = repo.getAlbums()
        binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), listBottomPad())
        binding.rvMainList.adapter = CardGridAdapter(
            albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
            onClick = { DetailActivity.open(this, "album", it.id) },
            onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
        )
    }

    private fun renderLibraryTab() {
        val span = ResponsiveUi.gridSpanCount(this)
        val ph = pagePadH()
        val bp = listBottomPad()
        when (currentLibTab) {
            0 -> {
                showRecyclerMode(span)
                binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), bp)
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
                showRecyclerMode(span)
                val artists = repo.getArtists()
                binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), bp)
                binding.rvMainList.adapter = CardGridAdapter(
                    artists.map { CardModel(it.name, it.name, "${it.albumCount} albums · ${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "artist", it.id) },
                    onPlay = { m -> artists.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            2 -> {
                showRecyclerMode(span)
                val albums = repo.getAlbums()
                binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), bp)
                binding.rvMainList.adapter = CardGridAdapter(
                    albums.map { CardModel(it.name, it.name, it.artist, it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "album", it.id) },
                    onPlay = { m -> albums.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            3 -> {
                showRecyclerMode(1)
                val songs = repo.allTracks.sortedBy { it.title.lowercase() }
                binding.rvMainList.setPadding(0, dp(6), 0, bp)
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
                showRecyclerMode(span)
                val genres = repo.getGenres()
                binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), bp)
                binding.rvMainList.adapter = CardGridAdapter(
                    genres.map { CardModel(it.name, it.name, "${it.tracks.size} songs", it.artUri, it.fallbackArtRes) },
                    onClick = { DetailActivity.open(this, "genre", it.id) },
                    onPlay = { m -> genres.find { it.name == m.id }?.let { service?.playQueue(it.tracks, 0, it.name) } }
                )
            }
            5 -> { // FOLDERS!
                showRecyclerMode(span)
                val folders = repo.getFolders()
                binding.rvMainList.setPadding(ph - dp(5), dp(12), ph - dp(5), bp)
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
            radioStations = db.getFavoriteStations().filter { radioBitrateFilter.matches(it.bitrate) }
            if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
            return
        }
        radioLoading = true
        if (currentScreen == "mixes" && radioTabActive) renderMixesAndRadio()
        lifecycleScope.launch {
            val res = RadioBrowserClient.fetchCategory(spec, bitrateFilter = radioBitrateFilter, limit = 50)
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
            val res = RadioBrowserClient.searchStations(q, bitrateFilter = radioBitrateFilter, limit = 50)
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

        // Segmented pill toggle: OFFLINE MIXES | LIVE RADIO
        val ph = pagePadH()
        val span = ResponsiveUi.gridSpanCount(this)
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ResponsiveUi.roundedBg(Color.parseColor("#1A1A22"), dp(16).toFloat(), Color.parseColor("#1EFFFFFF"), 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(ph, dp(14), ph, dp(6))
            }
        }
        fun segBtn(label: CharSequence, active: Boolean, isLive: Boolean = false, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(
                when {
                    active && isLive -> Color.WHITE
                    active -> ResponsiveUi.onAccentColor(accent)
                    else -> Color.parseColor("#A9A9B8")
                }
            )
            background = when {
                active && isLive -> ResponsiveUi.roundedBg(
                    ResponsiveUi.LIVE_GREEN_SURFACE,
                    dp(12).toFloat(),
                    ResponsiveUi.LIVE_GREEN,
                    dp(1).coerceAtLeast(2)
                )
                active -> ResponsiveUi.roundedBg(accent, dp(12).toFloat())
                else -> null
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
        seg.addView(segBtn("OFFLINE MIXES", !radioTabActive) {
            radioTabActive = false; renderMixesAndRadio()
        })
        seg.addView(segBtn(ResponsiveUi.liveDotText("LIVE RADIO"), radioTabActive, isLive = true) {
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
                layoutManager = GridLayoutManager(this@MainActivity, span)
                isNestedScrollingEnabled = false
                setPadding(ph - dp(5), 0, ph - dp(5), dp(16))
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

        // LIVE RADIO UI (powered by Radio Browser — free, ad-free, HTTPS-only!)
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ph, dp(6), ph, dp(6))
        }
        val etRadio = EditText(this).apply {
            hint = "Search live radio (e.g. Mirchi, Lofi, BBC)…"
            setText(radioSearchText)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#90909E"))
            background = ResponsiveUi.roundedBg(Color.parseColor("#1D1D26"), dp(14).toFloat(), Color.parseColor("#22FFFFFF"), 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            isSingleLine = true
            textSize = 13.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        val btnGo = TextView(this).apply {
            text = "Find"
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ResponsiveUi.onAccentColor(accent))
            background = ResponsiveUi.roundedBg(accent, dp(14).toFloat())
            setPadding(dp(16), dp(11), dp(16), dp(11))
            minHeight = dp(44)
            textSize = 13f
            setOnClickListener { searchRadio(etRadio.text.toString()) }
        }
        searchRow.addView(etRadio); searchRow.addView(btnGo)
        binding.pageContainer.addView(searchRow)

        // Horizontal category chips (India first, plus Hindi/Bollywood/Tamil/Telugu/Global/Favorites!)
        val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ph, dp(4), ph, dp(4))
        }
        RadioBrowserClient.QUICK_CATEGORIES.forEach { (label, spec) ->
            val selected = spec == radioCategorySpec
            chipRow.addView(TextView(this).apply {
                text = if (spec == "favorites") "★ $label" else label
                textSize = 12f
                setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(if (selected) ResponsiveUi.onAccentColor(accent) else Color.parseColor("#D0D0DA"))
                background = if (selected) {
                    ResponsiveUi.roundedBg(accent, dp(18).toFloat())
                } else {
                    ResponsiveUi.roundedBg(Color.parseColor("#1D1D26"), dp(18).toFloat(), Color.parseColor("#20FFFFFF"), 1)
                }
                setPadding(dp(14), dp(8), dp(14), dp(8))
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

        // Stream Bitrate Quality Filter Pills (All · 320 kbps · 128 kbps · Low ~96 kbps)
        val brScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val brRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ph, dp(4), ph, dp(8))
        }
        brRow.addView(TextView(this).apply {
            text = "Quality"
            textSize = 11.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#90909E"))
            setPadding(0, 0, dp(8), 0)
        })
        RadioBrowserClient.BitrateFilter.values().forEach { filter ->
            val selected = filter == radioBitrateFilter
            brRow.addView(TextView(this).apply {
                text = filter.label
                textSize = 11.5f
                setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(if (selected) ResponsiveUi.onAccentColor(accent) else Color.parseColor("#CFCFD9"))
                background = if (selected) {
                    ResponsiveUi.roundedBg(accent, dp(16).toFloat())
                } else {
                    ResponsiveUi.roundedBg(Color.parseColor("#16161E"), dp(16).toFloat(), Color.parseColor("#28FFFFFF"), 1)
                }
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    if (radioBitrateFilter == filter) return@setOnClickListener
                    radioBitrateFilter = filter
                    if (radioSearchText.isNotBlank()) searchRadio(radioSearchText)
                    else loadRadioCategory(radioCategorySpec)
                }
            })
        }
        brScroll.addView(brRow)
        binding.pageContainer.addView(brScroll)

        if (radioLoading) {
            binding.pageContainer.addView(ProgressBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(40)
                }
            })
            binding.pageContainer.addView(TextView(this).apply {
                text = if (radioBitrateFilter == RadioBrowserClient.BitrateFilter.ALL) {
                    "Tuning Radio Browser stations…"
                } else {
                    "Finding ${radioBitrateFilter.label} stations…"
                }
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#B4B4BE"))
                setPadding(dp(16), dp(12), dp(16), dp(24))
            })
            return
        }

        if (radioError != null) {
            binding.pageContainer.addView(TextView(this).apply {
                text = "Could not load live stations ($radioError).\nYour offline library still works normally."
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E5A39B"))
                setPadding(dp(20), dp(28), dp(20), dp(12))
            })
            binding.pageContainer.addView(TextView(this).apply {
                text = "Retry"
                gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ResponsiveUi.onAccentColor(accent))
                background = ResponsiveUi.roundedBg(accent, dp(20).toFloat())
                setPadding(dp(22), dp(10), dp(22), dp(10))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                setOnClickListener {
                    if (radioSearchText.isNotBlank()) searchRadio(radioSearchText)
                    else loadRadioCategory(radioCategorySpec)
                }
            })
            return
        }

        if (radioStations.isEmpty()) {
            binding.pageContainer.addView(TextView(this).apply {
                text = when {
                    radioCategorySpec == "favorites" && radioBitrateFilter != RadioBrowserClient.BitrateFilter.ALL ->
                        "No saved favorite stations match ${radioBitrateFilter.label}."
                    radioCategorySpec == "favorites" ->
                        "No favorite stations saved yet.\nTap the ⋮ menu or 👍 on any live station to save it here."
                    radioBitrateFilter != RadioBrowserClient.BitrateFilter.ALL ->
                        "No HTTPS ${radioBitrateFilter.label} stations found here.\nTry Top Global or switch back to All kbps."
                    else -> "No matching stations found."
                }
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#B4B4BE"))
                setPadding(dp(24), dp(36), dp(24), dp(14))
            })
            if (radioBitrateFilter != RadioBrowserClient.BitrateFilter.ALL) {
                binding.pageContainer.addView(TextView(this).apply {
                    text = "Show All kbps"
                    gravity = Gravity.CENTER
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ResponsiveUi.onAccentColor(accent))
                    background = ResponsiveUi.roundedBg(accent, dp(20).toFloat())
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    setOnClickListener {
                        radioBitrateFilter = RadioBrowserClient.BitrateFilter.ALL
                        if (radioSearchText.isNotBlank()) searchRadio(radioSearchText)
                        else loadRadioCategory(radioCategorySpec)
                    }
                })
            }
            return
        }

        val brSuffix = if (radioBitrateFilter == RadioBrowserClient.BitrateFilter.ALL) "" else " · ${radioBitrateFilter.label}"
        addSectionHeader("Live stations (${radioStations.size})$brSuffix · Radio Browser")
        val stationCards = radioStations.map { s ->
            val fav = if (db.isFavoriteStation(s.id)) "★ " else ""
            CardModel(s.id, "${fav}${s.title}", "${s.format} · ${s.bitrate} · ${s.streamCountry}", s.artUri, s.fallbackArtRes, showMore = true)
        }
        val grid = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            layoutManager = GridLayoutManager(this@MainActivity, span)
            isNestedScrollingEnabled = false
            setPadding(ph - dp(5), 0, ph - dp(5), dp(16))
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
        val raw = query.trim()
        val q = raw.lowercase()
        val matches = if (q.isEmpty()) repo.allTracks else repo.allTracks.filter {
            "${it.title} ${it.artist} ${it.album} ${it.genre} ${it.folder}".lowercase().contains(q)
        }
        showScrollMode()
        val ph = pagePadH()

        if (raw.isNotEmpty()) {
            val ytCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = ResponsiveUi.roundedBg(
                    Color.parseColor("#231416"),
                    dp(14).toFloat(),
                    Color.parseColor("#66EF4444"),
                    1
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(ph, dp(12), ph, dp(6)) }
                isClickable = true
                isFocusable = true
                setOnClickListener { YouTubePlayerActivity.open(this@MainActivity, raw) }
            }
            ytCard.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_youtube_play)
                imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF5252"))
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) }
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = "Search \"$raw\" on YouTube"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            col.addView(TextView(this).apply {
                text = if (com.playmusic63.offline.data.SecureKeyStore.hasYouTubeApiKey(this@MainActivity)) {
                    "Play inside PLAY via official YouTube embed"
                } else {
                    "Tap to set up your free YouTube API v3 key"
                }
                textSize = 11.5f
                setTextColor(Color.parseColor("#D4B4B8"))
            })
            ytCard.addView(col)
            ytCard.addView(TextView(this).apply {
                text = "PLAY"
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = ResponsiveUi.roundedBg(Color.parseColor("#E53935"), dp(10).toFloat())
                setPadding(dp(10), dp(5), dp(10), dp(5))
            })
            binding.pageContainer.addView(ytCard)
        }

        addSectionHeader("Local Library (${matches.size})")
        if (matches.isEmpty()) {
            binding.pageContainer.addView(TextView(this).apply {
                text = "No offline songs match \"$raw\"."
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#90909E"))
                setPadding(dp(20), dp(28), dp(20), dp(24))
            })
            return
        }
        val rv = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            layoutManager = LinearLayoutManager(this@MainActivity)
            isNestedScrollingEnabled = false
            adapter = TrackAdapter(
                matches, service?.currentTrack()?.id,
                onClick = { _, pos ->
                    service?.playQueue(matches, pos, "Search")
                    startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java))
                },
                onMore = { t -> Dialogs.showTrackMenu(this@MainActivity, t, service) { renderSearch(query) } }
            )
        }
        binding.pageContainer.addView(rv)
    }

    private fun newSettingsCard(): LinearLayout {
        val ph = pagePadH()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ResponsiveUi.roundedBg(db.getCardBgColorInt(), dp(16).toFloat(), Color.parseColor("#18FFFFFF"), 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(ph, 0, ph, dp(4))
            }
        }
    }

    private fun addCardDivider(card: LinearLayout) {
        card.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#14FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                setMargins(dp(16), 0, dp(16), 0)
            }
        })
    }

    private fun addSettingRow(
        card: LinearLayout,
        title: String,
        subtitle: String,
        accentText: Boolean = false,
        onClick: () -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true; isFocusable = true
            val tv = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            foreground = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, tv.resourceId)
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(if (accentText) db.getAccentColorInt() else Color.WHITE)
                textSize = 14.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextColor(Color.parseColor("#B4B4BE"))
                textSize = 12f
                setPadding(0, dp(2), 0, 0)
            })
        }
        card.addView(row)
    }

    private fun addSwitchRow(
        card: LinearLayout,
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    textSize = 14.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(Color.parseColor("#B4B4BE"))
                    textSize = 12f
                    setPadding(0, dp(2), 0, 0)
                })
            })
            addView(SwitchMaterial(this@MainActivity).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            })
        })
    }

    private fun renderSettings() {
        showScrollMode()

        addSectionHeader("Appearance")
        val appearCard = newSettingsCard()
        val accentLabel = when (db.themeAccent) {
            "play" -> "PLAY Red"
            "emerald" -> "Emerald Green"
            "sapphire" -> "Sapphire Blue"
            "gold" -> "Studio Gold"
            else -> "Classic Orange"
        }
        addSettingRow(appearCard, "Theme Accent Color", "Current: $accentLabel · 5 universal presets") {
            FeatureDialogs.showThemePicker(this) { applyThemeColors(); renderSettings() }
        }
        addCardDivider(appearCard)
        addSwitchRow(appearCard, "Pure AMOLED Black", "True #000000 canvas for OLED battery savings", db.amoledBlack) { checked ->
            db.amoledBlack = checked; applyThemeColors(); renderSettings()
        }
        addCardDivider(appearCard)
        addSwitchRow(appearCard, "Dynamic Now Playing Tint", "Extract album-art palette colors on Now Playing", db.dynamicTintEnabled) { checked ->
            db.dynamicTintEnabled = checked
        }
        binding.pageContainer.addView(appearCard)

        addSectionHeader("Audio & Playback")
        val audioCard = newSettingsCard()
        val outSummary = com.playmusic63.offline.audio.AudioOutputManager.activeOutputSummary(this, service?.preferredAudioDeviceId)
        addSettingRow(
            audioCard,
            "Cast & Audio Output",
            "Active: ${outSummary.label} · TV, Chromecast, Bluetooth & USB",
            accentText = outSummary.isExternal
        ) {
            CastOutputDialog.show(this, service) { updateCastIcons(); renderSettings() }
        }
        addCardDivider(audioCard)
        addSettingRow(audioCard, "Equalizer & Per-Output Profiles", "Separate EQ for Speaker, Wired, Bluetooth & Cast", accentText = true) {
            startActivity(Intent(this, EqualizerActivity::class.java))
        }
        addCardDivider(audioCard)
        addSettingRow(audioCard, "Crossfade", if (db.crossfadeSec == 0) "Off (Gapless)" else "${db.crossfadeSec}s smooth volume ramp") {
            FeatureDialogs.showCrossfadeDialog(this)
        }
        addCardDivider(audioCard)
        addSettingRow(audioCard, "Playback Speed", "Current: ${db.playbackSpeed}×") {
            FeatureDialogs.showPlaybackSpeedDialog(this, service)
        }
        addCardDivider(audioCard)
        addSettingRow(audioCard, "Keep Playing in Background (Battery)", "Set PLAY to Unrestricted for non-stop audio", accentText = true) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                Toast.makeText(this, "Open App Info → Battery → Unrestricted", Toast.LENGTH_LONG).show()
            }
        }
        binding.pageContainer.addView(audioCard)

        addSectionHeader("Library, Filters & Backup")
        val libCard = newSettingsCard()
        addSettingRow(
            libCard,
            "Scan All Audio Files on Device",
            "Finds music, recordings, downloads, WhatsApp & Telegram audio and opens SONGS",
            accentText = true
        ) {
            triggerFullDeviceScan()
        }
        addCardDivider(libCard)
        val filterMin = if (db.minDurationSec == 0) "All durations (0s min)" else "Min ${db.minDurationSec}s"
        val filterFolders = if (db.hiddenFolders.isEmpty()) "all folders visible" else "${db.hiddenFolders.size} hidden folders"
        val includeMode = if (db.includeAllAudioFiles) "all audio" else "music only"
        addSettingRow(libCard, "Smart Library Filters", "$filterMin · $includeMode · $filterFolders") {
            FeatureDialogs.showSmartFiltersDialog(this) { refreshDrawerStats(); renderSettings() }
        }
        addCardDivider(libCard)
        addSettingRow(libCard, "Import Specific Audio Files", "MP3, FLAC, M4A, WAV, OGG, AAC, OPUS") {
            importPicker.launch(arrayOf("audio/*"))
        }
        addCardDivider(libCard)
        addSettingRow(libCard, "Listening Stats (PLAY Replay)", "Total plays, top artists, top tracks, unplayed gems") {
            FeatureDialogs.showListeningStats(this)
        }
        addCardDivider(libCard)
        addSettingRow(libCard, "Export Backup (.json)", "Save playlists, ratings, and favorite radio stations") {
            backupExportPicker.launch("play_backup_${System.currentTimeMillis()}.json")
        }
        addCardDivider(libCard)
        addSettingRow(libCard, "Restore Backup (.json)", "Restore from a previous PLAY backup file") {
            backupImportPicker.launch(arrayOf("application/json", "text/*"))
        }
        binding.pageContainer.addView(libCard)

        addSectionHeader("YouTube Embedded Player (Official)")
        val ytSettingsCard = newSettingsCard()
        val hasYtKey = com.playmusic63.offline.data.SecureKeyStore.hasYouTubeApiKey(this)
        addSettingRow(
            ytSettingsCard,
            "YouTube Data API v3 Key",
            if (hasYtKey) "Configured & encrypted with Android Keystore · Tap to edit or remove"
            else "Add your free Google Cloud API key to search & play YouTube inside PLAY",
            accentText = hasYtKey
        ) {
            YouTubeKeyDialog.show(this) { renderSettings() }
        }
        addCardDivider(ytSettingsCard)
        addSettingRow(
            ytSettingsCard,
            "Open YouTube Search & Player",
            "Plays inside YouTube's visible official embedded player (no background audio)"
        ) {
            YouTubePlayerActivity.open(this)
        }
        binding.pageContainer.addView(ytSettingsCard)

        addSectionHeader("Updates & About")
        val aboutCard = newSettingsCard()
        addSwitchRow(
            aboutCard,
            "Auto-Check for Updates",
            "Check GitHub Releases automatically for new PLAY APKs",
            db.autoCheckUpdates
        ) { checked ->
            db.autoCheckUpdates = checked
        }
        addCardDivider(aboutCard)
        val updateSub = if (com.playmusic63.offline.BuildConfig.ENABLE_SELF_UPDATE) {
            "Current: v${AppUpdater.installedVersionName(this)} · SHA-256 + pinned cert verification"
        } else {
            "Current: v${AppUpdater.installedVersionName(this)} · Opens release page"
        }
        addSettingRow(aboutCard, "Check for Updates Now", updateSub, accentText = true) {
            checkForUpdates(manual = true)
        }
        addCardDivider(aboutCard)
        addSettingRow(aboutCard, "Privacy Policy", "Zero ads, zero tracking · View full policy on GitHub") {
            runCatching {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/sandeep2410/PlayMusic63/blob/main/PRIVACY.md")
                    )
                )
            }.onFailure {
                Toast.makeText(this, "No browser app found", Toast.LENGTH_SHORT).show()
            }
        }
        addCardDivider(aboutCard)
        addSettingRow(aboutCard, "Clear All Local Data", "Erase playlists, ratings, stats, favorite stations, API key & settings") {
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Clear all local data?")
                .setMessage("This removes your saved playlists, ratings, play history, favorite radio stations, saved YouTube API key, and app settings. Your audio files on device storage will NOT be deleted.")
                .setPositiveButton("Clear Data") { _, _ ->
                    lifecycleScope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            db.clearAllUserData()
                            com.playmusic63.offline.data.SecureKeyStore.clearYouTubeApiKey(this@MainActivity)
                            java.io.File(cacheDir, "updates").deleteRecursively()
                            java.io.File(filesDir, "imported_art").deleteRecursively()
                            java.io.File(filesDir, "lyrics").deleteRecursively()
                            repo.reloadAll(includeMediaStore = repo.hasAudioPermission(this@MainActivity))
                        }
                        applyThemeColors()
                        refreshDrawerStats()
                        renderCurrentScreen()
                        Toast.makeText(this@MainActivity, "All local app data cleared", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        addCardDivider(aboutCard)
        addSettingRow(
            aboutCard,
            "PLAY v${AppUpdater.installedVersionName(this)}",
            "Universal dark player · Offline library + free Live Radio (Radio Browser) · Zero ads"
        ) {}
        addCardDivider(aboutCard)
        addSettingRow(aboutCard, "Creator", "Sai sandeep Dinakari", accentText = true) {}
        binding.pageContainer.addView(aboutCard)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", currentScreen)
        outState.putInt("lib_tab", currentLibTab)
        outState.putBoolean("radio_tab", radioTabActive)
        outState.putString("radio_cat", radioCategorySpec)
        outState.putString("radio_bitrate", radioBitrateFilter.key)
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
            binding.tvMiniTitle.text = if (t.isLiveStream) ResponsiveUi.liveDotText(t.title) else t.title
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
            updateCastIcons()
        }
    }

    private fun updateCastIcons() {
        val summary = com.playmusic63.offline.audio.AudioOutputManager.activeOutputSummary(
            this,
            service?.preferredAudioDeviceId
        )
        binding.btnCastTop.setImageResource(
            if (summary.isExternal) R.drawable.ic_cast_connected else R.drawable.ic_cast
        )
        binding.btnCastTop.imageTintList = android.content.res.ColorStateList.valueOf(
            if (summary.isExternal) ResponsiveUi.LIVE_GREEN else Color.WHITE
        )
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

    override fun onPlaybackError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
