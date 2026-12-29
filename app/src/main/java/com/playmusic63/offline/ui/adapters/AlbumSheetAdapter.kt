package com.playmusic63.offline.ui.adapters

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.card.MaterialCardView
import com.playmusic63.offline.data.Track
import com.playmusic63.offline.ui.ArtworkLoader
import kotlin.math.abs

/**
 * Displays the active queue as Spotify-proportioned rounded album artwork sheets
 * with elevation shadows so each transition feels like physical sleeves gliding off a stack.
 */
class AlbumSheetAdapter(
    private var items: List<Track> = emptyList(),
    private val onTap: () -> Unit = {}
) : RecyclerView.Adapter<AlbumSheetAdapter.VH>() {

    class VH(val root: FrameLayout, val card: MaterialCardView, val imageView: ImageView) :
        RecyclerView.ViewHolder(root)

    fun update(newItems: List<Track>) {
        if (items.size == newItems.size && items.indices.all { items[it].id == newItems[it].id }) {
            return
        }
        items = newItems.toList()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val d = ctx.resources.displayMetrics.density
        val padH = (16 * d).toInt()
        val padV = (10 * d).toInt()

        val root = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(padH, padV, padH, padV)
            clipChildren = false
            clipToPadding = false
        }

        val card = MaterialCardView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            radius = 18f * d
            cardElevation = 18f * d
            strokeWidth = (1 * d).toInt().coerceAtLeast(1)
            strokeColor = 0x26FFFFFF
            useCompatPadding = false
            setCardBackgroundColor(0xFF1A1A21.toInt())
            setOnClickListener { onTap() }
        }

        val iv = ImageView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        card.addView(iv)
        root.addView(card)
        return VH(root, card, iv)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = items[position]
        ArtworkLoader.loadInto(holder.imageView, t.artUri, t.fallbackArtRes, maxDimPx = 1024)
        holder.imageView.contentDescription = "${t.title} album art"
    }
}

/**
 * Ultra-smooth gliding sheet-after-sheet PageTransformer:
 * - Outgoing sleeve glides smoothly off with gentle tilt & depth shadow.
 * - Next 2 queued sleeves clearly peek behind in a layered Spotify-style stack
 *   and rise forward smoothly with fluid cubic easing.
 */
class GlidingSheetPageTransformer : ViewPager2.PageTransformer {
    override fun transformPage(page: View, position: Float) {
        val width = page.width.toFloat().coerceAtLeast(1f)
        val d = page.resources.displayMetrics.density
        when {
            position < -1f -> {
                page.alpha = 0f
                page.translationX = 0f
            }
            position <= 0f -> {
                val p = abs(position)
                // Smooth cubic ease-out for silky sleeve exit
                val eased = 1f - (1f - p) * (1f - p)
                page.alpha = (1f - eased * 0.30f).coerceIn(0f, 1f)
                page.translationX = position * width * 1.04f
                page.translationY = p * 8f * d
                page.translationZ = 28f * d
                val s = 1f - eased * 0.04f
                page.scaleX = s
                page.scaleY = s
                page.rotation = position * 5.2f
                page.pivotX = width * 0.5f
                page.pivotY = page.height * 0.92f
            }
            position <= 2.2f -> {
                val clamped = position.coerceAtMost(2.2f)
                // Layered next sleeves visibly peeking from the right/top edge
                page.alpha = (1f - clamped * 0.26f).coerceIn(0.32f, 1f)
                page.translationX = -position * width + clamped * 26f * d
                page.translationY = -clamped * 7f * d
                page.translationZ = (20f - clamped * 7f) * d
                val scale = (1f - clamped * 0.075f).coerceIn(0.82f, 1f)
                page.scaleX = scale
                page.scaleY = scale
                page.rotation = clamped * 1.8f
                page.pivotX = width * 0.5f
                page.pivotY = page.height * 0.5f
                if (abs(position) < 0.008f) {
                    page.alpha = 1f
                    page.rotation = 0f
                    page.translationY = 0f
                    page.translationX = 0f
                    page.scaleX = 1f
                    page.scaleY = 1f
                }
            }
            else -> {
                page.alpha = 0f
                page.translationX = 0f
            }
        }
    }
}
