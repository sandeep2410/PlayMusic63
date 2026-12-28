package com.playmusic63.offline.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.nio.charset.Charset

data class LyricLine(
    val timeMs: Long, // -1L for plain unsynced lyrics
    val text: String
)

data class TrackLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String
)

/**
 * 100% offline lyrics loader & parser supporting:
 * 1. User-attached .lrc / .txt lyrics saved locally
 * 2. Embedded ID3v2 USLT (unsynchronized) / SYLT (synchronized) lyrics inside MP3 files
 * 3. Sidecar .lrc / .txt files alongside local audio files
 * 4. Built-in synced LRC lyrics for included demo tracks
 */
object LyricsParser {

    private val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val cache = HashMap<String, TrackLyrics>()

    fun loadForTrack(context: Context, track: Track): TrackLyrics? {
        cache[track.id]?.let { return it }

        // 1. User-saved custom lyrics
        val prefs = context.getSharedPreferences("gpm63_lyrics", Context.MODE_PRIVATE)
        prefs.getString(track.id, null)?.takeIf { it.isNotBlank() }?.let { raw ->
            return parseRaw(raw, "Loaded .lrc / .txt").also { cache[track.id] = it }
        }

        // 2. Embedded ID3v2 lyrics (USLT / SYLT) from local file URI
        if (!track.isDemo) {
            extractEmbeddedId3Lyrics(context, track.uri)?.takeIf { it.isNotBlank() }?.let { raw ->
                return parseRaw(raw, "Embedded ID3 lyrics").also { cache[track.id] = it }
            }
            // 3. Sidecar .lrc / .txt file next to MediaStore audio
            findSidecarLyrics(context, track)?.let { (raw, ext) ->
                return parseRaw(raw, "Sidecar .$ext file").also { cache[track.id] = it }
            }
        }

        // 4. Built-in synced LRC lyrics for included demo tracks
        DEMO_LYRICS[track.id]?.let { raw ->
            return parseRaw(raw, "Synced offline lyrics").also { cache[track.id] = it }
        }

        return null
    }

    fun saveCustomLyrics(context: Context, trackId: String, rawText: String): TrackLyrics? {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return null
        context.getSharedPreferences("gpm63_lyrics", Context.MODE_PRIVATE)
            .edit().putString(trackId, cleaned).apply()
        val parsed = parseRaw(cleaned, "Loaded .lrc / .txt")
        cache[trackId] = parsed
        return parsed
    }

    fun clearCache(trackId: String) {
        cache.remove(trackId)
    }

