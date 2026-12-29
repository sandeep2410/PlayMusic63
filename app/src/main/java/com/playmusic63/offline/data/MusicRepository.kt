package com.playmusic63.offline.data

import android.content.Context
import android.net.Uri
import com.playmusic63.offline.R

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MusicRepository(private val context: Context, val db: LibraryDatabase) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val readyListeners = mutableListOf<() -> Unit>()

    var allTracks: MutableList<Track> = mutableListOf()
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set

    @Volatile
    var lastScannedLocalCount: Int = 0
        private set

    init {
        val imported = db.getImportedTracks()
        allTracks = imported.toMutableList()
        scope.launch {
            reloadAll(includeMediaStore = hasAudioPermission(context))
            isInitialized = true
            withContext(Dispatchers.Main) {
                readyListeners.toList().forEach { it() }
            }
        }
    }

    fun hasAudioPermission(ctx: Context = context): Boolean {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return androidx.core.content.ContextCompat.checkSelfPermission(
            ctx, perm
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun onReady(callback: () -> Unit) {
        if (isInitialized) callback()
        else readyListeners.add(callback)
    }

    fun scanDeviceAsync(onComplete: (scannedLocal: Int, totalShown: Int) -> Unit) {
        scope.launch {
            reloadAll(includeMediaStore = hasAudioPermission(context))
            val scanned = lastScannedLocalCount
            val total = allTracks.size
            withContext(Dispatchers.Main) {
                onComplete(scanned, total)
            }
        }
    }

    fun reloadAll(includeMediaStore: Boolean = true) {
        val imported = db.getImportedTracks()
        val mediaStore = if (includeMediaStore && hasAudioPermission(context)) {
            LocalMusicScanner.scanMediaStore(
                context = context,
                minDurationSec = db.minDurationSec,
                hiddenFolders = db.hiddenFolders,
                includeAllAudio = db.includeAllAudioFiles
            )
        } else emptyList()
        val stats = db.getPlayStats()

        val realTracks = LinkedHashMap<String, Track>()
        (mediaStore + imported).forEach { t ->
            stats[t.id]?.let { (cnt, ts) -> t.playCount = cnt; t.lastPlayed = ts }
            realTracks[t.id] = t
        }
        lastScannedLocalCount = realTracks.size

        if (realTracks.isNotEmpty()) {
            allTracks = realTracks.values.toMutableList()
        } else {
            val demos = DemoAudioGenerator.ensureDemoTracks(context)
            demos.forEach { t ->
                stats[t.id]?.let { (cnt, ts) -> t.playCount = cnt; t.lastPlayed = ts }
            }
            allTracks = demos.toMutableList()
        }
    }

    fun getFolders(): List<FolderItem> = allTracks
        .groupBy { it.folder.ifBlank { if (it.isDemo) "Demo Tracks" else "Offline Imports" } }
        .map { (name, tracks) ->
            val first = tracks.first()
            FolderItem(name, first.artUri, first.fallbackArtRes, tracks)
        }
        .sortedBy { it.name.lowercase() }

    fun importSafUri(uri: Uri): Track? {
        val track = LocalMusicScanner.importFromSafUri(context, uri) ?: return null
        db.saveImportedTrack(track)
        allTracks.removeAll { it.id == track.id }
        allTracks.add(0, track)
        return track
    }

    fun trackById(id: String): Track? = allTracks.find { it.id == id }

    fun getAlbums(): List<AlbumItem> = allTracks.groupBy { it.album }.map { (name, tracks) ->
        val first = tracks.first()
        AlbumItem(name, first.artist, first.year, first.artUri, first.fallbackArtRes, tracks.sortedBy { it.trackNo })
    }

    fun getArtists(): List<ArtistItem> = allTracks.groupBy { it.artist }.map { (name, tracks) ->
        val first = tracks.first()
        ArtistItem(name, first.artUri, first.fallbackArtRes, tracks.map { it.album }.distinct().size, tracks)
    }

    fun getGenres(): List<GenreItem> = allTracks.groupBy { it.genre.ifBlank { "Local" } }.map { (name, tracks) ->
        val first = tracks.first()
        GenreItem(name, first.artUri, first.fallbackArtRes, tracks)
    }

    fun getAutoPlaylists(): List<PlaylistItem> {
        val ratings = db.getRatings()
        val thumbsUp = allTracks.filter { ratings[it.id] == 1 }.map { it.id }.toMutableList()
        val lastAdded = allTracks.sortedByDescending { it.addedAt }.map { it.id }.toMutableList()
        val imports = allTracks.filter { !it.isDemo }.map { it.id }.toMutableList()
        val mostPlayed = allTracks.sortedByDescending { it.playCount }.map { it.id }.toMutableList()
        return listOf(
            PlaylistItem("auto-thumbs", "Thumbs up", thumbsUp, isAuto = true, autoKey = "thumbs"),
            PlaylistItem("auto-added", "Last added", lastAdded, isAuto = true, autoKey = "added"),
            PlaylistItem("auto-imports", "Offline imports", imports, isAuto = true, autoKey = "imports"),
            PlaylistItem("auto-top", "Most played", mostPlayed, isAuto = true, autoKey = "top")
        )
    }

    fun getUserPlaylists(): List<PlaylistItem> = db.getPlaylists()

    fun getRating(trackId: String): Int = db.getRatings()[trackId] ?: 0

    fun toggleRating(trackId: String, value: Int): Int {
        val cur = getRating(trackId)
        val next = if (cur == value) 0 else value
        db.setRating(trackId, next)
        return next
    }

    fun recordPlay(track: Track) {
        track.playCount++
        track.lastPlayed = System.currentTimeMillis()
        db.recordPlay(track.id)
        db.recordRecent("album", track.album)
    }

    fun buildOfflineMix(seed: Track): List<Track> {
        val sameGenre = allTracks.filter { it.id != seed.id && it.genre.equals(seed.genre, true) }.shuffled()
        val others = allTracks.filter { it.id != seed.id && !it.genre.equals(seed.genre, true) }.shuffled()
        return listOf(seed) + sameGenre + others
    }

    fun buildLuckyMix(): List<Track> = allTracks.shuffled()

    fun fallbackArt(index: Int): Int {
        val list = listOf(
            R.drawable.cover_midnight, R.drawable.cover_rainy, R.drawable.cover_solar,
            R.drawable.cover_velvet, R.drawable.cover_indigo, R.drawable.cover_autumn
        )
        return list[index.coerceAtLeast(0) % list.size]
    }
}
