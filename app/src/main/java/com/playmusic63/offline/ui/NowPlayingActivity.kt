package com.playmusic63.offline.ui

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.LyricsParser
import com.playmusic63.offline.data.TrackLyrics
import com.playmusic63.offline.data.formatDuration
import com.playmusic63.offline.databinding.ActivityNowPlayingBinding
import com.playmusic63.offline.ui.adapters.AlbumSheetAdapter
import com.playmusic63.offline.ui.adapters.GlidingSheetPageTransformer
import com.playmusic63.offline.ui.adapters.LyricsAdapter
import com.playmusic63.offline.ui.adapters.QueueAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NowPlayingActivity : AppCompatActivity(), PlaybackService.Listener {

    private lateinit var binding: ActivityNowPlayingBinding
    private var service: PlaybackService? = null
    private var bound = false
    private var queueVisible = false
    private var lyricsVisible = false
    private var userSeeking = false
    private var ignoringPageCallback = false
    private lateinit var queueAdapter: QueueAdapter
    private lateinit var sheetAdapter: AlbumSheetAdapter
    private lateinit var lyricsAdapter: LyricsAdapter
    private var itemTouchHelper: ItemTouchHelper? = null

    private var currentLyrics: TrackLyrics? = null
    private var currentLyricsTrackId: String? = null
    private var currentAccentColor: Int = Color.parseColor("#FF5722")
    private var currentTopColor = Color.parseColor("#18181B")
    private var currentDeckColor = Color.parseColor("#211B18")

    private val lyricsPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val t = service?.currentTrack() ?: return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val text = runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
                if (!text.isNullOrBlank() && text.length <= 512_000) {
                    LyricsParser.saveCustomLyrics(this@NowPlayingActivity, t.id, text)
                    true
                } else false
            }
            if (saved) {
                currentLyricsTrackId = null
                loadLyricsForCurrentTrack(force = true)
                Toast.makeText(this@NowPlayingActivity, "Lyrics attached offline", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@NowPlayingActivity, "Could not read lyrics file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as PlaybackService.LocalBinder).getService()
            bound = true
            service?.addListener(this@NowPlayingActivity)
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service?.removeListener(this@NowPlayingActivity)
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNowPlayingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState != null) {
            queueVisible = savedInstanceState.getBoolean("queue_visible", false)
            lyricsVisible = savedInstanceState.getBoolean("lyrics_visible", false)
            binding.queuePanel.visibility = if (queueVisible) View.VISIBLE else View.GONE
            binding.lyricsPanel.visibility = if (lyricsVisible) View.VISIBLE else View.GONE
        }

        val isSideBySide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            ResponsiveUi.isTablet(this)
        if (isSideBySide) {
            WindowInsetsHelper.applySystemBarPadding(
                root = binding.npRoot,
                topView = binding.npTopBar,
                bottomView = binding.npDeck,
                applyHorizontalOnRoot = true
            )
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.npStage) { v, insets ->
                val bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                        androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                )
                v.setPadding(0, bars.top, 0, bars.bottom)
                insets
            }
        } else {
            WindowInsetsHelper.applySystemBarPadding(
                root = binding.npRoot,
                topView = binding.npTopBar,
                bottomView = binding.npDeck,
                applyHorizontalOnRoot = true
            )
        }
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)

        // Stacked Spotify-proportioned gliding album sheet deck
        sheetAdapter = AlbumSheetAdapter(onTap = { service?.togglePlayPause() })
        binding.vpAlbumSheets.adapter = sheetAdapter
        binding.vpAlbumSheets.offscreenPageLimit = 3
        binding.vpAlbumSheets.setPageTransformer(GlidingSheetPageTransformer())
        binding.vpAlbumSheets.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (ignoringPageCallback) return
                val svc = service ?: return
                if (position != svc.queueIndex && position in svc.queue.indices) {
                    svc.jumpToQueueIndex(position)
                }
            }
        })

        // Synced lyrics RecyclerView
        lyricsAdapter = LyricsAdapter { line ->
            if (line.timeMs >= 0L) {
                service?.player?.seekTo(line.timeMs)
            }
        }
        binding.rvLyrics.layoutManager = LinearLayoutManager(this)
        binding.rvLyrics.adapter = lyricsAdapter

        // Draggable queue RecyclerView
        queueAdapter = QueueAdapter(
            emptyList(), 0,
            onClick = { idx -> service?.jumpToQueueIndex(idx) },
            onRemove = { idx -> service?.removeQueueItem(idx); refreshQueue() },
            onStartDrag = { vh -> itemTouchHelper?.startDrag(vh) }
        )
        binding.rvQueue.layoutManager = LinearLayoutManager(this)
        binding.rvQueue.adapter = queueAdapter

        itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                val svc = service ?: return false
                svc.moveQueueItem(from, to)
                queueAdapter.moveItem(from, to, svc.queueIndex)
                sheetAdapter.update(svc.queue)
                updateNextSongPeek()
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                service?.removeQueueItem(vh.bindingAdapterPosition)
                refreshQueue()
                updateNextSongPeek()
            }
        }).also { it.attachToRecyclerView(binding.rvQueue) }

        binding.btnNpCollapse.setOnClickListener { finish() }
        binding.btnNpCast.setOnClickListener {
            CastOutputDialog.show(this, service) { updateCastIcon() }
        }
        binding.btnNpEq.setOnClickListener { startActivity(Intent(this, EqualizerActivity::class.java)) }

        binding.btnNpLyrics.setOnClickListener {
            lyricsVisible = !lyricsVisible
            if (lyricsVisible) queueVisible = false
            binding.lyricsPanel.visibility = if (lyricsVisible) View.VISIBLE else View.GONE
            binding.queuePanel.visibility = if (queueVisible) View.VISIBLE else View.GONE
            binding.btnNpLyrics.imageTintList = ColorStateList.valueOf(if (lyricsVisible) currentAccentColor else Color.WHITE)
            binding.btnNpQueue.imageTintList = ColorStateList.valueOf(if (queueVisible) currentAccentColor else Color.WHITE)
            if (lyricsVisible) loadLyricsForCurrentTrack(force = false)
        }
        binding.btnLoadLyrics.setOnClickListener {
            lyricsPicker.launch(arrayOf("text/*", "application/octet-stream"))
        }

        binding.btnNpQueue.setOnClickListener {
            queueVisible = !queueVisible
            if (queueVisible) lyricsVisible = false
            binding.queuePanel.visibility = if (queueVisible) View.VISIBLE else View.GONE
            binding.lyricsPanel.visibility = if (lyricsVisible) View.VISIBLE else View.GONE
            binding.btnNpQueue.imageTintList = ColorStateList.valueOf(if (queueVisible) currentAccentColor else Color.WHITE)
            binding.btnNpLyrics.imageTintList = ColorStateList.valueOf(if (lyricsVisible) currentAccentColor else Color.WHITE)
            if (queueVisible) refreshQueue()
        }
        binding.btnNpMore.setOnClickListener {
            val t = service?.currentTrack() ?: return@setOnClickListener
            Dialogs.showTrackMenu(this, t, service) { updateUi() }
        }
        binding.btnQueueSave.setOnClickListener {
            val ids = service?.queue?.map { it.id } ?: return@setOnClickListener
            Dialogs.showCreatePlaylist(this, ids)
        }
        binding.btnQueueTrim.setOnClickListener {
            service?.trimQueueToCurrent()
            refreshQueue()
            updateNextSongPeek()
            Toast.makeText(this, "Queue trimmed to current track", Toast.LENGTH_SHORT).show()
        }

        binding.nextSongStrip.setOnClickListener { service?.skipNext() }
        binding.fabNpPlay.setOnClickListener { service?.togglePlayPause() }
        binding.btnNpPrev.setOnClickListener { service?.skipPrevious() }
        binding.btnNpNext.setOnClickListener { service?.skipNext() }
        binding.btnNpShuffle.setOnClickListener { service?.toggleShuffle() }
        binding.btnNpRepeat.setOnClickListener { service?.cycleRepeatMode() }
        binding.btnNpThumbUp.setOnClickListener {
            val t = service?.currentTrack() ?: return@setOnClickListener
            if (t.isLiveStream) {
                val saved = PlayMusicApp.instance.repository.db.toggleFavoriteStation(t)
                Toast.makeText(this, if (saved) "Station saved to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
            } else {
                PlayMusicApp.instance.repository.toggleRating(t.id, 1)
            }
            updateUi()
        }
        binding.btnNpThumbDown.setOnClickListener {
            val t = service?.currentTrack() ?: return@setOnClickListener
            PlayMusicApp.instance.repository.toggleRating(t.id, -1)
            updateUi()
        }
        binding.tvNpStatusPill.setOnClickListener { Dialogs.showSleepTimer(this, service) }

        binding.npSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = service?.player?.duration?.takeIf { it > 0 } ?: service?.currentTrack()?.durationMs ?: 0L
                    binding.tvNpElapsed.text = formatDuration((progress / 1000.0 * dur).toLong())
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                userSeeking = false
                if (service?.currentTrack()?.isLiveStream == true) return
                val dur = service?.player?.duration?.takeIf { it > 0 } ?: service?.currentTrack()?.durationMs ?: 0L
                val pos = ((sb?.progress ?: 0) / 1000.0 * dur).toLong()
                service?.player?.seekTo(pos)
                syncLyricsPosition(pos)
            }
        })
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = PlaybackService.ACTION_LOCAL_BIND
        }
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

    override fun onPlaybackStateChanged() {
        runOnUiThread { updateUi() }
    }

    override fun onProgressUpdate(positionMs: Long, durationMs: Long) {
        runOnUiThread {
            val cur = service?.currentTrack()
            if (cur?.isLiveStream == true) {
                binding.npSeekBar.isEnabled = false
                binding.npSeekBar.progress = 1000
                binding.tvNpElapsed.text = "LIVE"
                binding.tvNpDuration.text = cur.streamCountry.ifBlank { cur.genre }
                return@runOnUiThread
            }
            binding.npSeekBar.isEnabled = true
            if (!userSeeking) {
                val pct = if (durationMs > 0) ((positionMs * 1000L) / durationMs).toInt().coerceIn(0, 1000) else 0
                binding.npSeekBar.progress = pct
                binding.tvNpElapsed.text = formatDuration(positionMs)
                binding.tvNpDuration.text = formatDuration(durationMs)
            }
            if (lyricsVisible) syncLyricsPosition(positionMs)
        }
    }

    override fun onSleepTimerChanged(remainingMs: Long?, endOfTrack: Boolean) {
        runOnUiThread {
            val t = service?.currentTrack()
            binding.tvNpStatusPill.text = when {
                endOfTrack -> "SLEEP: END OF TRACK"
                remainingMs != null && remainingMs > 0 -> "SLEEP ${formatDuration(remainingMs)}"
                t?.isLiveStream == true -> ResponsiveUi.liveDotText("LIVE · ${t.format} · ${t.bitrate}")
                else -> "OFFLINE · ${t?.format ?: "AUDIO"}${if (!t?.bitrate.isNullOrBlank()) " · ${t?.bitrate}" else ""}"
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("queue_visible", queueVisible)
        outState.putBoolean("lyrics_visible", lyricsVisible)
    }

    override fun onPlaybackError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshQueue() {
        val svc = service ?: return
        binding.tvQueueMeta.text = "${svc.queue.size} tracks · ${svc.queueSource} · Drag ≡ to reorder"
        queueAdapter.update(svc.queue, svc.queueIndex)
    }

    private fun updateNextSongPeek() {
        val svc = service ?: return
        if (svc.queue.size <= 1) {
            binding.nextSongStrip.visibility = View.GONE
            return
        }
        val nextIdx = (svc.queueIndex + 1) % svc.queue.size
        val nextTrack = svc.queue[nextIdx]
        binding.nextSongStrip.visibility = View.VISIBLE
        binding.tvNextPeek.text = "Up next · ${nextTrack.title} — ${nextTrack.artist}"
        ArtworkLoader.loadInto(binding.ivNextMini, nextTrack.artUri, nextTrack.fallbackArtRes, maxDimPx = 128)
        ArtworkLoader.loadInto(binding.ivNextBgArt, nextTrack.artUri, nextTrack.fallbackArtRes, maxDimPx = 320)
    }

    private fun loadLyricsForCurrentTrack(force: Boolean) {
        val svc = service ?: return
        val t = svc.currentTrack() ?: return
        if (!force && currentLyricsTrackId == t.id) return
        currentLyricsTrackId = t.id
        lifecycleScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                LyricsParser.loadForTrack(this@NowPlayingActivity, t)
            }
            if (currentLyricsTrackId != t.id) return@launch
            currentLyrics = parsed
            if (parsed == null || parsed.lines.isEmpty()) {
                binding.rvLyrics.visibility = View.GONE
                binding.tvLyricsEmpty.visibility = View.VISIBLE
                binding.tvLyricsSource.text = "No lyrics attached"
            } else {
                binding.tvLyricsEmpty.visibility = View.GONE
                binding.rvLyrics.visibility = View.VISIBLE
                binding.tvLyricsSource.text = if (parsed.isSynced) {
                    "${parsed.sourceLabel} · Tap line to seek"
                } else parsed.sourceLabel
                val pos = service?.player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val idx = LyricsParser.activeLineIndex(parsed, pos)
                lyricsAdapter.setData(parsed.lines, parsed.isSynced, idx, currentAccentColor)
                if (idx >= 0) binding.rvLyrics.scrollToPosition(idx)
            }
        }
    }

    private fun syncLyricsPosition(positionMs: Long) {
        val parsed = currentLyrics ?: return
        if (!parsed.isSynced) return
        val idx = LyricsParser.activeLineIndex(parsed, positionMs)
        if (lyricsAdapter.setActive(idx) && idx in parsed.lines.indices) {
            binding.rvLyrics.smoothScrollToPosition(idx)
        }
    }

    private fun animateColors(targetTop: Int, targetDeck: Int) {
        val startTop = (binding.npRoot.background as? ColorDrawable)?.color ?: currentTopColor
        val startDeck = currentDeckColor
        currentTopColor = targetTop
        currentDeckColor = targetDeck
        val isSideBySide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            ResponsiveUi.isTablet(this)
        val deckDrawable = binding.npDeck.background as? android.graphics.drawable.GradientDrawable
        ValueAnimator.ofArgb(startTop, targetTop).apply {
            duration = 420L
            addUpdateListener { anim ->
                val col = anim.animatedValue as Int
                if (!isSideBySide) binding.npTopBar.setBackgroundColor(col)
                binding.npRoot.setBackgroundColor(col)
                @Suppress("DEPRECATION")
                window.statusBarColor = col
            }
            start()
        }
        ValueAnimator.ofArgb(startDeck, targetDeck).apply {
            duration = 420L
            addUpdateListener { anim ->
                val col = anim.animatedValue as Int
                if (deckDrawable != null && !isSideBySide) {
                    (deckDrawable.mutate() as android.graphics.drawable.GradientDrawable).setColor(col)
                } else {
                    binding.npDeck.setBackgroundColor(col)
                }
                @Suppress("DEPRECATION")
                window.navigationBarColor = col
            }
            start()
        }
    }

    private fun updateUi() {
        val svc = service ?: return
        val t = svc.currentTrack() ?: return
        binding.tvNpTitle.text = t.title
        binding.tvNpSub.text = "${t.artist} — ${t.album}"
        binding.fabNpPlay.setImageResource(if (svc.player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)

        // Sync gliding sheet deck smoothly (animates sheet glide on Next/Prev/auto-advance!)
        sheetAdapter.update(svc.queue)
        if (binding.vpAlbumSheets.currentItem != svc.queueIndex && svc.queueIndex in svc.queue.indices) {
            ignoringPageCallback = true
            binding.vpAlbumSheets.setCurrentItem(svc.queueIndex, true)
            binding.vpAlbumSheets.postDelayed({ ignoringPageCallback = false }, 260L)
        }

        updateNextSongPeek()
        if (lyricsVisible || currentLyricsTrackId != t.id) loadLyricsForCurrentTrack(force = false)

        val rating = PlayMusicApp.instance.repository.getRating(t.id)
        val isLiked = if (t.isLiveStream) PlayMusicApp.instance.repository.db.isFavoriteStation(t.id) else rating == 1
        binding.btnNpThumbUp.setImageResource(if (isLiked) R.drawable.ic_thumb_up else R.drawable.ic_thumb_up_outline)
        binding.btnNpThumbDown.visibility = if (t.isLiveStream) View.GONE else View.VISIBLE
        binding.btnNpThumbDown.setImageResource(if (rating == -1) R.drawable.ic_thumb_down else R.drawable.ic_thumb_down_outline)

        if (svc.sleepTimerEndMs == null && !svc.sleepEndOfTrack) {
            binding.tvNpStatusPill.text = if (t.isLiveStream) {
                ResponsiveUi.liveDotText("LIVE · ${t.format} · ${t.bitrate}")
            } else {
                "OFFLINE · ${t.format}${if (t.bitrate.isNotBlank()) " · ${t.bitrate}" else ""}"
            }
        }

        binding.btnNpRepeat.setImageResource(
            if (svc.player.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat
        )

        if (PlayMusicApp.instance.db.dynamicTintEnabled) {
            ArtworkLoader.extractPalette(this, t.artUri, t.fallbackArtRes) { pal ->
                currentAccentColor = pal.accentColor
                val topBg = if (PlayMusicApp.instance.db.amoledBlack) Color.BLACK else pal.topBarColor
                val deckBg = if (PlayMusicApp.instance.db.amoledBlack) Color.BLACK else pal.deckColor
                animateColors(topBg, deckBg)
                binding.fabNpPlay.backgroundTintList = ColorStateList.valueOf(pal.accentColor)
                binding.fabNpPlay.imageTintList = ColorStateList.valueOf(pal.onAccentColor)
                binding.npSeekBar.progressTintList = ColorStateList.valueOf(pal.accentColor)
                binding.npSeekBar.thumbTintList = ColorStateList.valueOf(pal.accentColor)
                binding.btnNpThumbUp.imageTintList = ColorStateList.valueOf(if (isLiked) pal.accentColor else Color.WHITE)
                binding.btnNpThumbDown.imageTintList = ColorStateList.valueOf(if (rating == -1) pal.accentColor else Color.WHITE)
                binding.btnNpShuffle.imageTintList = ColorStateList.valueOf(if (svc.player.shuffleModeEnabled) pal.accentColor else Color.WHITE)
                binding.btnNpRepeat.imageTintList = ColorStateList.valueOf(if (svc.player.repeatMode != Player.REPEAT_MODE_OFF) pal.accentColor else Color.WHITE)
                binding.btnNpLyrics.imageTintList = ColorStateList.valueOf(if (lyricsVisible) pal.accentColor else Color.WHITE)
                binding.btnNpQueue.imageTintList = ColorStateList.valueOf(if (queueVisible) pal.accentColor else Color.WHITE)
            }
        } else {
            val db = PlayMusicApp.instance.db
            val accent = db.getAccentColorInt()
            currentAccentColor = accent
            val topBg = if (db.amoledBlack) Color.BLACK else Color.parseColor("#18181B")
            val deckBg = if (db.amoledBlack) Color.BLACK else Color.parseColor("#211B18")
            animateColors(topBg, deckBg)
            binding.fabNpPlay.backgroundTintList = ColorStateList.valueOf(accent)
            binding.fabNpPlay.imageTintList = ColorStateList.valueOf(ResponsiveUi.onAccentColor(accent))
            binding.npSeekBar.progressTintList = ColorStateList.valueOf(accent)
            binding.npSeekBar.thumbTintList = ColorStateList.valueOf(accent)
            binding.btnNpThumbUp.imageTintList = ColorStateList.valueOf(if (isLiked) accent else Color.WHITE)
            binding.btnNpThumbDown.imageTintList = ColorStateList.valueOf(if (rating == -1) accent else Color.WHITE)
            binding.btnNpShuffle.imageTintList = ColorStateList.valueOf(if (svc.player.shuffleModeEnabled) accent else Color.WHITE)
            binding.btnNpRepeat.imageTintList = ColorStateList.valueOf(if (svc.player.repeatMode != Player.REPEAT_MODE_OFF) accent else Color.WHITE)
            binding.btnNpLyrics.imageTintList = ColorStateList.valueOf(if (lyricsVisible) accent else Color.WHITE)
            binding.btnNpQueue.imageTintList = ColorStateList.valueOf(if (queueVisible) accent else Color.WHITE)
        }
        if (queueVisible) refreshQueue()
        updateCastIcon()
    }

    private fun updateCastIcon() {
        val summary = com.playmusic63.offline.audio.AudioOutputManager.activeOutputSummary(
            this,
            service?.preferredAudioDeviceId
        )
        binding.btnNpCast.setImageResource(
            if (summary.isExternal) R.drawable.ic_cast_connected else R.drawable.ic_cast
        )
        binding.btnNpCast.imageTintList = ColorStateList.valueOf(
            if (summary.isExternal) ResponsiveUi.LIVE_GREEN else Color.WHITE
        )
    }
}