    fun parseRaw(raw: String, sourceLabel: String): TrackLyrics {
        val syncedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val matches = lrcRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricText = trimmed.replace(lrcRegex, "").trim()
                if (lyricText.isNotEmpty() && !lyricText.startsWith("[")) {
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = m.groupValues.getOrNull(3).orEmpty()
                        val ms = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        syncedLines.add(LyricLine(min * 60_000L + sec * 1000L + ms, lyricText))
                    }
                }
            } else if (!trimmed.matches(Regex("""\[(ar|ti|al|by|offset|re|ve):.*]""", RegexOption.IGNORE_CASE))) {
                plainLines.add(LyricLine(-1L, trimmed))
            }
        }
        return if (syncedLines.isNotEmpty()) {
            TrackLyrics(syncedLines.sortedBy { it.timeMs }, isSynced = true, sourceLabel = sourceLabel)
        } else {
            TrackLyrics(plainLines, isSynced = false, sourceLabel = sourceLabel)
        }
    }

    fun activeLineIndex(lyrics: TrackLyrics, positionMs: Long): Int {
        if (!lyrics.isSynced || lyrics.lines.isEmpty()) return -1
        var idx = -1
        for (i in lyrics.lines.indices) {
            if (lyrics.lines[i].timeMs <= positionMs + 120L) idx = i else break
        }
        return idx
    }

    private fun findSidecarLyrics(context: Context, track: Track): Pair<String, String>? {
        return runCatching {
            val uri = Uri.parse(track.uri)
            val path = when (uri.scheme) {
                "file" -> uri.path
                "content" -> context.contentResolver.query(
                    uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null
                )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                else -> null
            } ?: return@runCatching null
            val base = path.substringBeforeLast('.')
            for (ext in listOf("lrc", "txt")) {
                val f = File("$base.$ext")
                if (f.exists() && f.canRead() && f.length() in 1..250_000) {
                    return@runCatching f.readText(Charsets.UTF_8) to ext
                }
            }
            null
        }.getOrNull()
    }

    private fun extractEmbeddedId3Lyrics(context: Context, uriString: String): String? {
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriString))?.use { stream ->
                val header = ByteArray(10)
                if (stream.read(header) != 10) return@use null
                if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                    return@use null
                }
                val ver = header[3].toInt() and 0xFF
                val tagSize = synchsafe(header, 6).coerceAtMost(2 * 1024 * 1024)
                val body = ByteArray(tagSize)
                var read = 0
                while (read < tagSize) {
                    val n = stream.read(body, read, tagSize - read)
                    if (n <= 0) break
                    read += n
                }
                var pos = 0
                while (pos + 10 < read) {
                    val id = String(body, pos, 4, Charsets.ISO_8859_1)
                    if (!id.matches(Regex("[A-Z0-9]{4}"))) break
                    val fsize = if (ver == 4) synchsafe(body, pos + 4) else bigEndianInt(body, pos + 4)
                    if (fsize <= 0 || pos + 10 + fsize > read) break
                    if (id == "USLT" && fsize > 6) {
                        val enc = body[pos + 10].toInt() and 0xFF
                        val start = pos + 14 // enc + 3-byte lang
                        val end = pos + 10 + fsize
                        var idx = start
                        // Skip short content descriptor null terminator
                        if (enc == 1 || enc == 2) {
                            while (idx + 1 < end && !(body[idx] == 0.toByte() && body[idx + 1] == 0.toByte())) idx += 2
                            idx += 2
                        } else {
                            while (idx < end && body[idx] != 0.toByte()) idx++
                            idx++
                        }
                        if (idx < end) {
                            val charset = when (enc) {
                                1 -> Charset.forName("UTF-16")
                                2 -> Charsets.UTF_16BE
                                3 -> Charsets.UTF_8
                                else -> Charsets.ISO_8859_1
                            }
                            return@use String(body, idx, end - idx, charset).trim('\u0000', ' ', '\n', '\r')
                        }
                    }
                    pos += 10 + fsize
                }
                null
            }
        }.getOrNull()
    }

    private fun synchsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)

    private fun bigEndianInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private val DEMO_LYRICS = mapOf(
        "demo-1" to """
            [00:00.00] Neon horizon fading into indigo
            [00:04.20] Warm amber reflections dancing slow
            [00:08.50] Analog pulse beneath the midnight sky
            [00:13.00] Every headlight drifting softly by
            [00:17.40] Hold this frequency until the dawn
            [00:21.20] Offline stereo playing on and on
        """.trimIndent(),
        "demo-2" to """
            [00:00.00] Raindrops tapping on the window glass
            [00:04.50] Old cassette reels turning warm and fast
            [00:09.00] Desk lamp glowing on a quiet street
            [00:13.80] Soft vinyl crackle underneath the beat
            [00:18.40] Keep the night still, let the chords unwind
        """.trimIndent(),
        "demo-3" to """
            [00:00.00] Copper light across the monolith
            [00:05.50] Floating weightless in the quiet drift
            [00:11.00] Slow horizons curving out of sight
            [00:16.50] Echoes breathing through the velvet night
            [00:21.50] Stillness ringing pure and wide
        """.trimIndent(),
        "demo-4" to """
            [00:00.00] Deep bass prism splitting beams of red
            [00:04.00] Teal shadows moving right across the bed
            [00:08.20] Four-on-the-floor inside the midnight room
            [00:12.60] Rising warmth cuts through the studio gloom
            [00:17.20] Spin the record till the morning glow
        """.trimIndent(),
        "demo-5" to """
            [00:00.00] Brass microphone under amber stage light
            [00:04.60] Ivory keys swaying softly tonight
            [00:09.40] Emerald shadows in the blue room hum
            [00:14.20] Gentle brush rhythm on the snare drum
            [00:18.80] Last train leaving, let the trio play
        """.trimIndent(),
        "demo-6" to """
            [00:00.00] Golden clouds over misty mountain lines
            [00:04.40] Cool dusk rolling through the quiet pines
            [00:08.80] Acoustic strings ringing clear and bright
            [00:13.50] Valleys resting in the fading light
            [00:18.20] Carry this melody home tonight
        """.trimIndent()
    )
}
