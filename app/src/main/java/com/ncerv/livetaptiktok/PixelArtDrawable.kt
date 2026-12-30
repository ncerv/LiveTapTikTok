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
 * Reusable stepped-voxel glass material. A layered offset silhouette, translucent
 * beveled rim, neutral gradient, inner reflection and pixel facets create depth
 * without realtime blur, animation, or changes to view behavior.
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
    private var drawableAlpha = 255
    private var drawableColorFilter: ColorFilter? = null

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val unit = max(1, cellSizePx).toFloat()
        if (bounds.width() <= unit * 4 || bounds.height() <= unit * 4) {
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = applyAlpha(fillColor)
            paint.colorFilter = drawableColorFilter
            canvas.drawRect(bounds, paint)
            return
        }

        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()
        val save = canvas.save()
        canvas.clipRect(bounds)

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.colorFilter = drawableColorFilter
        paint.color = applyAlpha(shadowColor)
        canvas.drawPath(
            steppedPath(left, top + unit * 1.25f, right, bottom + unit * 1.25f, unit),
            paint
        )

        val outer = steppedPath(left, top, right, bottom, unit)
        paint.shader = LinearGradient(
            0f, top, 0f, bottom,
            intArrayOf(
                applyAlpha(blend(edgeColor, Color.WHITE, 0.18f)),
                applyAlpha(edgeColor),
                applyAlpha(blend(edgeColor, Color.BLACK, 0.18f))
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(outer, paint)
        paint.shader = null

        val inset = max(1f, unit * 0.72f)
        val inner = steppedPath(
            left + inset, top + inset, right - inset, bottom - inset,
            max(1f, unit - 1f)
        )
        paint.shader = LinearGradient(
            0f, top + inset, 0f, bottom - inset,
            intArrayOf(
                applyAlpha(blend(fillColor, Color.WHITE, 0.105f)),
                applyAlpha(fillColor),
                applyAlpha(blend(fillColor, Color.BLACK, 0.13f))
            ),
            floatArrayOf(0f, 0.44f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(inner, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, unit * 0.34f)
        paint.color = applyAlpha(0x36FFFFFF)
        canvas.drawPath(inner, paint)

        paint.strokeWidth = max(1f, unit * 0.42f)
        paint.color = applyAlpha(0x52FFFFFF)
        val highlight = Path().apply {
            moveTo(left + unit * 2.5f, top + unit * 1.08f)
            lineTo(left + unit * 2.5f, top + unit * 0.56f)
            lineTo(right - unit * 2.5f, top + unit * 0.56f)
        }
        canvas.drawPath(highlight, paint)

        paint.style = Paint.Style.FILL
        paint.color = applyAlpha(0x2FFFFFFF)
        val glint = max(1f, unit * 0.55f)
        canvas.drawRect(
            left + unit * 2.7f, top + unit * 0.78f,
            left + unit * 2.7f + glint, top + unit * 0.78f + glint, paint
        )
        canvas.drawRect(
            left + unit * 2.7f + glint * 1.7f, top + unit * 0.78f,
            left + unit * 2.7f + glint * 2.7f, top + unit * 0.78f + glint, paint
        )

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, unit * 0.26f)
        paint.color = applyAlpha(0x20FFFFFF)
        canvas.drawLine(
            left + unit * 1.8f, bottom - unit * 1.3f,
            right - unit * 1.8f, bottom - unit * 1.3f, paint
        )

        canvas.restoreToCount(save)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.colorFilter = drawableColorFilter
    }

    private fun applyAlpha(color: Int): Int {
        val alpha = (Color.alpha(color) * drawableAlpha / 255f).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (alpha shl 24)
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
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        drawableColorFilter = colorFilter
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
