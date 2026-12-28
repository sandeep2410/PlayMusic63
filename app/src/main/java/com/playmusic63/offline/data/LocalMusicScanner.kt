package com.playmusic63.offline.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import com.playmusic63.offline.R
import java.io.File
import java.io.FileOutputStream

object LocalMusicScanner {

    fun scanMediaStore(
        context: Context,
        minDurationSec: Int = 30,
        hiddenFolders: Set<String> = emptySet()
    ): List<Track> {
        val list = mutableListOf<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val hiddenLower = hiddenFolders.map { it.lowercase() }
        val minDurMs = (minDurationSec * 1000L).coerceAtLeast(3000L)
        val fallbackArt = listOf(
            R.drawable.cover_midnight, R.drawable.cover_rainy, R.drawable.cover_solar,
            R.drawable.cover_velvet, R.drawable.cover_indigo, R.drawable.cover_autumn
        )
        runCatching {
            context.contentResolver.query(
                collection, projection, selection, null, "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val trkCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val yrCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val dur = c.getLong(durCol)
                    if (dur < minDurMs) continue
                    val fullPath = if (dataCol >= 0) c.getString(dataCol).orEmpty() else ""
                    val folderName = fullPath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { "Music" }
                    val pathLower = fullPath.lowercase()
                    if (hiddenLower.any { h -> h.isNotBlank() && pathLower.contains(h) }) continue

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val albumId = c.getLong(albumIdCol)
                    val artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"), albumId
                    ).toString()
                    val disp = c.getString(nameCol) ?: ""
                    val ext = disp.substringAfterLast('.', "AUDIO").uppercase()
                    list.add(
                        Track(
                            id = "ms-$id",
                            title = c.getString(titleCol).orEmpty().ifBlank { disp.substringBeforeLast('.') },
                            artist = c.getString(artistCol).orEmpty().ifBlank { "Unknown Artist" },
                            album = c.getString(albumCol).orEmpty().ifBlank { "Local Library" },
                            genre = "Local",
                            mood = "Chill",
                            year = c.getInt(yrCol),
                            trackNo = (c.getInt(trkCol) % 1000).coerceAtLeast(1),
                            durationMs = dur,
                            uri = contentUri.toString(),
                            artUri = artUri,
                            fallbackArtRes = fallbackArt[(id % fallbackArt.size).toInt().coerceAtLeast(0)],
                            format = ext,
                            bitrate = "Local",
                            isDemo = false,
                            addedAt = c.getLong(addedCol) * 1000L,
                            folder = folderName
                        )
                    )
                }
            }
        }
        return list
    }

    fun importFromSafUri(context: Context, uri: Uri): Track? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val mmr = MediaMetadataRetriever()
        return runCatching {
            mmr.setDataSource(context, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported Track"
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown Artist"
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Offline Imports"
            val genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE) ?: "Local"
            val year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.toIntOrNull() ?: 2026
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bitrateKbps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                ?.let { "${it / 1000} kbps" } ?: "Local"
            val ext = (context.contentResolver.getType(uri)?.substringAfterLast('/') ?: "AUDIO").uppercase()

            var artUri: String? = null
            val embedded = mmr.embeddedPicture
            if (embedded != null && embedded.isNotEmpty()) {
                val artDir = File(context.filesDir, "imported_art").apply { mkdirs() }
                val artFile = File(artDir, "art_${uri.hashCode()}.jpg")
                FileOutputStream(artFile).use { it.write(embedded) }
                artUri = Uri.fromFile(artFile).toString()
            }

            Track(
                id = "saf-${uri.toString().hashCode()}",
                title = title,
                artist = artist,
                album = album,
                genre = genre,
                mood = "Focus",
                year = year,
                trackNo = 1,
                durationMs = dur,
                uri = uri.toString(),
                artUri = artUri,
                fallbackArtRes = R.drawable.cover_solar,
                format = ext,
                bitrate = bitrateKbps,
                isDemo = false,
                addedAt = System.currentTimeMillis()
            )
        }.also {
            runCatching { mmr.release() }
        }.getOrNull()
    }
}
