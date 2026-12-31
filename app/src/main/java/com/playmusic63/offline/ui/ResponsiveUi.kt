package com.playmusic63.offline.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import java.util.Calendar

/**
 * Responsive breakpoint & color helpers so PLAY fits compact phones, standard phones,
 * landscape mode, foldables, and tablets cleanly while staying genre-universal.
 */
object ResponsiveUi {

    fun screenWidthDp(context: Context): Int {
        val dm = context.resources.displayMetrics
        return (dm.widthPixels / dm.density).toInt()
    }

    /** Dynamic album/artist/playlist/radio card columns based on live window width. */
    fun gridSpanCount(context: Context): Int {
        val w = screenWidthDp(context)
        return when {
            w >= 1020 -> 5
            w >= 720 -> 4
            w >= 480 -> 3
            else -> 2
        }
    }

    /** Compact Spotify-style quick-resume tile columns. */
    fun quickGridSpanCount(context: Context): Int {
        val w = screenWidthDp(context)
        return when {
            w >= 980 -> 4
            w >= 640 -> 3
            else -> 2
        }
    }

    fun isTablet(context: Context): Boolean = context.resources.configuration.smallestScreenWidthDp >= 600

    fun isCompactPhone(context: Context): Boolean = screenWidthDp(context) < 350

    fun greetingForNow(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night listening"
        }
    }

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    fun darken(color: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(color) * f).toInt(),
            (Color.green(color) * f).toInt(),
            (Color.blue(color) * f).toInt()
        )
    }

    fun roundedBg(fillColor: Int, radiusPx: Float, strokeColor: Int = Color.TRANSPARENT, strokePx: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
    }

    fun heroGradientBg(accentColor: Int, radiusPx: Float): GradientDrawable {
        val deep = darken(accentColor, 0.34f)
        val mid = darken(accentColor, 0.68f)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(accentColor, mid, deep)
        ).apply {
            cornerRadius = radiusPx
            setStroke(2, withAlpha(Color.WHITE, 38))
        }
    }

    fun onAccentColor(accentColor: Int): Int {
        val r = Color.red(accentColor) / 255.0
        val g = Color.green(accentColor) / 255.0
        val b = Color.blue(accentColor) / 255.0
        val lin = { c: Double -> if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4) }
        val lum = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
        val contrastWhite = 1.05 / (lum + 0.05)
        val contrastBlack = (lum + 0.05) / 0.05
        return if (contrastBlack >= contrastWhite) Color.BLACK else Color.WHITE
    }

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    const val LIVE_GREEN: Int = 0xFF00E676.toInt()
    const val LIVE_GREEN_SURFACE: Int = 0xFF14291D.toInt()

    /** Renders a label prefixed by a bright green live indicator dot (`●`). */
    fun liveDotText(label: String, dotColor: Int = LIVE_GREEN): CharSequence {
        val text = "● $label"
        return android.text.SpannableString(text).apply {
            setSpan(
                android.text.style.ForegroundColorSpan(dotColor),
                0,
                1,
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
