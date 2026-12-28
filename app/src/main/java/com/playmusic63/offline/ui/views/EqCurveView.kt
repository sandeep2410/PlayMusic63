package com.playmusic63.offline.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

class EqCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var bandsDb: IntArray = intArrayOf(2, 0, 0, 1, 2)
        set(value) { field = value; invalidate() }
    var eqEnabled: Boolean = true
        set(value) { field = value; invalidate() }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1AFFFFFF")
        strokeWidth = 1.5f
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33FFFFFF")
        strokeWidth = 2f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val midY = h / 2f
        canvas.drawLine(0f, h * 0.25f, w, h * 0.25f, gridPaint)
        canvas.drawLine(0f, midY, w, midY, zeroPaint)
        canvas.drawLine(0f, h * 0.75f, w, h * 0.75f, gridPaint)

        val padX = 36f
        val usableH = (h / 2f) - 24f
        val xs = FloatArray(bandsDb.size) { i ->
            padX + (i.toFloat() / (bandsDb.size - 1).coerceAtLeast(1)) * (w - padX * 2f)
        }
        val ys = FloatArray(bandsDb.size) { i ->
            val v = if (eqEnabled) bandsDb[i].coerceIn(-12, 12) else 0
            midY - (v / 12f) * usableH
        }

        val curve = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 0 until xs.size - 1) {
                val mx = (xs[i] + xs[i + 1]) / 2f
                cubicTo(mx, ys[i], mx, ys[i + 1], xs[i + 1], ys[i + 1])
            }
        }
        val fill = Path(curve).apply {
            lineTo(xs.last(), h)
            lineTo(xs.first(), h)
            close()
        }

        val accent = if (eqEnabled) Color.parseColor("#FF5722") else Color.parseColor("#777777")
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            if (eqEnabled) Color.parseColor("#66FF5722") else Color.parseColor("#33888888"),
            Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawPath(fill, fillPaint)
        linePaint.color = accent
        canvas.drawPath(curve, linePaint)

        dotPaint.color = if (eqEnabled) Color.parseColor("#FF7043") else Color.parseColor("#999999")
        for (i in xs.indices) {
            canvas.drawCircle(xs[i], ys[i], 9f, dotPaint)
        }
    }
}
