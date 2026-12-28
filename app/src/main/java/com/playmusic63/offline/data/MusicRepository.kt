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

    init {
        val imported = db.getImportedTracks()
        allTracks = imported.toMutableList()
        scope.launch {
            reloadAll(includeMediaStore = false)
            isInitialized = true
            withContext(Dispatchers.Main) {
                readyListeners.toList().forEach { it() }
            }
        }
    }

    fun onReady(callback: () -> Unit) {
        if (isInitialized) callback()
        else readyListeners.add(callback)
    }

    fun reloadAll(includeMediaStore: Boolean = true) {
        val demos = DemoAudioGenerator.ensureDemoTracks(context)
        val imported = db.getImportedTracks()
        val mediaStore = if (includeMediaStore) {
            LocalMusicScanner.scanMediaStore(context, db.minDurationSec, db.hiddenFolders)
        } else emptyList()
        val stats = db.getPlayStats()

        val merged = LinkedHashMap<String, Track>()
        (demos + imported + mediaStore).forEach { t ->
            stats[t.id]?.let { (cnt, ts) -> t.playCount = cnt; t.lastPlayed = ts }
            merged[t.id] = t
        }
        allTracks = merged.values.toMutableList()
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
