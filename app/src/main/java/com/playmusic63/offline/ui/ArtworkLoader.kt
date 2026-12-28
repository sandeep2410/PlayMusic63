package com.playmusic63.offline.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.widget.ImageView
import androidx.palette.graphics.Palette
import com.playmusic63.offline.R
import com.playmusic63.offline.data.PaletteColors

object ArtworkLoader {

    fun loadInto(imageView: ImageView, artUri: String?, fallbackRes: Int) {
        val ctx = imageView.context
        if (!artUri.isNullOrBlank()) {
            val loaded = runCatching {
                ctx.contentResolver.openInputStream(Uri.parse(artUri))?.use {
                    BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
            if (loaded != null) {
                imageView.setImageBitmap(loaded)
                return
            }
        }
        imageView.setImageResource(if (fallbackRes != 0) fallbackRes else R.drawable.cover_midnight)
    }

    fun loadBitmap(context: Context, artUri: String?, fallbackRes: Int): Bitmap? {
        if (!artUri.isNullOrBlank()) {
            val bmp = runCatching {
                context.contentResolver.openInputStream(Uri.parse(artUri))?.use {
                    BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        val res = if (fallbackRes != 0) fallbackRes else R.drawable.cover_midnight
        return runCatching { BitmapFactory.decodeResource(context.resources, res) }.getOrNull()
    }

    fun extractPalette(context: Context, artUri: String?, fallbackRes: Int, onReady: (PaletteColors) -> Unit) {
        val defaultColors = PaletteColors(
            deckColor = Color.parseColor("#211B18"),
            topBarColor = Color.parseColor("#18181B"),
            accentColor = Color.parseColor("#FF5722"),
            onAccentColor = Color.WHITE
        )
        val bmp = loadBitmap(context, artUri, fallbackRes) ?: run {
            onReady(defaultColors); return
        }
        Palette.from(bmp).generate { p ->
            if (p == null) { onReady(defaultColors); return@generate }
            val vib = p.getVibrantColor(p.getLightVibrantColor(Color.parseColor("#FF5722")))
            val dark = p.getDarkMutedColor(p.getDarkVibrantColor(Color.parseColor("#211B18")))
            val deck = blendDark(dark, vib, 0.22f, 0.52f)
            val top = blendDark(dark, Color.BLACK, 0.35f, 0.45f)
            val lum = (0.299 * Color.red(vib) + 0.587 * Color.green(vib) + 0.114 * Color.blue(vib)) / 255.0
            val onAcc = if (lum > 0.65) Color.parseColor("#121212") else Color.WHITE
            onReady(PaletteColors(deck, top, vib, onAcc))
        }
    }

    private fun blendDark(c1: Int, c2: Int, ratio: Float, scale: Float): Int {
        val r = (((Color.red(c1) * (1 - ratio)) + (Color.red(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        val g = (((Color.green(c1) * (1 - ratio)) + (Color.green(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        val b = (((Color.blue(c1) * (1 - ratio)) + (Color.blue(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        return Color.rgb(r, g, b)
    }
}
