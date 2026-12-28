package com.playmusic63.offline.ui.adapters

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.playmusic63.offline.data.LyricLine

class LyricsAdapter(
    private var lines: List<LyricLine> = emptyList(),
    private var activeIndex: Int = -1,
    private var isSynced: Boolean = true,
    private var accentColor: Int = Color.parseColor("#FF7043"),
    private val onLineClick: (LyricLine) -> Unit
) : RecyclerView.Adapter<LyricsAdapter.VH>() {

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    fun setData(newLines: List<LyricLine>, synced: Boolean, activeIdx: Int, accent: Int) {
        lines = newLines
        isSynced = synced
        activeIndex = activeIdx
        accentColor = accent
        notifyDataSetChanged()
    }

    fun setActive(newIndex: Int): Boolean {
        if (newIndex == activeIndex) return false
        val old = activeIndex
        activeIndex = newIndex
        if (old in lines.indices) notifyItemChanged(old)
        if (newIndex in lines.indices) notifyItemChanged(newIndex)
        return true
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val d = parent.resources.displayMetrics.density
        val tv = TextView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            gravity = Gravity.CENTER
            setPadding((20 * d).toInt(), (10 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
            lineHeight = (26 * d).toInt()
        }
        return VH(tv)
    }

    override fun getItemCount(): Int = lines.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val line = lines[position]
        val isActive = isSynced && position == activeIndex
        holder.tv.text = line.text
        if (!isSynced) {
            holder.tv.setTextColor(Color.parseColor("#E6FFFFFF"))
            holder.tv.textSize = 15.5f
            holder.tv.setTypeface(null, Typeface.NORMAL)
            holder.tv.alpha = 0.92f
        } else if (isActive) {
            holder.tv.setTextColor(Color.WHITE)
            holder.tv.textSize = 19f
            holder.tv.setTypeface(null, Typeface.BOLD)
            holder.tv.alpha = 1f
            holder.tv.setShadowLayer(12f, 0f, 0f, accentColor)
        } else {
            holder.tv.setTextColor(Color.parseColor("#99FFFFFF"))
            holder.tv.textSize = 15f
            holder.tv.setTypeface(null, Typeface.NORMAL)
            holder.tv.alpha = if (position < activeIndex) 0.48f else 0.70f
            holder.tv.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        holder.tv.setOnClickListener { onLineClick(line) }
    }
}
