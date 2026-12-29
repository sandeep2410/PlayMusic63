package com.playmusic63.offline.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.Track
import java.net.URLEncoder

object FeatureDialogs {

    fun showPlaybackSpeedDialog(context: Context, service: PlaybackService?) {
        if (service == null) return
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val labels = speeds.map { if (it == 1.0f) "1.0× (Normal)" else "${it}×" }.toTypedArray()
        val cur = PlayMusicApp.instance.db.playbackSpeed
        val checked = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }.coerceAtLeast(2)
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Playback speed")
            .setSingleChoiceItems(labels, checked) { dialog, idx ->
                service.setPlaybackSpeed(speeds[idx])
                Toast.makeText(context, "Speed set to ${speeds[idx]}×", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showCrossfadeDialog(context: Context) {
        val db = PlayMusicApp.instance.db
        val cur = db.crossfadeSec
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 36, 56, 16)
        }
        val label = TextView(context).apply {
            text = if (cur == 0) "Off (Gapless)" else "${cur}s smooth volume crossfade"
            setTextColor(Color.WHITE)
            textSize = 14.5f
        }
        val sb = SeekBar(context).apply {
            max = 12
            progress = cur
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    label.text = if (p == 0) "Off (Gapless)" else "${p}s smooth volume crossfade"
                }
            })
        }
        wrap.addView(label); wrap.addView(sb)
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Crossfade")
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                db.crossfadeSec = sb.progress
                Toast.makeText(context, if (sb.progress == 0) "Crossfade off" else "Crossfade set to ${sb.progress}s", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showThemePicker(context: Context, onApplied: () -> Unit) {
        val db = PlayMusicApp.instance.db
        val keys = arrayOf("orange", "play", "emerald", "sapphire", "gold")
        val labels = arrayOf(
            "Classic Orange (#FF5722) · Energetic",
            "PLAY Signature Red (#E53935) · Bold",
            "Emerald Green (#1DB954) · Fresh",
            "Sapphire Blue (#3B82F6) · Universal",
            "Studio Gold (#F59E0B) · Warm & Acoustic"
        )
        val checked = keys.indexOf(db.themeAccent).coerceAtLeast(0)
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Theme accent")
            .setSingleChoiceItems(labels, checked) { dialog, idx ->
                db.themeAccent = keys[idx]
                dialog.dismiss()
                onApplied()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showSmartFiltersDialog(context: Context, onChanged: () -> Unit) {
        val db = PlayMusicApp.instance.db
        val repo = PlayMusicApp.instance.repository
        val durOpts = intArrayOf(0, 5, 15, 30, 60)
        val durLabels = arrayOf(
            "Min duration: 0s (Show all audio)",
            "Min duration: 5s",
            "Min duration: 15s",
            "Min duration: 30s",
            "Min duration: 60s"
        )
        val includeLabel = if (db.includeAllAudioFiles) {
            "✓ Include all audio files (WhatsApp, recordings, downloads)"
        } else {
            "Music-only mode (tap to include all audio)"
        }
        val items = durLabels + includeLabel + "Edit hidden folders…"
        val curLabel = if (db.minDurationSec == 0) "all audio" else "min ${db.minDurationSec}s"
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Smart library filters ($curLabel)")
            .setItems(items) { _, which ->
                when {
                    which < durOpts.size -> {
                        db.minDurationSec = durOpts[which]
                        repo.scanDeviceAsync { scanned, _ ->
                            Toast.makeText(context, "Found $scanned audio file(s)", Toast.LENGTH_SHORT).show()
                            onChanged()
                        }
                    }
                    which == durOpts.size -> {
                        db.includeAllAudioFiles = !db.includeAllAudioFiles
                        val msg = if (db.includeAllAudioFiles) "Scanning all device audio…" else "Scanning music tracks only…"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        repo.scanDeviceAsync { scanned, _ ->
                            Toast.makeText(context, "Found $scanned audio file(s)", Toast.LENGTH_SHORT).show()
                            onChanged()
                        }
                    }
                    else -> showHiddenFoldersEditor(context, onChanged)
                }
            }
            .show()
    }

    private fun showHiddenFoldersEditor(context: Context, onChanged: () -> Unit) {
        val db = PlayMusicApp.instance.db
        val repo = PlayMusicApp.instance.repository
        val input = EditText(context).apply {
            setText(db.hiddenFolders.joinToString(", "))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "Leave empty to show all folders"
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Hidden folders (comma-separated)")
            .setView(input)
            .setPositiveButton("Save & Rescan") { _, _ ->
                val set = input.text.toString().split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                db.hiddenFolders = set
                repo.scanDeviceAsync { scanned, _ ->
                    Toast.makeText(context, "Found $scanned audio file(s)", Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }
            .setNeutralButton("Show All") { _, _ ->
                db.hiddenFolders = emptySet()
                repo.scanDeviceAsync { scanned, _ ->
                    Toast.makeText(context, "Showing all folders ($scanned files)", Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showListeningStats(context: Context) {
        val repo = PlayMusicApp.instance.repository
        val tracks = repo.allTracks
        val totalPlays = tracks.sumOf { it.playCount }
        val estMinutes = tracks.sumOf { (it.playCount * (it.durationMs / 60_000.0)).toLong() }
        val topArtists = tracks.groupBy { it.artist }
            .mapValues { e -> e.value.sumOf { it.playCount } }
            .entries.sortedByDescending { it.value }.take(5)
        val topTracks = tracks.sortedByDescending { it.playCount }.take(5)
        val forgotten = tracks.count { it.playCount == 0 }
        val favRadios = repo.db.getFavoriteStations().size

        val sb = StringBuilder()
        sb.appendLine("Library: ${tracks.size} tracks · ${repo.getFolders().size} folders")
        sb.appendLine("Total plays: $totalPlays · Est. $estMinutes min listened")
        sb.appendLine("Favorite live radio stations: $favRadios")
        sb.appendLine("Unplayed gems: $forgotten tracks\n")
        sb.appendLine("Top Artists:")
        topArtists.forEachIndexed { i, e -> sb.appendLine("  ${i + 1}. ${e.key} (${e.value} plays)") }
        sb.appendLine("\nTop Tracks:")
        topTracks.forEachIndexed { i, t -> sb.appendLine("  ${i + 1}. ${t.title} (${t.playCount})") }

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("PLAY Replay · Offline Stats")
            .setMessage(sb.toString().trim())
            .setPositiveButton("Close", null)
            .show()
    }

    fun openOnYouTubeMusic(context: Context, track: Track) {
        val q = URLEncoder.encode("${track.title} ${track.artist}", "UTF-8")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/search?q=$q"))
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "No browser or YouTube Music app found", Toast.LENGTH_SHORT).show()
        }
    }
}
