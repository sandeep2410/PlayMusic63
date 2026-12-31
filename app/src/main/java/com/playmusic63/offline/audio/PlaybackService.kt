package com.playmusic63.offline.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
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
        fun onPlaybackError(message: String) {}
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()
    val effectsManager = AudioEffectsManager()

    lateinit var player: ExoPlayer
        private set
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null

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

    private var isCrossfading = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (::player.isInitialized) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it > 0 } ?: (currentTrack()?.durationMs ?: 0L)
                listeners.forEach { it.onProgressUpdate(pos, dur) }

                // Smooth crossfade volume ramp when crossfadeSec > 0 on non-live tracks
                val cfSec = PlayMusicApp.instance.db.crossfadeSec
                val cur = currentTrack()
                if (cfSec > 0 && sleepTimerEndMs == null && cur?.isLiveStream == false && player.isPlaying && dur > (cfSec * 1000L + 2000L)) {
                    val cfMs = cfSec * 1000f
                    val remain = dur - pos
                    val targetVol = when {
                        remain in 1..(cfSec * 1000L) -> (remain / cfMs).coerceIn(0.08f, 1f)
                        pos < cfSec * 1000L && isCrossfading -> (pos / cfMs).coerceIn(0.15f, 1f)
                        else -> { isCrossfading = false; 1f }
                    }
                    player.volume = targetVol
                    if (remain <= cfSec * 1000L) isCrossfading = true
                } else if (sleepTimerEndMs == null && player.volume < 0.99f) {
                    player.volume = 1f
                }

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
            mainHandler.postDelayed(this, 250L)
        }
    }

    var preferredAudioDeviceId: Int? = null
        private set

    private var audioDeviceCallback: android.media.AudioDeviceCallback? = null

    fun activeOutputKey(): String =
        AudioOutputManager.activeOutputSummary(this, preferredAudioDeviceId).eqKey

    fun selectOutputRoute(route: AudioOutputManager.OutputRoute) {
        if (route.mediaRoute != null) {
            val mr = getSystemService(Context.MEDIA_ROUTER_SERVICE) as? android.media.MediaRouter
            runCatching {
                mr?.selectRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO, route.mediaRoute)
            }
        }
        if (route.audioDevice != null && ::player.isInitialized) {
            preferredAudioDeviceId = route.audioDevice.id
            runCatching { player.setPreferredAudioDevice(route.audioDevice) }
        } else if (route.kind == AudioOutputManager.OutputKind.SPEAKER && ::player.isInitialized) {
            preferredAudioDeviceId = null
            runCatching { player.setPreferredAudioDevice(null) }
        }
        if (::player.isInitialized && player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
            effectsManager.attachToSession(
                player.audioSessionId,
                PlayMusicApp.instance.db.getEqForOutput(activeOutputKey())
            )
        }
        notifyListeners()
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        PlayMusicApp.instance.db.playbackSpeed = clamped
        if (::player.isInitialized) player.setPlaybackSpeed(clamped)
        notifyListeners()
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // WAKE_MODE_NETWORK keeps CPU + Wi-Fi awake during screen-off / power button / live radio!
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.setPlaybackSpeed(PlayMusicApp.instance.db.playbackSpeed)

        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        val devCb = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>?) {
                if (::player.isInitialized && player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
                    effectsManager.attachToSession(
                        player.audioSessionId,
                        PlayMusicApp.instance.db.getEqForOutput(activeOutputKey())
                    )
                }
                notifyListeners()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>?) {
                if (preferredAudioDeviceId != null && removedDevices?.any { it.id == preferredAudioDeviceId } == true) {
                    preferredAudioDeviceId = null
                    if (::player.isInitialized) runCatching { player.setPreferredAudioDevice(null) }
                }
                if (::player.isInitialized && player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
                    effectsManager.attachToSession(
                        player.audioSessionId,
                        PlayMusicApp.instance.db.getEqForOutput(activeOutputKey())
                    )
                }
                notifyListeners()
            }
        }
        audioDeviceCallback = devCb
        runCatching { am?.registerAudioDeviceCallback(devCb, mainHandler) }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PLAY::PlaybackWakeLock").apply {
            setReferenceCounted(false)
        }

        val launchIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, NowPlayingActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val session = MediaSession.Builder(this, player)
            .setSessionActivity(launchIntent)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val pkg = controller.packageName
                    val trusted = pkg == packageName ||
                        pkg == "com.android.systemui" ||
                        pkg == "com.android.bluetooth" ||
                        pkg == "com.google.android.projection.gearhead" ||
                        controller.isTrusted
                    return if (trusted) {
                        super.onConnect(session, controller)
                    } else {
                        MediaSession.ConnectionResult.reject()
                    }
                }
            })
            .build()
        mediaSession = session
        addSession(session)

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.app_name)
                .build()
                .apply {
                    setSmallIcon(R.drawable.ic_headset)
                }
        )

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (sleepEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    cancelSleepTimer()
                    player.pause()
                }
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    isCrossfading = false
                }
                queueIndex = player.currentMediaItemIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                currentTrack()?.let {
                    PlayMusicApp.instance.repository.recordPlay(it)
                }
                if (player.playWhenReady) {
                    acquireWakeLock()
                    promoteToForeground()
                }
                notifyListeners()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    acquireWakeLock()
                    promoteToForeground()
                    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
                        effectsManager.attachToSession(
                            player.audioSessionId,
                            PlayMusicApp.instance.db.getEqForOutput(activeOutputKey())
                        )
                    }
                } else {
                    releaseWakeLock()
                }
                notifyListeners()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
                        effectsManager.attachToSession(
                            player.audioSessionId,
                            PlayMusicApp.instance.db.getEqForOutput(activeOutputKey())
                        )
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    releaseWakeLock()
                }
                notifyListeners()
            }

            override fun onPlayerError(error: PlaybackException) {
                val failedTitle = currentTrack()?.title ?: "track"
                listeners.forEach { it.onPlaybackError("Could not play \"$failedTitle\" — skipping") }
                // Avoid stopping the whole queue silently on a corrupt file
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                } else {
                    releaseWakeLock()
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

    private var isServiceStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        isServiceStarted = true
        if (player.playWhenReady || player.isPlaying) {
            acquireWakeLock()
            promoteToForeground(callStartService = false)
        }
        return START_STICKY
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "PLAY Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Ongoing offline music playback controls"
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun promoteToForeground(callStartService: Boolean = true) {
        if (callStartService && !isServiceStarted) {
            isServiceStarted = true
            runCatching {
                // Ensure service is explicitly "started" so unbindService() on screen-off never stops it
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, PlaybackService::class.java)
                )
            }
        }
        runCatching {
            val track = currentTrack()
            val launchIntent = PendingIntent.getActivity(
                this, 0,
                Intent(this, NowPlayingActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val fallbackNotif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_headset)
                .setContentTitle(track?.title ?: "PLAY")
                .setContentText(track?.let { "${it.artist} — ${it.album}" } ?: "Playing offline audio")
                .setContentIntent(launchIntent)
                .setOngoing(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, fallbackNotif, fgsType)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            wakeLock?.let { wl ->
                if (!wl.isHeld) {
                    // 4-hour safety timeout, renewed on every track change
                    wl.acquire(4 * 60 * 60 * 1000L)
                }
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        }
    }

    private val artworkBytesCache = HashMap<String, ByteArray>()

    private fun Track.resolveArtworkBytes(): ByteArray? {
        val key = artUri?.takeIf { it.isNotBlank() && !it.startsWith("http") } ?: "res:$fallbackArtRes"
        artworkBytesCache[key]?.let { return it }
        val bmp = runCatching {
            if (!artUri.isNullOrBlank() && !artUri.startsWith("http")) {
                val parsedUri = Uri.parse(artUri)
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(parsedUri)?.use { stream ->
                    android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
                }
                var sample = 1
                while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                contentResolver.openInputStream(parsedUri)?.use { stream ->
                    android.graphics.BitmapFactory.decodeStream(stream, null, opts)
                }
            } else {
                val res = if (fallbackArtRes != 0) fallbackArtRes else R.drawable.cover_midnight
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                android.graphics.BitmapFactory.decodeResource(resources, res, opts)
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
        // Keep playing in the background when user swipes away recents while music is playing!
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            releaseWakeLock()
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        return if (intent?.action == ACTION_LOCAL_BIND) binder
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
            acquireWakeLock()
            promoteToForeground()
            player.play()
            currentTrack()?.let { PlayMusicApp.instance.repository.recordPlay(it) }
        }
        notifyListeners()
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            acquireWakeLock()
            promoteToForeground()
            player.play()
        }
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
            acquireWakeLock()
            promoteToForeground()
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
        val key = activeOutputKey()
        PlayMusicApp.instance.db.setEqForOutput(key, settings)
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
        isServiceStarted = false
        mainHandler.removeCallbacks(tickRunnable)
        audioDeviceCallback?.let { cb ->
            val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            runCatching { am?.unregisterAudioDeviceCallback(cb) }
        }
        audioDeviceCallback = null
        releaseWakeLock()
        effectsManager.release()
        mediaSession?.release()
        player.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_LOCAL_BIND = "com.playmusic63.offline.LOCAL_BIND"
        private const val CHANNEL_ID = "playmusic63_playback"
        private const val NOTIFICATION_ID = 1001
    }
}
