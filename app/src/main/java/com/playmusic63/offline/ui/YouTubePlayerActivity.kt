package com.playmusic63.offline.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.data.SecureKeyStore
import com.playmusic63.offline.data.YouTubeApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Official YouTube Embedded Player screen (compliant with YouTube API Services ToS):
 * - Searches via the official YouTube Data API v3 using the user's own Keystore-encrypted API key.
 * - Plays results inside a visible official YouTube IFrame WebView player with YouTube controls/ads.
 * - Pauses automatically when backgrounded/screen turns off (no unauthorized audio-only backgrounding).
 */
class YouTubePlayerActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var mainColumn: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var etQuery: EditText
    private lateinit var btnMusicChip: TextView
    private lateinit var btnAllChip: TextView
    private lateinit var playerCard: LinearLayout
    private lateinit var webHost: FrameLayout
    private lateinit var webView: WebView
    private lateinit var tvNowTitle: TextView
    private lateinit var tvNowChannel: TextView
    private lateinit var btnOpenYt: TextView
    private lateinit var btnOpenYtm: TextView
    private lateinit var contentArea: LinearLayout
    private lateinit var fullscreenHost: FrameLayout

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var musicOnly = true
    private var currentQuery = ""
    private var currentVideo: YouTubeApiClient.YouTubeVideo? = null
    private var results: List<YouTubeApiClient.YouTubeVideo> = emptyList()
    private var isLoading = false
    private var lastError: String? = null

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    private val thumbExecutor = Executors.newFixedThreadPool(3)
    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val db = PlayMusicApp.instance.db
        val bg = if (db.amoledBlack) Color.BLACK else Color.parseColor("#0D0D10")

        rootContainer = FrameLayout(this).apply { setBackgroundColor(bg) }
        mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        buildTopBar()
        buildFilterChips()
        buildPlayerCard()

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isFillViewport = true
        }
        contentArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(24))
        }
        scroll.addView(contentArea)
        mainColumn.addView(scroll)

        fullscreenHost = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        rootContainer.addView(mainColumn)
        rootContainer.addView(fullscreenHost)
        setContentView(rootContainer)

        WindowInsetsHelper.applySystemBarPadding(
            root = rootContainer,
            topView = topBar,
            bottomView = contentArea,
            applyHorizontalOnRoot = true
        )
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    exitFullscreen()
                } else {
                    finish()
                }
            }
        })

        // Restore state across rotation or read incoming search query
        if (savedInstanceState != null) {
            currentQuery = savedInstanceState.getString("yt_query").orEmpty()
            musicOnly = savedInstanceState.getBoolean("yt_music_only", true)
            results = YouTubeApiClient.fromJsonArray(savedInstanceState.getString("yt_results"))
            val savedVid = savedInstanceState.getString("yt_vid")
            currentVideo = results.firstOrNull { it.videoId == savedVid }
        } else {
            currentQuery = intent.getStringExtra(EXTRA_QUERY).orEmpty().trim()
        }

        etQuery.setText(currentQuery)
        updateFilterChipStyles()
        renderContent()

        currentVideo?.let { loadVideoIntoPlayer(it, requestFocus = false) }
            ?: run {
                if (currentQuery.isNotBlank() && SecureKeyStore.hasYouTubeApiKey(this)) {
                    runSearch(currentQuery)
                }
            }
    }

    private fun buildTopBar() {
        val accent = PlayMusicApp.instance.db.getAccentColorInt()
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#131318"))
            setPadding(dp(6), dp(6), dp(8), dp(6))
        }
        topBar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = null
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener {
                if (customView != null) exitFullscreen() else finish()
            }
        })
        etQuery = EditText(this).apply {
            hint = "Search YouTube songs & videos…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#90909E"))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textSize = 13.5f
            background = ResponsiveUi.roundedBg(
                Color.parseColor("#1D1D26"),
                dp(14).toFloat(),
                Color.parseColor("#24FFFFFF"),
                1
            )
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    hideKeyboard()
                    runSearch(text.toString())
                    true
                } else false
            }
        }
        topBar.addView(etQuery)
        topBar.addView(TextView(this).apply {
            text = "Find"
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ResponsiveUi.onAccentColor(accent))
            background = ResponsiveUi.roundedBg(accent, dp(14).toFloat())
            setPadding(dp(13), dp(9), dp(13), dp(9))
            minHeight = dp(40)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(4) }
            setOnClickListener {
                hideKeyboard()
                runSearch(etQuery.text.toString())
            }
        })
        topBar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_settings)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = null
            contentDescription = "YouTube API Key"
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setOnClickListener {
                YouTubeKeyDialog.show(this@YouTubePlayerActivity) {
                    renderContent()
                    if (etQuery.text.toString().isNotBlank() && SecureKeyStore.hasYouTubeApiKey(this@YouTubePlayerActivity)) {
                        runSearch(etQuery.text.toString())
                    }
                }
            }
        })
        mainColumn.addView(topBar)
    }

    private fun buildFilterChips() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#131318"))
            setPadding(dp(14), dp(2), dp(14), dp(8))
        }
        btnMusicChip = TextView(this).apply {
            text = "Music"
            textSize = 12f
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
            setOnClickListener {
                if (!musicOnly) {
                    musicOnly = true
                    updateFilterChipStyles()
                    if (currentQuery.isNotBlank() && SecureKeyStore.hasYouTubeApiKey(this@YouTubePlayerActivity)) {
                        runSearch(currentQuery)
                    }
                }
            }
        }
        btnAllChip = TextView(this).apply {
            text = "All Videos"
            textSize = 12f
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
            setOnClickListener {
                if (musicOnly) {
                    musicOnly = false
                    updateFilterChipStyles()
                    if (currentQuery.isNotBlank() && SecureKeyStore.hasYouTubeApiKey(this@YouTubePlayerActivity)) {
                        runSearch(currentQuery)
                    }
                }
            }
        }
        row.addView(btnMusicChip)
        row.addView(btnAllChip)
        row.addView(TextView(this).apply {
            text = "Official YouTube Embed · Visible playback only"
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#90909E"))
        })
        mainColumn.addView(row)
        mainColumn.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#18FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })
    }

    private fun updateFilterChipStyles() {
        val accent = PlayMusicApp.instance.db.getAccentColorInt()
        fun applyChip(v: TextView, selected: Boolean) {
            v.setTypeface(v.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            v.setTextColor(if (selected) ResponsiveUi.onAccentColor(accent) else Color.parseColor("#CFCFD9"))
            v.background = if (selected) {
                ResponsiveUi.roundedBg(accent, dp(16).toFloat())
            } else {
                ResponsiveUi.roundedBg(Color.parseColor("#1D1D26"), dp(16).toFloat(), Color.parseColor("#24FFFFFF"), 1)
            }
        }
        applyChip(btnMusicChip, musicOnly)
        applyChip(btnAllChip, !musicOnly)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildPlayerCard() {
        val screenW = resources.displayMetrics.widthPixels
        val playerH = ((screenW * 9f) / 16f).toInt().coerceIn(dp(180), dp(340))

        playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#16161C"))
            visibility = View.GONE
        }

        webHost = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, playerH)
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    if (!uri.scheme.equals("https", ignoreCase = true)) return true
                    val host = uri.host?.lowercase().orEmpty()
                    val allowInside = host.endsWith("youtube.com") ||
                        host.endsWith("youtube-nocookie.com") ||
                        host.endsWith("googlevideo.com") ||
                        host.endsWith("ytimg.com") ||
                        host.endsWith("google.com") ||
                        host.endsWith("gstatic.com")
                    if (allowInside) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (customView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    mainColumn.visibility = View.GONE
                    fullscreenHost.visibility = View.VISIBLE
                    fullscreenHost.addView(
                        view,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }
        }
        webHost.addView(webView)
        playerCard.addView(webHost)

        val metaBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        tvNowTitle = TextView(this).apply {
            textSize = 14f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        tvNowChannel = TextView(this).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#B4B4BE"))
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(tvNowTitle)
        titleCol.addView(tvNowChannel)
        metaBar.addView(titleCol)

        btnOpenYtm = TextView(this).apply {
            text = "YT Music"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ResponsiveUi.roundedBg(Color.parseColor("#2A1616"), dp(12).toFloat(), Color.parseColor("#66EF4444"), 1)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
            setOnClickListener {
                currentVideo?.let { openExternal("https://music.youtube.com/watch?v=${it.videoId}") }
            }
        }
        btnOpenYt = TextView(this).apply {
            text = "YouTube"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ResponsiveUi.roundedBg(Color.parseColor("#252530"), dp(12).toFloat(), Color.parseColor("#33FFFFFF"), 1)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                currentVideo?.let { openExternal("https://www.youtube.com/watch?v=${it.videoId}") }
            }
        }
        metaBar.addView(btnOpenYtm)
        metaBar.addView(btnOpenYt)
        playerCard.addView(metaBar)
        playerCard.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#18FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })
        mainColumn.addView(playerCard)
    }

    private fun runSearch(rawQuery: String) {
        val q = rawQuery.trim()
        currentQuery = q
        if (q.isEmpty()) {
            results = emptyList()
            lastError = null
            renderContent()
            return
        }
        val apiKey = SecureKeyStore.getYouTubeApiKey(this)
        if (apiKey.isNullOrBlank()) {
            lastError = null
            renderContent()
            return
        }
        isLoading = true
        lastError = null
        renderContent()

        lifecycleScope.launch {
            val res = YouTubeApiClient.search(q, apiKey, musicOnly = musicOnly, maxResults = 25)
            isLoading = false
            res.onSuccess { list ->
                results = list
                lastError = null
            }.onFailure { err ->
                results = emptyList()
                lastError = err.message ?: "Could not search YouTube"
            }
            renderContent()
        }
    }

    private fun loadVideoIntoPlayer(video: YouTubeApiClient.YouTubeVideo, requestFocus: Boolean = true) {
        if (!YouTubeApiClient.isValidVideoId(video.videoId)) return
        currentVideo = video
        playerCard.visibility = View.VISIBLE
        tvNowTitle.text = video.title
        tvNowChannel.text = video.channelTitle
        if (requestFocus) requestAudioFocusForEmbed()

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no">
              <style>
                html,body{margin:0;padding:0;background:#000;width:100%;height:100%;overflow:hidden;}
                iframe{border:0;width:100%;height:100%;}
              </style>
            </head>
            <body>
              <iframe id="ytplayer"
                src="https://www.youtube.com/embed/${video.videoId}?autoplay=1&playsinline=1&rel=0&enablejsapi=1"
                allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
                allowfullscreen>
              </iframe>
            </body>
            </html>
        """.trimIndent()
        webView.onResume()
        webView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
        renderContent()
    }

    private fun renderContent() {
        contentArea.removeAllViews()
        val accent = PlayMusicApp.instance.db.getAccentColorInt()
        val hasKey = SecureKeyStore.hasYouTubeApiKey(this)

        if (!hasKey) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ResponsiveUi.roundedBg(
                    Color.parseColor("#181820"),
                    dp(16).toFloat(),
                    Color.parseColor("#24FFFFFF"),
                    1
                )
                setPadding(dp(18), dp(20), dp(18), dp(20))
            }
            card.addView(TextView(this).apply {
                text = "Connect Your YouTube Data API v3 Key"
                textSize = 16.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            card.addView(TextView(this).apply {
                text = "To follow YouTube's official Terms of Service, PLAY searches with your own free Google Cloud API key and plays results inside YouTube's visible embedded player.\n\n" +
                    "• Your key is encrypted with Android Keystore on this device only\n" +
                    "• Visible playback with YouTube controls (no background audio-only)\n" +
                    "• Offline library & Live Radio keep working with zero key"
                textSize = 13f
                setTextColor(Color.parseColor("#C2C2CE"))
                setPadding(0, dp(8), 0, dp(16))
            })
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(TextView(this).apply {
                text = "Add API Key"
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ResponsiveUi.onAccentColor(accent))
                background = ResponsiveUi.roundedBg(accent, dp(18).toFloat())
                setPadding(dp(18), dp(10), dp(18), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(10) }
                setOnClickListener {
                    YouTubeKeyDialog.show(this@YouTubePlayerActivity) {
                        renderContent()
                        if (currentQuery.isNotBlank() && SecureKeyStore.hasYouTubeApiKey(this@YouTubePlayerActivity)) {
                            runSearch(currentQuery)
                        }
                    }
                }
            })
            btnRow.addView(TextView(this).apply {
                text = "Open YouTube Music"
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = ResponsiveUi.roundedBg(
                    Color.parseColor("#252530"),
                    dp(18).toFloat(),
                    Color.parseColor("#33FFFFFF"),
                    1
                )
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener {
                    val q = URLEncoder.encode(currentQuery.ifBlank { etQuery.text.toString() }, "UTF-8")
                    openExternal("https://music.youtube.com/search?q=$q")
                }
            })
            card.addView(btnRow)
            contentArea.addView(card)
            return
        }

        if (isLoading) {
            contentArea.addView(ProgressBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(40)
                }
            })
            contentArea.addView(TextView(this).apply {
                text = "Searching YouTube…"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#B4B4BE"))
                setPadding(0, dp(12), 0, 0)
            })
            return
        }

        if (lastError != null) {
            contentArea.addView(TextView(this).apply {
                text = "Could not load YouTube results:\n$lastError"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FCA5A5"))
                setPadding(dp(16), dp(32), dp(16), dp(14))
            })
            val errBtns = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            errBtns.addView(TextView(this).apply {
                text = "Retry"
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ResponsiveUi.onAccentColor(accent))
                background = ResponsiveUi.roundedBg(accent, dp(18).toFloat())
                setPadding(dp(20), dp(9), dp(20), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener { runSearch(currentQuery.ifBlank { etQuery.text.toString() }) }
            })
            errBtns.addView(TextView(this).apply {
                text = "Edit Key"
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = ResponsiveUi.roundedBg(Color.parseColor("#252530"), dp(18).toFloat(), Color.parseColor("#33FFFFFF"), 1)
                setPadding(dp(18), dp(9), dp(18), dp(9))
                setOnClickListener { YouTubeKeyDialog.show(this@YouTubePlayerActivity) { renderContent() } }
            })
            contentArea.addView(errBtns)
            return
        }

        if (results.isEmpty()) {
            contentArea.addView(TextView(this).apply {
                text = if (currentQuery.isBlank()) {
                    "Search any song, artist, or video above.\nResults play right here in YouTube's official embedded player."
                } else {
                    "No embeddable YouTube results found for \"$currentQuery\".\nTry switching to All Videos."
                }
                gravity = Gravity.CENTER
                textSize = 13.5f
                setTextColor(Color.parseColor("#B4B4BE"))
                setPadding(dp(20), dp(42), dp(20), dp(16))
            })
            return
        }

        contentArea.addView(TextView(this).apply {
            text = "RESULTS (${results.size}) · ${if (musicOnly) "Music" else "All Videos"}"
            textSize = 11f
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#90909E"))
            setPadding(dp(4), dp(4), dp(4), dp(8))
        })

        results.forEach { video ->
            val playing = currentVideo?.videoId == video.videoId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(12), dp(9))
                background = if (playing) {
                    ResponsiveUi.roundedBg(
                        ResponsiveUi.withAlpha(accent, 34),
                        dp(12).toFloat(),
                        ResponsiveUi.withAlpha(accent, 140),
                        dp(1).coerceAtLeast(2)
                    )
                } else {
                    ResponsiveUi.roundedBg(
                        Color.parseColor("#181820"),
                        dp(12).toFloat(),
                        Color.parseColor("#18FFFFFF"),
                        1
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener { loadVideoIntoPlayer(video) }
            }

            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.parseColor("#24242E"))
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(54)).apply { marginEnd = dp(12) }
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(8).toFloat())
                    }
                }
            }
            loadThumbnail(thumb, video.thumbnailUrl)
            row.addView(thumb)

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = if (playing) ResponsiveUi.liveDotText(video.title) else video.title
                textSize = 13.5f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, if (playing) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(Color.WHITE)
            })
            col.addView(TextView(this).apply {
                text = if (playing) "${video.channelTitle} · Playing" else video.channelTitle
                textSize = 11.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (playing) ResponsiveUi.LIVE_GREEN else Color.parseColor("#B4B4BE"))
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(col)
            contentArea.addView(row)
        }
    }

    private fun loadThumbnail(view: ImageView, urlStr: String?) {
        view.setImageResource(R.drawable.cover_midnight)
        if (urlStr.isNullOrBlank() || !urlStr.startsWith("https://", ignoreCase = true)) return
        view.tag = urlStr
        thumbCache.get(urlStr)?.let {
            view.setImageBitmap(it)
            return
        }
        thumbExecutor.execute {
            val bmp = runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }.also { conn.disconnect() }
            }.getOrNull() ?: return@execute
            thumbCache.put(urlStr, bmp)
            runOnUiThread {
                if (view.tag == urlStr) view.setImageBitmap(bmp)
            }
        }
    }

    private fun exitFullscreen() {
        val v = customView ?: return
        fullscreenHost.removeView(v)
        fullscreenHost.visibility = View.GONE
        mainColumn.visibility = View.VISIBLE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    private fun requestAudioFocusForEmbed() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .build()
                .also { focusRequest = it }
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
    }

    private fun openExternal(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(this, "No app available to open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(etQuery.windowToken, 0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("yt_query", currentQuery)
        outState.putBoolean("yt_music_only", musicOnly)
        outState.putString("yt_vid", currentVideo?.videoId)
        outState.putString("yt_results", YouTubeApiClient.toJsonArray(results))
    }

    override fun onPause() {
        // Strictly comply with YouTube API Terms: pause embedded playback when not visible!
        if (::webView.isInitialized) {
            runCatching {
                webView.evaluateJavascript(
                    "document.querySelector('iframe')?.contentWindow?.postMessage('{\"event\":\"command\",\"func\":\"pauseVideo\",\"args\":\"\"}','*');",
                    null
                )
            }
            webView.onPause()
            webView.pauseTimers()
        }
        abandonAudioFocus()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.resumeTimers()
            webView.onResume()
        }
    }

    override fun onDestroy() {
        thumbExecutor.shutdownNow()
        if (::webView.isInitialized) {
            runCatching {
                webView.loadUrl("about:blank")
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.destroy()
            }
        }
        abandonAudioFocus()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_QUERY = "extra_query"

        fun open(context: Context, query: String = "") {
            val intent = Intent(context, YouTubePlayerActivity::class.java).apply {
                if (query.isNotBlank()) putExtra(EXTRA_QUERY, query.trim())
            }
            context.startActivity(intent)
        }
    }
}
