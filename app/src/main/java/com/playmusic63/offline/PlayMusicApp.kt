package com.playmusic63.offline

import android.app.Application
import com.playmusic63.offline.data.LibraryDatabase
import com.playmusic63.offline.data.MusicRepository

class PlayMusicApp : Application() {
    lateinit var db: LibraryDatabase
        private set
    lateinit var repository: MusicRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = LibraryDatabase(this)
        repository = MusicRepository(this, db)
    }

    companion object {
        lateinit var instance: PlayMusicApp
            private set
    }
}
