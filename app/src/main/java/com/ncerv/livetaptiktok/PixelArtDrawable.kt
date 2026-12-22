package com.ncerv.livetaptiktok

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.max

/**
 * Tiny stepped-corner drawable for the pixel-art HUD.
 * Hard edges and a one-cell offset shadow avoid soft, generic card styling.
 */
class PixelArtDrawable(
    private val fillColor: Int,
    private val edgeColor: Int,
    private val shadowColor: Int,
    private val cellSizePx: Int
) : Drawable() {
    private val paint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = false
        isDither = false
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val unit = max(1, cellSizePx)
        if (bounds.width() <= unit * 4 || bounds.height() <= unit * 4) {
            paint.color = fillColor
            canvas.drawRect(bounds, paint)
            return
        }

        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()
        val u = unit.toFloat()

        val shadow = steppedPath(left, top + u, right, bottom + u, 0f, u)
        paint.color = shadowColor
        canvas.drawPath(shadow, paint)

        val outer = steppedPath(left, top, right, bottom, 0f, u)
        paint.color = edgeColor
        canvas.drawPath(outer, paint)

        val inset = u
        val inner = steppedPath(
            left + inset,
            top + inset,
            right - inset,
            bottom - inset,
            0f,
            max(1f, u - 1f)
        )
        paint.color = fillColor
        canvas.drawPath(inner, paint)
    }

    private fun steppedPath(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        inset: Float,
        step: Float
    ) = Path().apply {
        val s = max(1f, step)
        moveTo(left + s * 2, top)
        lineTo(right - s * 2, top)
        lineTo(right - s * 2, top + s)
        lineTo(right - s, top + s)
        lineTo(right - s, top + s * 2)
        lineTo(right, top + s * 2)
        lineTo(right, bottom - s * 2)
        lineTo(right - s, bottom - s * 2)
        lineTo(right - s, bottom - s)
        lineTo(right - s * 2, bottom - s)
        lineTo(right - s * 2, bottom)
        lineTo(left + s * 2, bottom)
        lineTo(left + s * 2, bottom - s)
        lineTo(left + s, bottom - s)
        lineTo(left + s, bottom - s * 2)
        lineTo(left, bottom - s * 2)
        lineTo(left, top + s * 2)
        lineTo(left + s, top + s * 2)
        lineTo(left + s, top + s)
        lineTo(left + s * 2, top + s)
        close()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
