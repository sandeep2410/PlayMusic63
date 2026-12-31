package com.playmusic63.offline.ui.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.playmusic63.offline.R
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.data.formatDuration
import com.playmusic63.offline.ui.ArtworkLoader

data class CardModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val artUri: String? = null,
    val fallbackRes: Int = R.drawable.cover_midnight,
    val collageTracks: List<Track>? = null,
    val showMore: Boolean = false
)

class TrackAdapter(
    private var items: List<Track>,
    private var activeTrackId: String? = null,
    private val onClick: (Track, Int) -> Unit,
    private val onMore: (Track) -> Unit
) : RecyclerView.Adapter<TrackAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val art: ImageView = v.findViewById(R.id.ivTrackArt)
        val title: TextView = v.findViewById(R.id.tvTrackTitle)
        val sub: TextView = v.findViewById(R.id.tvTrackSub)
        val dur: TextView = v.findViewById(R.id.tvTrackDur)
        val more: ImageButton = v.findViewById(R.id.btnTrackMore)
    }

    fun update(newItems: List<Track>, currentId: String?) {
        items = newItems
        activeTrackId = currentId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = items[position]
        val isActive = t.id == activeTrackId
        val accent = com.playmusic63.offline.PlayMusicApp.instance.db.getAccentColorInt()
        val d = holder.itemView.resources.displayMetrics.density
        ArtworkLoader.loadInto(holder.art, t.artUri, t.fallbackArtRes)
        holder.title.text = t.title
        holder.title.setTextColor(if (isActive) accent else Color.WHITE)
        holder.sub.text = "${t.artist} · ${t.album}"
        holder.dur.text = if (t.isLiveStream) com.playmusic63.offline.ui.ResponsiveUi.liveDotText("LIVE") else formatDuration(t.durationMs)
        holder.itemView.background = if (isActive) {
            com.playmusic63.offline.ui.ResponsiveUi.roundedBg(
                com.playmusic63.offline.ui.ResponsiveUi.withAlpha(accent, 34),
                12f * d,
                com.playmusic63.offline.ui.ResponsiveUi.withAlpha(accent, 90),
                (1 * d).toInt().coerceAtLeast(1)
            )
        } else {
            val tv = android.util.TypedValue()
            holder.itemView.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            androidx.core.content.ContextCompat.getDrawable(holder.itemView.context, tv.resourceId)
        }
        holder.itemView.setOnClickListener { onClick(t, position) }
        holder.more.setOnClickListener { onMore(t) }
    }
}

class CardGridAdapter(
    private var items: List<CardModel>,
    private val onClick: (CardModel) -> Unit,
    private val onPlay: (CardModel) -> Unit,
    private val onMore: ((CardModel) -> Unit)? = null
) : RecyclerView.Adapter<CardGridAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val art: ImageView = v.findViewById(R.id.ivCardArt)
        val collage: LinearLayout = v.findViewById(R.id.collageWrap)
        val c1: ImageView = v.findViewById(R.id.col1)
        val c2: ImageView = v.findViewById(R.id.col2)
        val c3: ImageView = v.findViewById(R.id.col3)
        val c4: ImageView = v.findViewById(R.id.col4)
        val play: ImageButton = v.findViewById(R.id.btnCardPlay)
        val title: TextView = v.findViewById(R.id.tvCardTitle)
        val sub: TextView = v.findViewById(R.id.tvCardSub)
        val more: ImageButton = v.findViewById(R.id.btnCardMore)
    }

    fun update(newItems: List<CardModel>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_card_grid, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        if (!m.collageTracks.isNullOrEmpty() && m.collageTracks.size >= 4) {
            holder.art.visibility = View.GONE
            holder.collage.visibility = View.VISIBLE
            ArtworkLoader.loadInto(holder.c1, m.collageTracks[0].artUri, m.collageTracks[0].fallbackArtRes)
            ArtworkLoader.loadInto(holder.c2, m.collageTracks[1].artUri, m.collageTracks[1].fallbackArtRes)
            ArtworkLoader.loadInto(holder.c3, m.collageTracks[2].artUri, m.collageTracks[2].fallbackArtRes)
            ArtworkLoader.loadInto(holder.c4, m.collageTracks[3].artUri, m.collageTracks[3].fallbackArtRes)
        } else {
            holder.collage.visibility = View.GONE
            holder.art.visibility = View.VISIBLE
            val first = m.collageTracks?.firstOrNull()
            ArtworkLoader.loadInto(holder.art, first?.artUri ?: m.artUri, first?.fallbackArtRes ?: m.fallbackRes)
        }
        val accent = com.playmusic63.offline.PlayMusicApp.instance.db.getAccentColorInt()
        holder.play.backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        holder.play.imageTintList = android.content.res.ColorStateList.valueOf(
            com.playmusic63.offline.ui.ResponsiveUi.onAccentColor(accent)
        )
        holder.title.text = m.title
        holder.sub.text = m.subtitle
        holder.more.visibility = if (m.showMore && onMore != null) View.VISIBLE else View.GONE
        holder.itemView.setOnClickListener { onClick(m) }
        holder.play.setOnClickListener { onPlay(m) }
        holder.more.setOnClickListener { onMore?.invoke(m) }
    }
}

class QueueAdapter(
    items: List<Track>,
    private var currentIndex: Int,
    private val onClick: (Int) -> Unit,
    private val onRemove: (Int) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
) : RecyclerView.Adapter<QueueAdapter.VH>() {

    private val items: MutableList<Track> = items.toMutableList()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val drag: ImageView = v.findViewById(R.id.ivDragHandle)
        val art: ImageView = v.findViewById(R.id.ivQArt)
        val title: TextView = v.findViewById(R.id.tvQTitle)
        val artist: TextView = v.findViewById(R.id.tvQArtist)
        val rm: ImageButton = v.findViewById(R.id.btnQRemove)
    }

    fun update(newItems: List<Track>, curIdx: Int) {
        items.clear()
        items.addAll(newItems)
        currentIndex = curIdx
        notifyDataSetChanged()
    }

    fun moveItem(from: Int, to: Int, newCurIndex: Int) {
        if (from !in items.indices || to !in items.indices || from == to) return
        val moved = items.removeAt(from)
        items.add(to, moved)
        currentIndex = newCurIndex
        notifyItemMoved(from, to)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_queue_row, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = items[position]
        val cur = position == currentIndex
        val accent = com.playmusic63.offline.PlayMusicApp.instance.db.getAccentColorInt()
        ArtworkLoader.loadInto(holder.art, t.artUri, t.fallbackArtRes)
        holder.title.text = t.title
        holder.title.setTextColor(if (cur) accent else Color.WHITE)
        holder.artist.text = t.artist
        holder.itemView.setBackgroundColor(
            if (cur) com.playmusic63.offline.ui.ResponsiveUi.withAlpha(accent, 38) else Color.TRANSPARENT
        )
        holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
        holder.rm.setOnClickListener { onRemove(holder.bindingAdapterPosition) }
        holder.drag.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) onStartDrag(holder)
            false
        }
    }
}
