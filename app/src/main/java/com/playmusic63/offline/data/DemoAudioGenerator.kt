package com.playmusic63.offline.data

import android.content.Context
import android.net.Uri
import com.playmusic63.offline.R
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Generates 6 lush stereo WAV demo loops on first launch so playback works immediately offline
 * even on a fresh device or emulator without any MP3 files.
 */
object DemoAudioGenerator {

    private data class Spec(
        val id: String,
        val fileName: String,
        val title: String,
        val artist: String,
        val album: String,
        val genre: String,
        val mood: String,
        val year: Int,
        val artRes: Int,
        val bpm: Double,
        val rootMidi: Int,
        val chords: Array<IntArray>,
        val durationSec: Int,
        val style: String
    )

    private val specs = listOf(
        Spec("demo-1", "midnight_horizon.wav", "Midnight Horizon", "Kairo Pulse", "Analog Skies",
            "Synthwave", "Late Night", 2024, R.drawable.cover_midnight, 108.0, 57,
            arrayOf(intArrayOf(0,3,7,10), intArrayOf(-4,0,3,7), intArrayOf(-7,-4,0,3), intArrayOf(-2,2,5,9)),
            24, "synth"),
        Spec("demo-2", "rainy_cassette.wav", "Rainy Cassette", "Nora Tape", "Desk Lamp Sessions",
            "Lo-Fi", "Focus", 2025, R.drawable.cover_rainy, 78.0, 53,
            arrayOf(intArrayOf(0,4,7,11), intArrayOf(-3,0,4,7), intArrayOf(-7,-3,0,4), intArrayOf(-5,-1,2,5)),
            24, "lofi"),
        Spec("demo-3", "solar_drift.wav", "Solar Drift", "Copper Wave", "Monolith Echo",
            "Ambient", "Chill", 2023, R.drawable.cover_solar, 64.0, 48,
            arrayOf(intArrayOf(0,7,11,14), intArrayOf(-3,4,7,11), intArrayOf(5,9,12,16), intArrayOf(2,7,11,14)),
            26, "ambient"),
        Spec("demo-4", "velvet_prism.wav", "Velvet Prism", "Dusk Division", "Refraction EP",
            "Deep House", "Deep Bass", 2025, R.drawable.cover_velvet, 120.0, 52,
            arrayOf(intArrayOf(0,3,7,10), intArrayOf(5,8,12,15), intArrayOf(3,7,10,14), intArrayOf(7,10,14,17)),
            22, "house"),
        Spec("demo-5", "indigo_keys.wav", "Indigo Keys", "Harbor Trio", "Blue Room Live",
            "Jazz", "Jazz Lounge", 2022, R.drawable.cover_indigo, 88.0, 55,
            arrayOf(intArrayOf(0,4,7,11), intArrayOf(5,9,12,16), intArrayOf(2,5,9,12), intArrayOf(7,11,14,17)),
            24, "jazz"),
        Spec("demo-6", "autumn_ridge.wav", "Autumn Ridge", "Pine & Wire", "Golden Valley",
            "Acoustic", "Acoustic Dusk", 2024, R.drawable.cover_autumn, 96.0, 50,
            arrayOf(intArrayOf(0,4,7,12), intArrayOf(7,11,14,19), intArrayOf(9,12,16,21), intArrayOf(5,9,12,17)),
            24, "acoustic")
    )

    fun ensureDemoTracks(context: Context): List<Track> {
        val dir = File(context.filesDir, "demo_tracks").apply { mkdirs() }
        val now = System.currentTimeMillis()
        return specs.mapIndexed { idx, spec ->
            val file = File(dir, spec.fileName)
            if (!file.exists() || file.length() < 1000L) {
                writeWav(file, spec)
            }
            Track(
                id = spec.id,
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                genre = spec.genre,
                mood = spec.mood,
                year = spec.year,
                trackNo = idx + 1,
                durationMs = spec.durationSec * 1000L,
                uri = Uri.fromFile(file).toString(),
                fallbackArtRes = spec.artRes,
                format = "WAV",
                bitrate = "705 kbps",
                isDemo = true,
                addedAt = now - (6 - idx) * 86_400_000L
            )
        }
    }

    private fun midiFreq(midi: Double): Double = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

    private fun writeWav(outFile: File, spec: Spec) {
        val sr = 22050
        val totalSamples = sr * spec.durationSec
        val barSec = 4.0 * 60.0 / spec.bpm
        val dataBytes = totalSamples * 2
        val pcm = ByteArray(dataBytes)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sr
            val barIdx = (t / barSec).toInt() % spec.chords.size
            val barT = t % barSec
            val chord = spec.chords[barIdx]
            val envPad = sin((barT / barSec) * PI).coerceAtLeast(0.0).pow(0.45)

            var sample = 0.0
            for ((ci, semi) in chord.withIndex()) {
                val f = midiFreq((spec.rootMidi + semi).toDouble())
                val detune = if (ci % 2 == 0) 0.997 else 1.003
                val pad = sin(2.0 * PI * f * detune * t) +
                    if (spec.style == "synth" || spec.style == "house") 0.25 * sin(4.0 * PI * f * t) else 0.0
                sample += pad * 0.14 * envPad
            }
            // Warm bass pulse
            val bassFreq = midiFreq((spec.rootMidi - 12 + chord[0]).toDouble())
            val beatSec = 60.0 / spec.bpm
            val beatT = t % beatSec
            val bassEnv = exp(-beatT * if (spec.style == "ambient") 1.2 else 4.2)
            sample += sin(2.0 * PI * bassFreq * t) * (if (spec.style == "ambient") 0.18 else 0.26) * bassEnv

            // Gentle arpeggio pluck
            val eighthSec = beatSec / 2.0
            val stepIdx = (t / eighthSec).toInt()
            val stepT = t % eighthSec
            if (spec.style == "synth" || spec.style == "acoustic" || spec.style == "ambient") {
                val arpFreq = midiFreq((spec.rootMidi + 12 + chord[stepIdx % chord.size]).toDouble())
                sample += sin(2.0 * PI * arpFreq * t) * 0.10 * exp(-stepT * 9.0)
            }
            // Soft kick on downbeat for rhythmic tracks
            if ((spec.style == "house" || spec.style == "synth" || spec.style == "lofi") && beatT < 0.18) {
                val kickF = 115.0 * exp(-beatT * 18.0) + 38.0
                sample += sin(2.0 * PI * kickF * beatT) * 0.26 * exp(-beatT * 14.0)
            }

            // Smooth overall fade-in/out
            val fadeIn = (t / 0.5).coerceAtMost(1.0)
            val fadeOut = ((spec.durationSec - t) / 0.8).coerceAtMost(1.0)
            val clamped = (sample * fadeIn * fadeOut).coerceIn(-0.95, 0.95)
            val s16 = (clamped * 32767.0).toInt().toShort()
            pcm[i * 2] = (s16.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s16.toInt() shr 8) and 0xFF).toByte()
        }

        FileOutputStream(outFile).use { os ->
            fun writeStr(s: String) = os.write(s.toByteArray(Charsets.US_ASCII))
            fun writeInt(v: Int) = os.write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()))
            fun writeShort(v: Int) = os.write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte()))
            writeStr("RIFF"); writeInt(36 + dataBytes); writeStr("WAVE")
            writeStr("fmt "); writeInt(16); writeShort(1); writeShort(1)
            writeInt(sr); writeInt(sr * 2); writeShort(2); writeShort(16)
            writeStr("data"); writeInt(dataBytes); os.write(pcm)
        }
    }
}
