package com.playmusic63.offline.audio

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.data.EqSettings
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.ui.NowPlayingActivity

class PlaybackService : MediaSessionService() {

    inner class LocalBinder : Binder() {
        fun getService(): PlaybackService = this@PlaybackService
    }

    interface Listener {
        fun onPlaybackStateChanged()
        fun onProgressUpdate(positionMs: Long, durationMs: Long)
        fun onSleepTimerChanged(remainingMs: Long?, endOfTrack: Boolean)
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()
    val effectsManager = AudioEffectsManager()

    lateinit var player: ExoPlayer
        private set
    private var mediaSession: MediaSession? = null

    val queue = mutableListOf<Track>()
    var queueIndex: Int = 0
        private set
    var queueSource: String = "My Library"
        private set

    var sleepTimerEndMs: Long? = null
        private set
    var sleepEndOfTrack: Boolean = false
        private set
    var sleepFadeOut: Boolean = true

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (::player.isInitialized) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it > 0 } ?: (currentTrack()?.durationMs ?: 0L)
                listeners.forEach { it.onProgressUpdate(pos, dur) }

                sleepTimerEndMs?.let { endMs ->
                    val rem = endMs - System.currentTimeMillis()
                    if (sleepFadeOut && rem in 1..10_000) {
                        player.volume = (rem / 10_000f).coerceIn(0f, 1f)
                    }
                    if (rem <= 0L) {
                        cancelSleepTimer()
                        player.pause()
                    } else {
                        listeners.forEach { it.onSleepTimerChanged(rem, false) }
                    }
                }
            }
            mainHandler.postDelayed(this, 300L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        val launchIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, NowPlayingActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(launchIntent)
            .build()

        setMediaNotificationProvider(
            androidx.media3.session.DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(1001)
                .setChannelId("playmusic63_playback")
                .setChannelName(com.playmusic63.offline.R.string.app_name)
                .build()
                .apply {
                    setSmallIcon(com.playmusic63.offline.R.drawable.ic_headset)
                }
        )

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (sleepEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    cancelSleepTimer()
                    player.pause()
                }
                queueIndex = player.currentMediaItemIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                currentTrack()?.let {
                    PlayMusicApp.instance.repository.recordPlay(it)
                }
                notifyListeners()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    effectsManager.attachToSession(player.audioSessionId, PlayMusicApp.instance.db.eqSettings)
                }
                notifyListeners()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    effectsManager.attachToSession(player.audioSessionId, PlayMusicApp.instance.db.eqSettings)
                }
                notifyListeners()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = notifyListeners()
            override fun onRepeatModeChanged(repeatMode: Int) = notifyListeners()
        })

        // Preload initial demo queue asynchronously once ready
        PlayMusicApp.instance.repository.onReady {
            if (queue.isEmpty()) {
                val initial = PlayMusicApp.instance.repository.allTracks
                if (initial.isNotEmpty()) {
                    setQueueInternal(initial, 0, "My Library", autoPlay = false)
                }
            }
        }
        mainHandler.post(tickRunnable)
    }

    private val artworkBytesCache = HashMap<String, ByteArray>()

    private fun Track.resolveArtworkBytes(): ByteArray? {
        val key = artUri?.takeIf { it.isNotBlank() } ?: "res:$fallbackArtRes"
        artworkBytesCache[key]?.let { return it }
        val bmp = runCatching {
            if (!artUri.isNullOrBlank()) {
                contentResolver.openInputStream(Uri.parse(artUri))?.use { stream ->
                    android.graphics.BitmapFactory.decodeStream(stream)
                }
            } else {
                val res = if (fallbackArtRes != 0) fallbackArtRes else com.playmusic63.offline.R.drawable.cover_midnight
                android.graphics.BitmapFactory.decodeResource(resources, res)
            }
        }.getOrNull() ?: return null
        val scaled = if (bmp.width > 512 || bmp.height > 512) {
            android.graphics.Bitmap.createScaledBitmap(bmp, 512, 512, true)
        } else bmp
        val baos = java.io.ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, baos)
        val bytes = baos.toByteArray()
        artworkBytesCache[key] = bytes
        return bytes
    }

    private fun Track.toMediaItem(): MediaItem {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setGenre(genre)
            .setIsPlayable(true)
        resolveArtworkBytes()?.let { bytes ->
            metaBuilder.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        } ?: artUri?.takeIf { it.isNotBlank() }?.let {
            metaBuilder.setArtworkUri(Uri.parse(it))
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        return if (intent?.action == "com.playmusic63.offline.LOCAL_BIND") binder
        else super.onBind(intent)
    }

    fun addListener(l: Listener) {
        listeners.add(l)
        l.onPlaybackStateChanged()
        l.onSleepTimerChanged(sleepTimerEndMs?.minus(System.currentTimeMillis()), sleepEndOfTrack)
    }

    fun removeListener(l: Listener) { listeners.remove(l) }

    private fun notifyListeners() {
        listeners.forEach { it.onPlaybackStateChanged() }
    }

    fun currentTrack(): Track? = queue.getOrNull(queueIndex)

    fun playQueue(tracks: List<Track>, startIndex: Int, sourceLabel: String) {
        if (tracks.isEmpty()) return
        setQueueInternal(tracks, startIndex, sourceLabel, autoPlay = true)
    }

    private fun setQueueInternal(tracks: List<Track>, startIndex: Int, sourceLabel: String, autoPlay: Boolean) {
        queue.clear()
        queue.addAll(tracks)
        queueIndex = startIndex.coerceIn(0, tracks.size - 1)
        queueSource = sourceLabel

        player.setMediaItems(tracks.map { it.toMediaItem() }, queueIndex, 0L)
        player.prepare()
        if (autoPlay) {
            player.play()
            currentTrack()?.let { PlayMusicApp.instance.repository.recordPlay(it) }
        }
        notifyListeners()
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun skipNext() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
        else if (queue.isNotEmpty()) player.seekTo(0, 0L)
    }

    fun skipPrevious() {
        if (player.currentPosition > 3000L) player.seekTo(0L)
        else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        else if (queue.isNotEmpty()) player.seekTo(queue.size - 1, 0L)
    }

    fun jumpToQueueIndex(index: Int) {
        if (index in queue.indices) {
            queueIndex = index
            player.seekTo(index, 0L)
            player.play()
            notifyListeners()
        }
    }

    fun playNextInQueue(track: Track) {
        val insertIdx = (queueIndex + 1).coerceAtMost(queue.size)
        queue.add(insertIdx, track)
        player.addMediaItem(insertIdx, track.toMediaItem())
        notifyListeners()
    }

    fun addToQueue(track: Track) {
        queue.add(track)
        player.addMediaItem(track.toMediaItem())
        notifyListeners()
    }

    fun moveQueueItem(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val item = queue.removeAt(from)
        queue.add(to, item)
        player.moveMediaItem(from, to)
        queueIndex = player.currentMediaItemIndex.coerceIn(0, queue.size - 1)
    }

    fun removeQueueItem(index: Int) {
        if (queue.size <= 1 || index !in queue.indices) return
        queue.removeAt(index)
        player.removeMediaItem(index)
        queueIndex = player.currentMediaItemIndex.coerceIn(0, queue.size - 1)
        notifyListeners()
    }

    fun trimQueueToCurrent() {
        val cur = currentTrack() ?: return
        setQueueInternal(listOf(cur), 0, queueSource, autoPlay = player.isPlaying)
    }

    fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        notifyListeners()
    }

    fun cycleRepeatMode() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        notifyListeners()
    }

    fun applyEq(settings: EqSettings) {
        PlayMusicApp.instance.db.eqSettings = settings
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
            effectsManager.attachToSession(player.audioSessionId, settings)
        }
    }

    fun setSleepTimerMinutes(minutes: Int, fadeOut: Boolean) {
        sleepFadeOut = fadeOut
        sleepEndOfTrack = false
        sleepTimerEndMs = System.currentTimeMillis() + minutes * 60_000L
        player.volume = 1f
        listeners.forEach { it.onSleepTimerChanged(minutes * 60_000L, false) }
    }

    fun setSleepEndOfTrack() {
        sleepTimerEndMs = null
        sleepEndOfTrack = true
        player.volume = 1f
        listeners.forEach { it.onSleepTimerChanged(null, true) }
    }

    fun cancelSleepTimer() {
        sleepTimerEndMs = null
        sleepEndOfTrack = false
        player.volume = 1f
        listeners.forEach { it.onSleepTimerChanged(null, false) }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(tickRunnable)
        effectsManager.release()
        mediaSession?.release()
        player.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_LOCAL_BIND = "com.playmusic63.offline.LOCAL_BIND"
    }
}
