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

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "wma", "amr", "3gp", "m4b", "m4p", "mp4a", "aiff", "mid", "midi"
    )

    fun scanMediaStore(
        context: Context,
        minDurationSec: Int = 0,
        hiddenFolders: Set<String> = emptySet(),
        includeAllAudio: Boolean = true
    ): List<Track> {
        val list = mutableListOf<Track>()
        val seenPaths = HashSet<String>()
        val seenIds = HashSet<String>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.DATA)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val selection = if (includeAllAudio) null else "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val hiddenLower = hiddenFolders.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val minDurMs = (minDurationSec * 1000L).coerceAtLeast(0L)
        val fallbackArt = listOf(
            R.drawable.cover_midnight, R.drawable.cover_rainy, R.drawable.cover_solar,
            R.drawable.cover_velvet, R.drawable.cover_indigo, R.drawable.cover_autumn
        )

        runCatching {
            context.contentResolver.query(
                collection, projection, selection, null, "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val trkCol = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val yrCol = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
                val addedCol = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val nameCol = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1

                while (c.moveToNext()) {
                    if (idCol < 0) continue
                    val id = c.getLong(idCol)
                    val dur = if (durCol >= 0) c.getLong(durCol) else 0L
                    if (minDurMs > 0L && dur in 1 until minDurMs) continue

                    val fullPath = if (dataCol >= 0) c.getString(dataCol).orEmpty() else ""
                    val relPath = if (relCol >= 0) c.getString(relCol).orEmpty() else ""
                    val folderSource = relPath.trimEnd('/').ifBlank { fullPath.substringBeforeLast('/', "") }
                    val folderName = folderSource.substringAfterLast('/').ifBlank { "Device Audio" }
                    val pathLower = "$fullPath $relPath".lowercase()
                    if (hiddenLower.any { h -> pathLower.contains(h) }) continue

                    val disp = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                    val trackId = "ms-$id"
                    val normPath = fullPath.lowercase().ifBlank { trackId }
                    if (!seenIds.add(trackId) || !seenPaths.add(normPath)) continue

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val albumId = if (albumIdCol >= 0) c.getLong(albumIdCol) else 0L
                    val artUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"), albumId
                        ).toString()
                    } else null
                    val ext = disp.substringAfterLast('.', fullPath.substringAfterLast('.', "AUDIO")).uppercase()
                    val cleanTitle = (if (titleCol >= 0) c.getString(titleCol).orEmpty() else "")
                        .ifBlank { disp.substringBeforeLast('.').ifBlank { "Audio $id" } }
                    val cleanArtist = (if (artistCol >= 0) c.getString(artistCol).orEmpty() else "")
                        .let { if (it.isBlank() || it == "<unknown>") "Unknown Artist" else it }
                    val cleanAlbum = (if (albumCol >= 0) c.getString(albumCol).orEmpty() else "")
                        .let { if (it.isBlank() || it == "<unknown>") folderName else it }

                    list.add(
                        Track(
                            id = trackId,
                            title = cleanTitle,
                            artist = cleanArtist,
                            album = cleanAlbum,
                            genre = "Local",
                            mood = "Local",
                            year = if (yrCol >= 0) c.getInt(yrCol) else 0,
                            trackNo = if (trkCol >= 0) (c.getInt(trkCol) % 1000).coerceAtLeast(1) else 1,
                            durationMs = dur,
                            uri = contentUri.toString(),
                            artUri = artUri,
                            fallbackArtRes = fallbackArt[(id % fallbackArt.size).toInt().coerceAtLeast(0)],
                            format = ext,
                            bitrate = "Local",
                            isDemo = false,
                            addedAt = (if (addedCol >= 0) c.getLong(addedCol) else 0L) * 1000L,
                            folder = folderName
                        )
                    )
                }
            }
        }

        // Secondary sweep: catch audio files indexed under MediaStore.Files (e.g., WhatsApp/Telegram/opus/amr/downloads)
        if (includeAllAudio) {
            val filesUri = MediaStore.Files.getContentUri("external")
            val filesProj = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.TITLE,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DATE_ADDED,
                MediaStore.Files.FileColumns.SIZE
            )
            val filesSel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'audio/%'"
            val filesArgs = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString())
            runCatching {
                context.contentResolver.query(
                    filesUri, filesProj, filesSel, filesArgs, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
                )?.use { c ->
                    val idCol = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
                    val nameCol = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val titleCol = c.getColumnIndex(MediaStore.Files.FileColumns.TITLE)
                    val dataCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    val addedCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
                    val sizeCol = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)

                    while (c.moveToNext()) {
                        if (idCol < 0) continue
                        val id = c.getLong(idCol)
                        val size = if (sizeCol >= 0) c.getLong(sizeCol) else -1L
                        if (size == 0L) continue
                        val fullPath = if (dataCol >= 0) c.getString(dataCol).orEmpty() else ""
                        val disp = if (nameCol >= 0) c.getString(nameCol).orEmpty() else fullPath.substringAfterLast('/')
                        val extLower = disp.substringAfterLast('.', fullPath.substringAfterLast('.', "")).lowercase()
                        if (extLower.isNotEmpty() && extLower !in AUDIO_EXTENSIONS) continue

                        val pathLower = fullPath.lowercase()
                        if (hiddenLower.any { h -> pathLower.contains(h) }) continue

                        val msId = "ms-$id"
                        val fileTrackId = "mf-$id"
                        val normPath = pathLower.ifBlank { fileTrackId }
                        if (msId in seenIds || !seenIds.add(fileTrackId) || !seenPaths.add(normPath)) continue

                        val folderName = fullPath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { "Device Audio" }
                        val itemUri = ContentUris.withAppendedId(filesUri, id)
                        val cleanTitle = (if (titleCol >= 0) c.getString(titleCol).orEmpty() else "")
                            .ifBlank { disp.substringBeforeLast('.').ifBlank { "Audio $id" } }

                        list.add(
                            Track(
                                id = fileTrackId,
                                title = cleanTitle,
                                artist = "Unknown Artist",
                                album = folderName,
                                genre = "Local",
                                mood = "Local",
                                year = 0,
                                trackNo = 1,
                                durationMs = 0L,
                                uri = itemUri.toString(),
                                artUri = null,
                                fallbackArtRes = fallbackArt[(id % fallbackArt.size).toInt().coerceAtLeast(0)],
                                format = extLower.uppercase().ifBlank { "AUDIO" },
                                bitrate = "Local",
                                isDemo = false,
                                addedAt = (if (addedCol >= 0) c.getLong(addedCol) else 0L) * 1000L,
                                folder = folderName
                            )
                        )
                    }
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
