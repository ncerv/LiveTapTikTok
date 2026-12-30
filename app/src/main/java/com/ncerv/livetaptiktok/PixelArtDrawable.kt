package com.ncerv.livetaptiktok

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.max

/**
 * Lightweight stepped-voxel glass surface.
 *
 * The silhouette keeps a restrained pixel/bevel geometry; translucent graphite,
 * a top reflection, an inner rim and an offset shadow provide the liquid-glass
 * depth without runtime blur, continuous animation or external dependencies.
 */
class PixelArtDrawable(
    private val fillColor: Int,
    private val edgeColor: Int,
    private val shadowColor: Int,
    private val cellSizePx: Int
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        isDither = true
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val unit = max(1, cellSizePx).toFloat()
        if (bounds.width() <= unit * 4 || bounds.height() <= unit * 4) {
            paint.shader = null
            paint.color = fillColor
            canvas.drawRect(bounds, paint)
            return
        }

        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()

        // Soft-looking depth is represented with a low-cost offset silhouette.
        paint.shader = null
        paint.color = shadowColor
        canvas.drawPath(steppedPath(left, top + unit * 1.35f, right, bottom + unit * 1.35f, unit), paint)

        val outer = steppedPath(left, top, right, bottom, unit)
        paint.color = edgeColor
        canvas.drawPath(outer, paint)

        val inset = max(1f, unit * 0.72f)
        val inner = steppedPath(
            left + inset,
            top + inset,
            right - inset,
            bottom - inset,
            max(1f, unit - 1f)
        )
        paint.shader = LinearGradient(
            0f,
            top + inset,
            0f,
            bottom - inset,
            intArrayOf(
                blend(fillColor, Color.WHITE, 0.075f),
                fillColor,
                blend(fillColor, Color.BLACK, 0.11f)
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.color = Color.WHITE
        canvas.drawPath(inner, paint)
        paint.shader = null

        // A broken, pixel-stepped specular edge is more restrained than a neon glow.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, unit * 0.42f)
        paint.color = 0x3FFFFFFF
        val highlight = Path().apply {
            moveTo(left + unit * 2.5f, top + unit * 1.1f)
            lineTo(left + unit * 2.5f, top + unit * 0.62f)
            lineTo(right - unit * 2.5f, top + unit * 0.62f)
        }
        canvas.drawPath(highlight, paint)

        paint.strokeWidth = max(1f, unit * 0.28f)
        paint.color = 0x1FFFFFFF
        canvas.drawLine(
            left + unit * 1.8f,
            bottom - unit * 1.3f,
            right - unit * 1.8f,
            bottom - unit * 1.3f,
            paint
        )
        paint.style = Paint.Style.FILL
    }

    private fun blend(base: Int, overlay: Int, amount: Float): Int {
        val inverse = 1f - amount
        return Color.argb(
            Color.alpha(base),
            (Color.red(base) * inverse + Color.red(overlay) * amount).toInt(),
            (Color.green(base) * inverse + Color.green(overlay) * amount).toInt(),
            (Color.blue(base) * inverse + Color.blue(overlay) * amount).toInt()
        )
    }

    private fun steppedPath(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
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