package com.playmusic63.offline.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class LibraryDatabase(context: Context) :
    SQLiteOpenHelper(context, "playmusic63_offline.db", null, 2) {

    private val prefs = context.getSharedPreferences("gpm63_prefs", Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE playlists (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE playlist_tracks (
                playlist_id TEXT NOT NULL,
                track_id TEXT NOT NULL,
                position INTEGER NOT NULL,
                PRIMARY KEY (playlist_id, track_id)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE ratings (
                track_id TEXT PRIMARY KEY,
                rating INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE play_stats (
                track_id TEXT PRIMARY KEY,
                play_count INTEGER NOT NULL DEFAULT 0,
                last_played INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE imported_tracks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                genre TEXT NOT NULL,
                year INTEGER NOT NULL,
                track_no INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                uri TEXT NOT NULL,
                art_uri TEXT,
                format TEXT NOT NULL,
                bitrate TEXT NOT NULL,
                added_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE recents (
                kind TEXT NOT NULL,
                item_id TEXT NOT NULL,
                ts INTEGER NOT NULL,
                PRIMARY KEY (kind, item_id)
            )
        """.trimIndent())

        // Seed two default playlists
        val now = System.currentTimeMillis()
        db.insert("playlists", null, ContentValues().apply {
            put("id", "pl-late-night"); put("name", "Late Night Drive"); put("created_at", now - 2000)
        })
        listOf("demo-1", "demo-4", "demo-3", "demo-2").forEachIndexed { idx, tid ->
            db.insert("playlist_tracks", null, ContentValues().apply {
                put("playlist_id", "pl-late-night"); put("track_id", tid); put("position", idx)
            })
        }
        db.insert("playlists", null, ContentValues().apply {
            put("id", "pl-focus"); put("name", "Deep Focus Offline"); put("created_at", now - 1000)
        })
        listOf("demo-2", "demo-3", "demo-5", "demo-6").forEachIndexed { idx, tid ->
            db.insert("playlist_tracks", null, ContentValues().apply {
                put("playlist_id", "pl-focus"); put("track_id", tid); put("position", idx)
            })
        }
        // Seed initial thumbs up
        listOf("demo-1", "demo-2", "demo-4").forEach { tid ->
            db.insert("ratings", null, ContentValues().apply {
                put("track_id", tid); put("rating", 1)
            })
        }
        createFavoriteStationsTable(db)
    }

    private fun createFavoriteStationsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS favorite_stations (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                genre TEXT NOT NULL,
                uri TEXT NOT NULL,
                art_uri TEXT,
                fallback_res INTEGER NOT NULL,
                format TEXT NOT NULL,
                bitrate TEXT NOT NULL,
                country TEXT NOT NULL,
                uuid TEXT NOT NULL,
                added_at INTEGER NOT NULL
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createFavoriteStationsTable(db)
        }
    }

    fun isFavoriteStation(id: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM favorite_stations WHERE id=?", arrayOf(id))
            .use { it.moveToFirst() }

    fun toggleFavoriteStation(t: Track): Boolean {
        val db = writableDatabase
        return if (isFavoriteStation(t.id)) {
            db.delete("favorite_stations", "id=?", arrayOf(t.id))
            false
        } else {
            db.insertWithOnConflict("favorite_stations", null, ContentValues().apply {
                put("id", t.id); put("title", t.title); put("artist", t.artist)
                put("album", t.album); put("genre", t.genre); put("uri", t.uri)
                put("art_uri", t.artUri); put("fallback_res", t.fallbackArtRes)
                put("format", t.format); put("bitrate", t.bitrate)
                put("country", t.streamCountry); put("uuid", t.stationUuid)
                put("added_at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    fun getFavoriteStations(): List<Track> {
        val list = mutableListOf<Track>()
        readableDatabase.rawQuery("SELECT * FROM favorite_stations ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    Track(
                        id = c.getString(0),
                        title = c.getString(1),
                        artist = c.getString(2),
                        album = c.getString(3),
                        genre = c.getString(4),
                        mood = c.getString(4),
                        year = 2026,
                        trackNo = list.size + 1,
                        durationMs = 0L,
                        uri = c.getString(5),
                        artUri = c.getString(6),
                        fallbackArtRes = c.getInt(7),
                        format = c.getString(8),
                        bitrate = c.getString(9),
                        isDemo = false,
                        addedAt = c.getLong(12),
                        isLiveStream = true,
                        streamCountry = c.getString(10),
                        stationUuid = c.getString(11)
                    )
                )
            }
        }
        return list
    }

    fun getPlaylists(): List<PlaylistItem> {
        val list = mutableListOf<PlaylistItem>()
        val db = readableDatabase
        db.rawQuery("SELECT id, name, created_at FROM playlists ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1)
                val created = c.getLong(2)
                val trackIds = mutableListOf<String>()
                db.rawQuery(
                    "SELECT track_id FROM playlist_tracks WHERE playlist_id=? ORDER BY position ASC",
                    arrayOf(id)
                ).use { tc ->
                    while (tc.moveToNext()) trackIds.add(tc.getString(0))
                }
                list.add(PlaylistItem(id, name, trackIds, isAuto = false, createdAt = created))
            }
        }
        return list
    }

    fun createPlaylist(name: String, initialTrackIds: List<String> = emptyList()): PlaylistItem {
        val id = "pl-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.insert("playlists", null, ContentValues().apply {
            put("id", id); put("name", name); put("created_at", now)
        })
        initialTrackIds.distinct().forEachIndexed { idx, tid ->
            db.insertWithOnConflict("playlist_tracks", null, ContentValues().apply {
                put("playlist_id", id); put("track_id", tid); put("position", idx)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        return PlaylistItem(id, name, initialTrackIds.distinct().toMutableList(), createdAt = now)
    }

    fun renamePlaylist(id: String, newName: String) {
        writableDatabase.update("playlists", ContentValues().apply { put("name", newName) }, "id=?", arrayOf(id))
    }

    fun deletePlaylist(id: String) {
        writableDatabase.delete("playlist_tracks", "playlist_id=?", arrayOf(id))
        writableDatabase.delete("playlists", "id=?", arrayOf(id))
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        val db = writableDatabase
        val pos = db.rawQuery("SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id=?", arrayOf(playlistId))
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        db.insertWithOnConflict("playlist_tracks", null, ContentValues().apply {
            put("playlist_id", playlistId); put("track_id", trackId); put("position", pos)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        writableDatabase.delete("playlist_tracks", "playlist_id=? AND track_id=?", arrayOf(playlistId, trackId))
    }

    fun getRatings(): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        readableDatabase.rawQuery("SELECT track_id, rating FROM ratings", null).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1)
        }
        return map
    }

    fun setRating(trackId: String, rating: Int) {
        if (rating == 0) writableDatabase.delete("ratings", "track_id=?", arrayOf(trackId))
        else writableDatabase.insertWithOnConflict("ratings", null, ContentValues().apply {
            put("track_id", trackId); put("rating", rating)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recordPlay(trackId: String) {
        val db = writableDatabase
        val existing = db.rawQuery("SELECT play_count FROM play_stats WHERE track_id=?", arrayOf(trackId))
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        db.insertWithOnConflict("play_stats", null, ContentValues().apply {
            put("track_id", trackId)
            put("play_count", existing + 1)
            put("last_played", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getPlayStats(): Map<String, Pair<Int, Long>> {
        val map = mutableMapOf<String, Pair<Int, Long>>()
        readableDatabase.rawQuery("SELECT track_id, play_count, last_played FROM play_stats", null).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1) to c.getLong(2)
        }
        return map
    }

    fun recordRecent(kind: String, itemId: String) {
        writableDatabase.insertWithOnConflict("recents", null, ContentValues().apply {
            put("kind", kind); put("item_id", itemId); put("ts", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getRecents(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery("SELECT kind, item_id FROM recents ORDER BY ts DESC LIMIT 24", null).use { c ->
            while (c.moveToNext()) list.add(c.getString(0) to c.getString(1))
        }
        return list
    }

    fun saveImportedTrack(t: Track) {
        writableDatabase.insertWithOnConflict("imported_tracks", null, ContentValues().apply {
            put("id", t.id); put("title", t.title); put("artist", t.artist); put("album", t.album)
            put("genre", t.genre); put("year", t.year); put("track_no", t.trackNo)
            put("duration_ms", t.durationMs); put("uri", t.uri); put("art_uri", t.artUri)
            put("format", t.format); put("bitrate", t.bitrate); put("added_at", t.addedAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getImportedTracks(): List<Track> {
        val list = mutableListOf<Track>()
        readableDatabase.rawQuery("SELECT * FROM imported_tracks ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    Track(
                        id = c.getString(0),
                        title = c.getString(1),
                        artist = c.getString(2),
                        album = c.getString(3),
                        genre = c.getString(4),
                        mood = "Local",
                        year = c.getInt(5),
                        trackNo = c.getInt(6),
                        durationMs = c.getLong(7),
                        uri = c.getString(8),
                        artUri = c.getString(9),
                        format = c.getString(10),
                        bitrate = c.getString(11),
                        isDemo = false,
                        addedAt = c.getLong(12)
                    )
                )
            }
        }
        return list
    }

    var dynamicTintEnabled: Boolean
        get() = prefs.getBoolean("dynamic_tint", true)
        set(value) = prefs.edit().putBoolean("dynamic_tint", value).apply()

    var gaplessEnabled: Boolean
        get() = prefs.getBoolean("gapless", true)
        set(value) = prefs.edit().putBoolean("gapless", value).apply()

    var crossfadeSec: Int
        get() = prefs.getInt("crossfade_sec", 0)
        set(value) = prefs.edit().putInt("crossfade_sec", value).apply()

    var playbackSpeed: Float
        get() = prefs.getFloat("playback_speed", 1.0f).coerceIn(0.5f, 2.0f)
        set(value) = prefs.edit().putFloat("playback_speed", value.coerceIn(0.5f, 2.0f)).apply()

    var minDurationSec: Int
        get() = prefs.getInt("min_duration_sec", 0)
        set(value) = prefs.edit().putInt("min_duration_sec", value).apply()

    var hiddenFolders: Set<String>
        get() = prefs.getStringSet("hidden_folders", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("hidden_folders", value).apply()

    var includeAllAudioFiles: Boolean
        get() = prefs.getBoolean("include_all_audio_files", true)
        set(value) = prefs.edit().putBoolean("include_all_audio_files", value).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean("auto_check_updates", true)
        set(value) = prefs.edit().putBoolean("auto_check_updates", value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(value) = prefs.edit().putLong("last_update_check_ms", value).apply()

    /** "orange" | "play" | "emerald" | "sapphire" | "gold" */
    var themeAccent: String
        get() = prefs.getString("theme_accent", "orange") ?: "orange"
        set(value) = prefs.edit().putString("theme_accent", value).apply()

    var amoledBlack: Boolean
        get() = prefs.getBoolean("amoled_black", false)
        set(value) = prefs.edit().putBoolean("amoled_black", value).apply()

    fun getAccentColorInt(): Int = when (themeAccent) {
        "play" -> android.graphics.Color.parseColor("#E53935")
        "emerald" -> android.graphics.Color.parseColor("#1DB954")
        "sapphire" -> android.graphics.Color.parseColor("#3B82F6")
        "gold" -> android.graphics.Color.parseColor("#F59E0B")
        else -> android.graphics.Color.parseColor("#FF5722")
    }

    fun getWindowBgColorInt(): Int =
        android.graphics.Color.parseColor(if (amoledBlack) "#000000" else "#0D0D10")

    fun getCardBgColorInt(): Int =
        android.graphics.Color.parseColor(if (amoledBlack) "#0B0B0D" else "#1A1A21")

    var eqSettings: EqSettings
        get() = getEqForOutput("default")
        set(s) = setEqForOutput("default", s)

    fun getEqForOutput(outputKey: String): EqSettings {
        val p = if (outputKey == "default") "eq_" else "eq_${outputKey}_"
        val enabled = prefs.getBoolean("${p}enabled", prefs.getBoolean("eq_enabled", true))
        val preset = prefs.getString("${p}preset", prefs.getString("eq_preset", "Normal")) ?: "Normal"
        val bands = (prefs.getString("${p}bands", prefs.getString("eq_bands", "2,0,0,1,2")) ?: "2,0,0,1,2")
            .split(",").mapNotNull { it.trim().toIntOrNull() }.toIntArray()
            .let { if (it.size == 5) it else intArrayOf(2, 0, 0, 1, 2) }
        val bass = prefs.getInt("${p}bass", prefs.getInt("eq_bass", 25))
        val virt = prefs.getInt("${p}virt", prefs.getInt("eq_virt", 20))
        return EqSettings(enabled, preset, bands, bass, virt)
    }

    fun setEqForOutput(outputKey: String, s: EqSettings) {
        val p = if (outputKey == "default") "eq_" else "eq_${outputKey}_"
        prefs.edit()
            .putBoolean("${p}enabled", s.enabled)
            .putString("${p}preset", s.preset)
            .putString("${p}bands", s.bandsDb.joinToString(","))
            .putInt("${p}bass", s.bassBoost)
            .putInt("${p}virt", s.virtualizer)
            .apply()
    }

    fun exportBackupJson(): String {
        val root = org.json.JSONObject()
        root.put("app", "PLAY")
        root.put("version", "6.4.0")
        root.put("exportedAt", System.currentTimeMillis())

        val plsArr = org.json.JSONArray()
        getPlaylists().forEach { pl ->
            val o = org.json.JSONObject()
            o.put("name", pl.name)
            val tids = org.json.JSONArray()
            pl.trackIds.forEach { tids.put(it) }
            o.put("trackIds", tids)
            plsArr.put(o)
        }
        root.put("playlists", plsArr)

        val ratObj = org.json.JSONObject()
        getRatings().forEach { (k, v) -> ratObj.put(k, v) }
        root.put("ratings", ratObj)

        val favArr = org.json.JSONArray()
        getFavoriteStations().forEach { t ->
            favArr.put(org.json.JSONObject().apply {
                put("id", t.id); put("title", t.title); put("artist", t.artist)
                put("album", t.album); put("genre", t.genre); put("uri", t.uri)
                put("artUri", t.artUri ?: ""); put("fallbackRes", t.fallbackArtRes)
                put("format", t.format); put("bitrate", t.bitrate)
                put("country", t.streamCountry); put("uuid", t.stationUuid)
            })
        }
        root.put("favoriteStations", favArr)

        root.put("themeAccent", themeAccent)
        root.put("amoledBlack", amoledBlack)
        root.put("crossfadeSec", crossfadeSec)
        root.put("minDurationSec", minDurationSec)
        return root.toString(2)
    }

    fun clearAllUserData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("playlists", null, null)
            db.delete("playlist_tracks", null, null)
            db.delete("ratings", null, null)
            db.delete("play_stats", null, null)
            db.delete("imported_tracks", null, null)
            db.delete("recents", null, null)
            db.delete("favorite_stations", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        prefs.edit().clear().apply()
    }

    fun importBackupJson(jsonText: String): String {
        if (jsonText.length > 5 * 1024 * 1024) {
            throw IllegalArgumentException("Backup file exceeds 5 MB limit")
        }
        val root = org.json.JSONObject(jsonText)
        var restored = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            root.optJSONArray("playlists")?.let { arr ->
                val count = arr.length().coerceAtMost(500)
                for (i in 0 until count) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim().take(120)
                    if (name.isBlank()) continue
                    val tids = mutableListOf<String>()
                    o.optJSONArray("trackIds")?.let { ta ->
                        val tCount = ta.length().coerceAtMost(2000)
                        for (j in 0 until tCount) {
                            val tid = ta.optString(j).trim()
                            if (tid.isNotEmpty()) tids.add(tid)
                        }
                    }
                    createPlaylist(name, tids)
                    restored++
                }
            }
            root.optJSONObject("ratings")?.let { rat ->
                val keys = rat.keys()
                var rCount = 0
                while (keys.hasNext() && rCount < 5000) {
                    val k = keys.next()
                    setRating(k, rat.optInt(k, 0).coerceIn(-1, 1))
                    rCount++
                }
            }
            root.optJSONArray("favoriteStations")?.let { arr ->
                val count = arr.length().coerceAtMost(500)
                for (i in 0 until count) {
                    val o = arr.optJSONObject(i) ?: continue
                    val uri = o.optString("uri").trim()
                    // Reject non-HTTPS / unsafe schemes (file://, content://, javascript:)
                    if (!uri.startsWith("https://", ignoreCase = true)) continue
                    val art = o.optString("artUri").trim().takeIf { it.startsWith("https://", ignoreCase = true) }
                    val t = Track(
                        id = o.optString("id").take(120),
                        title = o.optString("title").take(160),
                        artist = o.optString("artist").take(160),
                        album = o.optString("album").take(160),
                        genre = o.optString("genre").take(80),
                        mood = o.optString("genre").take(80),
                        year = 2026, trackNo = i + 1, durationMs = 0L,
                        uri = uri, artUri = art,
                        fallbackArtRes = o.optInt("fallbackRes", 0),
                        format = o.optString("format", "STREAM").take(16),
                        bitrate = o.optString("bitrate", "Live").take(24),
                        isLiveStream = true,
                        streamCountry = o.optString("country").take(64),
                        stationUuid = o.optString("uuid").take(120)
                    )
                    if (t.id.isNotBlank() && !isFavoriteStation(t.id)) {
                        toggleFavoriteStation(t)
                        restored++
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val allowedThemes = setOf("orange", "play", "emerald", "sapphire", "gold")
        if (root.has("themeAccent")) {
            val th = root.optString("themeAccent", "orange")
            if (th in allowedThemes) themeAccent = th
        }
        if (root.has("amoledBlack")) amoledBlack = root.optBoolean("amoledBlack", false)
        if (root.has("crossfadeSec")) crossfadeSec = root.optInt("crossfadeSec", 0).coerceIn(0, 12)
        if (root.has("minDurationSec")) minDurationSec = root.optInt("minDurationSec", 0).coerceIn(0, 300)
        return "Restored $restored items"
    }
}
