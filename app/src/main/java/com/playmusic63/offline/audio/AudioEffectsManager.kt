package com.playmusic63.offline.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import com.playmusic63.offline.data.EqSettings

class AudioEffectsManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var boundSessionId: Int = -1

    fun attachToSession(sessionId: Int, settings: EqSettings) {
        if (sessionId <= 0 || sessionId == boundSessionId) {
            apply(settings)
            return
        }
        release()
        boundSessionId = sessionId
        runCatching { equalizer = Equalizer(0, sessionId) }
        runCatching { bassBoost = BassBoost(0, sessionId) }
        runCatching { virtualizer = Virtualizer(0, sessionId) }
        apply(settings)
    }

    fun apply(settings: EqSettings) {
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = settings.enabled
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minLevel = range[0].toInt()
                val maxLevel = range[1].toInt()
                for (i in 0 until minOf(bands, settings.bandsDb.size)) {
                    val db = settings.bandsDb[i].coerceIn(-12, 12)
                    val target = ((db + 12) / 24.0 * (maxLevel - minLevel) + minLevel).toInt()
                        .coerceIn(minLevel, maxLevel).toShort()
                    eq.setBandLevel(i.toShort(), target)
                }
            }
        }
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = settings.enabled && settings.bassBoost > 0
                if (bb.strengthSupported) {
                    bb.setStrength((settings.bassBoost * 10).coerceIn(0, 1000).toShort())
                }
            }
        }
        runCatching {
            virtualizer?.let { vz ->
                vz.enabled = settings.enabled && settings.virtualizer > 0
                if (vz.strengthSupported) {
                    vz.setStrength((settings.virtualizer * 10).coerceIn(0, 1000).toShort())
                }
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        boundSessionId = -1
    }

    companion object {
        val FREQ_LABELS = arrayOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
        val PRESETS: LinkedHashMap<String, IntArray> = linkedMapOf(
            "Flat" to intArrayOf(0, 0, 0, 0, 0),
            "Normal" to intArrayOf(2, 0, 0, 1, 2),
            "Bass Boost" to intArrayOf(7, 5, 1, -1, -2),
            "Rock" to intArrayOf(5, 3, -1, 3, 5),
            "Pop" to intArrayOf(-1, 2, 4, 2, -1),
            "Jazz" to intArrayOf(3, 1, 0, 2, 4),
            "Classical" to intArrayOf(4, 2, -1, 3, 5),
            "Hip Hop" to intArrayOf(6, 4, 0, 1, 3),
            "Dance" to intArrayOf(5, 3, 0, 3, 4),
            "Vocal" to intArrayOf(-2, 1, 5, 3, 0)
        )
    }
}
