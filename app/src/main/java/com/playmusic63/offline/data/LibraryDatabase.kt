package com.playmusic63.offline.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class LibraryDatabase(context: Context) :
    SQLiteOpenHelper(context, "playmusic63_offline.db", null, 1) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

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

    var eqSettings: EqSettings
        get() {
            val enabled = prefs.getBoolean("eq_enabled", true)
            val preset = prefs.getString("eq_preset", "Normal") ?: "Normal"
            val bands = prefs.getString("eq_bands", "2,0,0,1,2")!!
                .split(",").mapNotNull { it.trim().toIntOrNull() }.toIntArray()
                .let { if (it.size == 5) it else intArrayOf(2, 0, 0, 1, 2) }
            val bass = prefs.getInt("eq_bass", 25)
            val virt = prefs.getInt("eq_virt", 20)
            return EqSettings(enabled, preset, bands, bass, virt)
        }
        set(s) {
            prefs.edit()
                .putBoolean("eq_enabled", s.enabled)
                .putString("eq_preset", s.preset)
                .putString("eq_bands", s.bandsDb.joinToString(","))
                .putInt("eq_bass", s.bassBoost)
                .putInt("eq_virt", s.virtualizer)
                .apply()
        }
}
