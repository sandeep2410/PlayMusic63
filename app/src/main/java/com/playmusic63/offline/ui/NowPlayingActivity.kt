package com.playmusic63.offline.ui

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.formatDuration
import com.playmusic63.offline.databinding.ActivityNowPlayingBinding
import com.playmusic63.offline.ui.adapters.AlbumSheetAdapter
import com.playmusic63.offline.ui.adapters.GlidingSheetPageTransformer
import com.playmusic63.offline.ui.adapters.QueueAdapter

class NowPlayingActivity : AppCompatActivity(), PlaybackService.Listener {

    private lateinit var binding: ActivityNowPlayingBinding
    private var service: PlaybackService? = null
    private var bound = false
    private var queueVisible = false
    private var userSeeking = false
    private var ignoringPageCallback = false
    private lateinit var queueAdapter: QueueAdapter
    private lateinit var sheetAdapter: AlbumSheetAdapter
    private var itemTouchHelper: ItemTouchHelper? = null

    private var currentTopColor = Color.parseColor("#18181B")
    private var currentDeckColor = Color.parseColor("#211B18")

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
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                service?.removeQueueItem(vh.bindingAdapterPosition)
                refreshQueue()
            }
        }).also { it.attachToRecyclerView(binding.rvQueue) }

        binding.btnNpCollapse.setOnClickListener { finish() }
        binding.btnNpEq.setOnClickListener { startActivity(Intent(this, EqualizerActivity::class.java)) }
        binding.btnNpQueue.setOnClickListener {
            queueVisible = !queueVisible
            binding.queuePanel.visibility = if (queueVisible) View.VISIBLE else View.GONE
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
            Toast.makeText(this, "Queue trimmed to current track", Toast.LENGTH_SHORT).show()
        }

        binding.fabNpPlay.setOnClickListener { service?.togglePlayPause() }
        binding.btnNpPrev.setOnClickListener { service?.skipPrevious() }
        binding.btnNpNext.setOnClickListener { service?.skipNext() }
        binding.btnNpShuffle.setOnClickListener { service?.toggleShuffle() }
        binding.btnNpRepeat.setOnClickListener { service?.cycleRepeatMode() }
        binding.btnNpThumbUp.setOnClickListener {
            val t = service?.currentTrack() ?: return@setOnClickListener
            PlayMusicApp.instance.repository.toggleRating(t.id, 1)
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
                val dur = service?.player?.duration?.takeIf { it > 0 } ?: service?.currentTrack()?.durationMs ?: 0L
                service?.player?.seekTo(((sb?.progress ?: 0) / 1000.0 * dur).toLong())
            }
        })

        // Crisp white status & nav bar icons on dark tinted backdrop
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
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
            if (userSeeking) return@runOnUiThread
            val pct = if (durationMs > 0) ((positionMs * 1000L) / durationMs).toInt().coerceIn(0, 1000) else 0
            binding.npSeekBar.progress = pct
            binding.tvNpElapsed.text = formatDuration(positionMs)
            binding.tvNpDuration.text = formatDuration(durationMs)
        }
    }

    override fun onSleepTimerChanged(remainingMs: Long?, endOfTrack: Boolean) {
        runOnUiThread {
            val t = service?.currentTrack()
            binding.tvNpStatusPill.text = when {
                endOfTrack -> "SLEEP: END OF TRACK"
                remainingMs != null && remainingMs > 0 -> "SLEEP ${formatDuration(remainingMs)}"
                else -> "OFFLINE · ${t?.format ?: "AUDIO"}${if (!t?.bitrate.isNullOrBlank()) " · ${t?.bitrate}" else ""}"
            }
        }
    }

    private fun refreshQueue() {
        val svc = service ?: return
        binding.tvQueueMeta.text = "${svc.queue.size} tracks · ${svc.queueSource} · Drag ≡ to reorder"
        queueAdapter.update(svc.queue, svc.queueIndex)
    }

    private fun animateColors(targetTop: Int, targetDeck: Int) {
        val startTop = (binding.npTopBar.background as? ColorDrawable)?.color ?: currentTopColor
        val startDeck = (binding.npDeck.background as? ColorDrawable)?.color ?: currentDeckColor
        currentTopColor = targetTop
        currentDeckColor = targetDeck
        ValueAnimator.ofArgb(startTop, targetTop).apply {
            duration = 420L
            addUpdateListener { anim ->
                val col = anim.animatedValue as Int
                binding.npTopBar.setBackgroundColor(col)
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
                binding.npDeck.setBackgroundColor(col)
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
            binding.vpAlbumSheets.postDelayed({ ignoringPageCallback = false }, 220L)
        }

        val rating = PlayMusicApp.instance.repository.getRating(t.id)
        binding.btnNpThumbUp.setImageResource(if (rating == 1) R.drawable.ic_thumb_up else R.drawable.ic_thumb_up_outline)
        binding.btnNpThumbDown.setImageResource(if (rating == -1) R.drawable.ic_thumb_down else R.drawable.ic_thumb_down_outline)

        binding.btnNpRepeat.setImageResource(
            if (svc.player.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat
        )

        if (PlayMusicApp.instance.db.dynamicTintEnabled) {
            ArtworkLoader.extractPalette(this, t.artUri, t.fallbackArtRes) { pal ->
                animateColors(pal.topBarColor, pal.deckColor)
                binding.fabNpPlay.backgroundTintList = ColorStateList.valueOf(pal.accentColor)
                binding.fabNpPlay.imageTintList = ColorStateList.valueOf(pal.onAccentColor)
                binding.npSeekBar.progressTintList = ColorStateList.valueOf(pal.accentColor)
                binding.npSeekBar.thumbTintList = ColorStateList.valueOf(pal.accentColor)
                binding.btnNpThumbUp.imageTintList = ColorStateList.valueOf(if (rating == 1) pal.accentColor else Color.WHITE)
                binding.btnNpThumbDown.imageTintList = ColorStateList.valueOf(if (rating == -1) pal.accentColor else Color.WHITE)
                binding.btnNpShuffle.imageTintList = ColorStateList.valueOf(if (svc.player.shuffleModeEnabled) pal.accentColor else Color.WHITE)
                binding.btnNpRepeat.imageTintList = ColorStateList.valueOf(if (svc.player.repeatMode != Player.REPEAT_MODE_OFF) pal.accentColor else Color.WHITE)
            }
        } else {
            val orange = Color.parseColor("#FF5722")
            animateColors(Color.parseColor("#18181B"), Color.parseColor("#211B18"))
            binding.fabNpPlay.backgroundTintList = ColorStateList.valueOf(orange)
            binding.npSeekBar.progressTintList = ColorStateList.valueOf(orange)
            binding.npSeekBar.thumbTintList = ColorStateList.valueOf(orange)
        }
        if (queueVisible) refreshQueue()
    }
}
