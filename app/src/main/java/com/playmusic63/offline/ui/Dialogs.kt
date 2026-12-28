package com.playmusic63.offline.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.widget.EditText
import android.widget.Toast
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.PlaylistItem
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.data.formatDuration

object Dialogs {

    fun showTrackMenu(
        context: Context,
        track: Track,
        service: PlaybackService?,
        playlistId: String? = null,
        onChanged: () -> Unit = {}
    ) {
        val repo = PlayMusicApp.instance.repository
        val rated = repo.getRating(track.id) == 1
        val isFavRadio = track.isLiveStream && repo.db.isFavoriteStation(track.id)
        val options = mutableListOf(
            "Play next",
            "Add to queue",
            "Add to playlist…",
            if (track.isLiveStream) (if (isFavRadio) "Remove favorite station" else "Save favorite station")
            else "Start offline mix",
            if (rated) "Remove Thumbs up" else "Thumbs up",
            "Playback speed…",
            "Find on YouTube Music",
            "Go to artist",
            "Go to album",
            "Track details"
        )
        if (playlistId != null) options.add("Remove from playlist")

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(track.title)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Play next" -> {
                        service?.playNextInQueue(track)
                        Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                    }
                    "Add to queue" -> {
                        service?.addToQueue(track)
                        Toast.makeText(context, "Added to queue", Toast.LENGTH_SHORT).show()
                    }
                    "Add to playlist…" -> showAddToPlaylist(context, listOf(track.id), onChanged)
                    "Save favorite station", "Remove favorite station" -> {
                        val saved = repo.db.toggleFavoriteStation(track)
                        Toast.makeText(context, if (saved) "Station saved to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
                        onChanged()
                    }
                    "Start offline mix" -> {
                        service?.playQueue(repo.buildOfflineMix(track), 0, "${track.genre} Mix")
                        context.startActivity(Intent(context, NowPlayingActivity::class.java))
                    }
                    "Thumbs up", "Remove Thumbs up" -> {
                        val r = repo.toggleRating(track.id, 1)
                        Toast.makeText(context, if (r == 1) "Added to Thumbs Up" else "Rating removed", Toast.LENGTH_SHORT).show()
                        onChanged()
                    }
                    "Playback speed…" -> FeatureDialogs.showPlaybackSpeedDialog(context, service)
                    "Find on YouTube Music" -> FeatureDialogs.openOnYouTubeMusic(context, track)
                    "Go to artist" -> DetailActivity.open(context, "artist", track.artist)
                    "Go to album" -> DetailActivity.open(context, "album", track.album)
                    "Track details" -> showTrackInfo(context, track)
                    "Remove from playlist" -> {
                        if (playlistId != null) {
                            repo.db.removeTrackFromPlaylist(playlistId, track.id)
                            Toast.makeText(context, "Removed from playlist", Toast.LENGTH_SHORT).show()
                            onChanged()
                        }
                    }
                }
            }.show()
    }

    fun showAddToPlaylist(context: Context, trackIds: List<String>, onDone: () -> Unit = {}) {
        val repo = PlayMusicApp.instance.repository
        val pls = repo.getUserPlaylists()
        val labels = listOf("+ Create new playlist…") + pls.map { "${it.name} (${it.trackIds.size})" }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Add to playlist")
            .setItems(labels.toTypedArray()) { _, idx ->
                if (idx == 0) {
                    showCreatePlaylist(context, trackIds, onDone)
                } else {
                    val pl = pls[idx - 1]
                    trackIds.forEach { repo.db.addTrackToPlaylist(pl.id, it) }
                    Toast.makeText(context, "Added to ${pl.name}", Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }.show()
    }

    fun showCreatePlaylist(context: Context, initialTrackIds: List<String>, onDone: () -> Unit = {}) {
        val input = EditText(context).apply {
            hint = "Playlist name"
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.GRAY)
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("New playlist")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Offline Playlist" }
                PlayMusicApp.instance.repository.db.createPlaylist(name, initialTrackIds)
                Toast.makeText(context, "Created \"$name\"", Toast.LENGTH_SHORT).show()
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showPlaylistMenu(context: Context, pl: PlaylistItem, service: PlaybackService?, onChanged: () -> Unit) {
        val repo = PlayMusicApp.instance.repository
        val items = arrayOf("Play", "Shuffle", "Rename", "Delete")
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(pl.name)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> service?.playQueue(pl.trackIds.mapNotNull { repo.trackById(it) }, 0, pl.name)
                    1 -> service?.playQueue(pl.trackIds.mapNotNull { repo.trackById(it) }.shuffled(), 0, pl.name)
                    2 -> {
                        val input = EditText(context).apply { setText(pl.name); setTextColor(android.graphics.Color.WHITE) }
                        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Rename playlist")
                            .setView(input)
                            .setPositiveButton("Save") { _, _ ->
                                val v = input.text.toString().trim()
                                if (v.isNotEmpty()) { repo.db.renamePlaylist(pl.id, v); onChanged() }
                            }
                            .setNegativeButton("Cancel", null).show()
                    }
                    3 -> { repo.db.deletePlaylist(pl.id); onChanged() }
                }
            }.show()
    }

    fun showTrackInfo(context: Context, t: Track) {
        val msg = """
            Artist: ${t.artist}
            Album: ${t.album}
            Genre: ${t.genre}
            Year: ${t.year}
            Duration: ${formatDuration(t.durationMs)}
            Format: ${t.format} ${t.bitrate}
            Plays: ${t.playCount}
            Source: ${if (t.isDemo) "Built-in Offline Synth WAV" else "Local Device File"}
        """.trimIndent()
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(t.title)
            .setMessage(msg)
            .setPositiveButton("Close", null)
            .show()
    }

    fun showSleepTimer(context: Context, service: PlaybackService?) {
        if (service == null) return
        val options = arrayOf("5 minutes", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "End of current track", "Turn off timer")
        val mins = intArrayOf(5, 15, 30, 45, 60)
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Sleep timer (10s fade-out)")
            .setItems(options) { _, which ->
                when (which) {
                    in 0..4 -> {
                        service.setSleepTimerMinutes(mins[which], true)
                        Toast.makeText(context, "Sleep timer set for ${mins[which]} min", Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
                        service.setSleepEndOfTrack()
                        Toast.makeText(context, "Will pause at end of track", Toast.LENGTH_SHORT).show()
                    }
                    6 -> {
                        service.cancelSleepTimer()
                        Toast.makeText(context, "Sleep timer canceled", Toast.LENGTH_SHORT).show()
                    }
                }
            }.show()
    }
}
