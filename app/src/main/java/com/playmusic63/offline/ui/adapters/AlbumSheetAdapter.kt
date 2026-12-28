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
        val padH = (20 * d).toInt()
        val padV = (16 * d).toInt()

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
            radius = 12f * d
            cardElevation = 14f * d
            useCompatPadding = false
            setCardBackgroundColor(0xFF1C1C20.toInt())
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
 * Custom ViewPager2 PageTransformer blending Spotify's modern stacked deck proportions
 * with a tactile "gliding sheet after sheet" transition:
 * - Outgoing sheet glides cleanly off the stack with subtle tilt & high elevation.
 * - Incoming sheets rest right behind in a scaled stack and rise forward smoothly.
 */
class GlidingSheetPageTransformer : ViewPager2.PageTransformer {
    override fun transformPage(page: View, position: Float) {
        val width = page.width.toFloat().coerceAtLeast(1f)
        when {
            position < -1f -> {
                page.alpha = 0f
                page.translationX = 0f
            }
            position <= 0f -> {
                // Outgoing active sleeve gliding off to the left with slight wrist tilt
                page.alpha = (1f + position * 0.28f).coerceIn(0f, 1f)
                page.translationX = position * width * 1.02f
                page.translationY = -position * 14f
                page.translationZ = 24f
                val s = 1f + position * 0.03f
                page.scaleX = s
                page.scaleY = s
                page.rotation = position * 6.0f
                page.pivotX = width * 0.5f
                page.pivotY = page.height * 0.90f
            }
            position <= 2f -> {
                // Stacked sheets waiting right behind, gliding smoothly up to center stage
                val clamped = position.coerceAtMost(2f)
                val d = page.resources.displayMetrics.density
                page.alpha = (0.42f + (1f - clamped * 0.34f)).coerceIn(0.28f, 1f)
                page.translationX = -position * width + clamped * 20f * d
                page.translationY = -clamped * 10f * d
                page.translationZ = 16f - clamped * 6f
                val scale = (1f - clamped * 0.065f).coerceIn(0.84f, 1f)
                page.scaleX = scale
                page.scaleY = scale
                page.rotation = clamped * 1.6f
                page.pivotX = width * 0.5f
                page.pivotY = page.height * 0.5f
                // Keep subtle depth dim for background cards
                if (abs(position) < 0.01f) {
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
