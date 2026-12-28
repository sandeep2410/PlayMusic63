package com.playmusic63.offline.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import androidx.palette.graphics.Palette
import com.playmusic63.offline.R
import com.playmusic63.offline.data.PaletteColors

object ArtworkLoader {

    private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val paletteCache = HashMap<String, PaletteColors>()

    fun loadInto(imageView: ImageView, artUri: String?, fallbackRes: Int, maxDimPx: Int = 512) {
        val ctx = imageView.context
        if (!artUri.isNullOrBlank() && !artUri.startsWith("http")) {
            val key = "$artUri@$maxDimPx"
            val cached = bitmapCache.get(key)
            if (cached != null) {
                imageView.setImageBitmap(cached)
                return
            }
            val loaded = decodeSampledFromUri(ctx, artUri, maxDimPx)
            if (loaded != null) {
                bitmapCache.put(key, loaded)
                imageView.setImageBitmap(loaded)
                return
            }
        }
        imageView.setImageResource(if (fallbackRes != 0) fallbackRes else R.drawable.cover_midnight)
    }

    private fun decodeSampledFromUri(context: Context, artUri: String, maxDim: Int): Bitmap? {
        return runCatching {
            val uri = Uri.parse(artUri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun loadSmallBitmap(context: Context, artUri: String?, fallbackRes: Int): Bitmap? {
        if (!artUri.isNullOrBlank() && !artUri.startsWith("http")) {
            decodeSampledFromUri(context, artUri, 160)?.let { return it }
        }
        val res = if (fallbackRes != 0) fallbackRes else R.drawable.cover_midnight
        return runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeResource(context.resources, res, opts)
        }.getOrNull()
    }

    fun extractPalette(context: Context, artUri: String?, fallbackRes: Int, onReady: (PaletteColors) -> Unit) {
        val defaultColors = PaletteColors(
            deckColor = Color.parseColor("#211B18"),
            topBarColor = Color.parseColor("#18181B"),
            accentColor = Color.parseColor("#FF5722"),
            onAccentColor = Color.WHITE
        )
        val cacheKey = artUri?.takeIf { it.isNotBlank() } ?: "res:$fallbackRes"
        paletteCache[cacheKey]?.let {
            onReady(it)
            return
        }
        val bmp = loadSmallBitmap(context, artUri, fallbackRes) ?: run {
            onReady(defaultColors)
            return
        }
        Palette.from(bmp).generate { p ->
            if (p == null) {
                onReady(defaultColors)
                return@generate
            }
            val vib = p.getVibrantColor(p.getLightVibrantColor(Color.parseColor("#FF5722")))
            val dark = p.getDarkMutedColor(p.getDarkVibrantColor(Color.parseColor("#211B18")))
            val deck = blendDark(dark, vib, 0.22f, 0.52f)
            val top = blendDark(dark, Color.BLACK, 0.35f, 0.45f)
            val lum = (0.299 * Color.red(vib) + 0.587 * Color.green(vib) + 0.114 * Color.blue(vib)) / 255.0
            val onAcc = if (lum > 0.65) Color.parseColor("#121212") else Color.WHITE
            val pal = PaletteColors(deck, top, vib, onAcc)
            paletteCache[cacheKey] = pal
            onReady(pal)
        }
    }

    private fun blendDark(c1: Int, c2: Int, ratio: Float, scale: Float): Int {
        val r = (((Color.red(c1) * (1 - ratio)) + (Color.red(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        val g = (((Color.green(c1) * (1 - ratio)) + (Color.green(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        val b = (((Color.blue(c1) * (1 - ratio)) + (Color.blue(c2) * ratio)) * scale + 12).toInt().coerceIn(18, 76)
        return Color.rgb(r, g, b)
    }
}
