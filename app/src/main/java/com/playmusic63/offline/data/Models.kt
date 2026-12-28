package com.playmusic63.offline.data

import androidx.annotation.DrawableRes

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val mood: String,
    val year: Int,
    val trackNo: Int,
    val durationMs: Long,
    val uri: String,
    val artUri: String? = null,
    @DrawableRes val fallbackArtRes: Int = 0,
    val format: String = "AUDIO",
    val bitrate: String = "",
    val isDemo: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    var playCount: Int = 0,
    var lastPlayed: Long = 0L,
    val isLiveStream: Boolean = false,
    val streamCountry: String = "",
    val stationUuid: String = "",
    val folder: String = ""
)

data class FolderItem(
    val name: String,
    val artUri: String?,
    @DrawableRes val fallbackArtRes: Int,
    val tracks: List<Track>
)

data class AlbumItem(
    val name: String,
    val artist: String,
    val year: Int,
    val artUri: String?,
    @DrawableRes val fallbackArtRes: Int,
    val tracks: List<Track>
)

data class ArtistItem(
    val name: String,
    val artUri: String?,
    @DrawableRes val fallbackArtRes: Int,
    val albumCount: Int,
    val tracks: List<Track>
)

data class GenreItem(
    val name: String,
    val artUri: String?,
    @DrawableRes val fallbackArtRes: Int,
    val tracks: List<Track>
)

data class PlaylistItem(
    val id: String,
    val name: String,
    val trackIds: MutableList<String>,
    val isAuto: Boolean = false,
    val autoKey: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class EqSettings(
    val enabled: Boolean = true,
    val preset: String = "Normal",
    val bandsDb: IntArray = intArrayOf(2, 0, 0, 1, 2),
    val bassBoost: Int = 25,
    val virtualizer: Int = 20
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EqSettings) return false
        return enabled == other.enabled && preset == other.preset &&
            bandsDb.contentEquals(other.bandsDb) &&
            bassBoost == other.bassBoost && virtualizer == other.virtualizer
    }
    override fun hashCode(): Int = bandsDb.contentHashCode() + preset.hashCode()
}

data class PaletteColors(
    val deckColor: Int,
    val topBarColor: Int,
    val accentColor: Int,
    val onAccentColor: Int
)

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
