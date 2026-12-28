package com.playmusic63.offline.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.databinding.ActivityDetailBinding
import com.playmusic63.offline.ui.adapters.TrackAdapter

class DetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding
    private var service: PlaybackService? = null
    private var bound = false
    private var tracks: List<Track> = emptyList()
    private var titleText: String = ""
    private var kind: String = "album"
    private var itemId: String = ""

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as PlaybackService.LocalBinder).getService()
            bound = true
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; bound = false }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applySystemBarPadding(
            root = binding.root,
            topView = binding.detailToolbar,
            bottomView = binding.rvDetailTracks,
            applyHorizontalOnRoot = true
        )
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)

        kind = intent.getStringExtra(EXTRA_KIND) ?: "album"
        itemId = intent.getStringExtra(EXTRA_ID) ?: ""
        binding.detailToolbar.setNavigationOnClickListener { finish() }

        loadContent()
    }

    private fun loadContent() {
        val repo = PlayMusicApp.instance.repository
        var sub = ""
        var artUri: String? = null
        var fallbackRes = 0
        var playlistId: String? = null

        when (kind) {
            "album" -> {
                val alb = repo.getAlbums().find { it.name == itemId } ?: return finish()
                titleText = alb.name; sub = "${alb.artist} · ${alb.year} · ${alb.tracks.size} songs"
                artUri = alb.artUri; fallbackRes = alb.fallbackArtRes; tracks = alb.tracks
            }
            "artist" -> {
                val art = repo.getArtists().find { it.name == itemId } ?: return finish()
                titleText = art.name; sub = "${art.albumCount} albums · ${art.tracks.size} songs"
                artUri = art.artUri; fallbackRes = art.fallbackArtRes; tracks = art.tracks
            }
            "genre" -> {
                val g = repo.getGenres().find { it.name == itemId } ?: return finish()
                titleText = g.name; sub = "Genre · ${g.tracks.size} songs"
                artUri = g.artUri; fallbackRes = g.fallbackArtRes; tracks = g.tracks
            }
            "folder" -> {
                val f = repo.getFolders().find { it.name == itemId } ?: return finish()
                titleText = f.name; sub = "Folder · ${f.tracks.size} songs"
                artUri = f.artUri; fallbackRes = f.fallbackArtRes; tracks = f.tracks
            }
            "auto" -> {
                val ap = repo.getAutoPlaylists().find { it.id == itemId } ?: return finish()
                titleText = ap.name; sub = "Auto-playlist · ${ap.trackIds.size} songs"
                tracks = ap.trackIds.mapNotNull { repo.trackById(it) }
                artUri = tracks.firstOrNull()?.artUri; fallbackRes = tracks.firstOrNull()?.fallbackArtRes ?: 0
            }
            "playlist" -> {
                val pl = repo.getUserPlaylists().find { it.id == itemId } ?: return finish()
                titleText = pl.name; sub = "Playlist · ${pl.trackIds.size} songs"
                tracks = pl.trackIds.mapNotNull { repo.trackById(it) }
                artUri = tracks.firstOrNull()?.artUri; fallbackRes = tracks.firstOrNull()?.fallbackArtRes ?: 0
                playlistId = pl.id
            }
        }

        binding.detailToolbar.title = kind.replaceFirstChar { it.uppercase() }
        binding.tvDetailTitle.text = titleText
        binding.tvDetailSub.text = sub
        ArtworkLoader.loadInto(binding.ivDetailCover, artUri, fallbackRes)
        if (PlayMusicApp.instance.db.dynamicTintEnabled) {
            ArtworkLoader.extractPalette(this, artUri, fallbackRes) { pal ->
                binding.detailBand.setBackgroundColor(pal.deckColor)
            }
        }

        val adapter = TrackAdapter(
            tracks,
            activeTrackId = service?.currentTrack()?.id,
            onClick = { _, pos ->
                service?.playQueue(tracks, pos, titleText)
                startActivity(Intent(this, NowPlayingActivity::class.java))
            },
            onMore = { t -> Dialogs.showTrackMenu(this, t, service, playlistId) { loadContent() } }
        )
        binding.rvDetailTracks.layoutManager = LinearLayoutManager(this)
        binding.rvDetailTracks.adapter = adapter

        binding.fabDetailPlay.setOnClickListener {
            service?.playQueue(tracks, 0, titleText)
            startActivity(Intent(this, NowPlayingActivity::class.java))
        }
        binding.btnDetailShuffle.setOnClickListener {
            service?.playQueue(tracks.shuffled(), 0, "$titleText (Shuffled)")
            startActivity(Intent(this, NowPlayingActivity::class.java))
        }
        binding.btnDetailQueue.setOnClickListener {
            tracks.forEach { service?.addToQueue(it) }
            Toast.makeText(this, "Added ${tracks.size} tracks to queue", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, PlaybackService::class.java).apply { action = PlaybackService.ACTION_LOCAL_BIND }, conn, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        super.onStop()
        if (bound) { unbindService(conn); bound = false }
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_ID = "id"
        fun open(ctx: Context, kind: String, id: String) {
            ctx.startActivity(Intent(ctx, DetailActivity::class.java).apply {
                putExtra(EXTRA_KIND, kind)
                putExtra(EXTRA_ID, id)
            })
        }
    }
}
