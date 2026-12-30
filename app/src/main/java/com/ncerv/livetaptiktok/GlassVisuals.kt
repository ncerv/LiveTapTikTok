package com.ncerv.livetaptiktok

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import kotlin.math.max

/** Shared presentation-only materials for the monochrome PIXEL 3D / LIQUID GLASS UI. */
internal object GlassButtonStyle {
    fun create(fill: Int, cellSizePx: Int): StateListDrawable {
        fun surface(color: Int, edge: Int = GlassPalette.EDGE) =
            PixelArtDrawable(color, edge, GlassPalette.SHADOW, cellSizePx)

        return StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled),
                surface(withAlpha(fill, 0.48f), withAlpha(GlassPalette.EDGE, 0.55f)))
            addState(intArrayOf(android.R.attr.state_pressed),
                surface(mix(fill, Color.WHITE, 0.09f)))
            addState(intArrayOf(android.R.attr.state_focused),
                surface(mix(fill, Color.WHITE, 0.14f)))
            addState(intArrayOf(), surface(fill))
        }
    }

    private fun mix(base: Int, overlay: Int, amount: Float): Int {
        val inverse = 1f - amount
        return Color.argb(
            Color.alpha(base),
            (Color.red(base) * inverse + Color.red(overlay) * amount).toInt(),
            (Color.green(base) * inverse + Color.green(overlay) * amount).toInt(),
            (Color.blue(base) * inverse + Color.blue(overlay) * amount).toInt()
        )
    }

    private fun withAlpha(color: Int, amount: Float): Int =
        (color and 0x00FFFFFF) or ((Color.alpha(color) * amount).toInt().coerceIn(0, 255) shl 24)
}

/** Static graphite gradient, faint construction grid and subtle voxel glints. */
internal class GlassBackdropDrawable(
    private val gridSpacingPx: Int
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        isDither = true
    }

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        if (b.isEmpty) return
        val save = canvas.save()
        canvas.clipRect(b)

        paint.shader = LinearGradient(
            0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            intArrayOf(0xFF111213.toInt(), 0xFF0B0C0D.toInt(), 0xFF090A0B.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, paint)

        paint.shader = RadialGradient(
            b.left + b.width() * 0.16f,
            b.top + b.height() * 0.035f,
            max(b.width(), b.height()) * 0.72f,
            intArrayOf(0x12FFFFFF, 0x04FFFFFF, 0x00000000),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, paint)
        paint.shader = null

        val step = max(24, gridSpacingPx)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = 0x08FFFFFF
        var x = b.left + step
        while (x < b.right) {
            canvas.drawLine(x.toFloat(), b.top.toFloat(), x.toFloat(), b.bottom.toFloat(), paint)
            x += step
        }
        var y = b.top + step
        while (y < b.bottom) {
            canvas.drawLine(b.left.toFloat(), y.toFloat(), b.right.toFloat(), y.toFloat(), paint)
            y += step
        }

        paint.style = Paint.Style.FILL
        paint.color = 0x12FFFFFF
        val unit = max(2, step / 12).toFloat()
        val glints = arrayOf(
            b.left + step * 2 to b.top + step * 3,
            b.left + step * 7 to b.top + step * 5,
            b.left + step * 4 to b.top + step * 11
        )
        glints.forEach { (gx, gy) ->
            if (gx < b.right && gy < b.bottom) {
                canvas.drawRect(gx.toFloat(), gy.toFloat(), gx + unit, gy + unit, paint)
            }
        }

        canvas.restoreToCount(save)
        paint.shader = null
        paint.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}
