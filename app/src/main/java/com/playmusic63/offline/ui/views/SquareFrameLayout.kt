package com.playmusic63.offline.ui.views

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * Forces a clean 1:1 square aspect ratio so album covers and 2x2 playlist collages
 * look sharp and balanced across every phone, foldable, and tablet width.
 */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
