package com.ncerv.livetaptiktok

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassPaletteTest {
    @Test
    fun allDesignTokensUseNeutralGrayscaleChannels() {
        val tokens = intArrayOf(
            GlassPalette.BACKGROUND,
            GlassPalette.SURFACE,
            GlassPalette.SURFACE_RAISED,
            GlassPalette.PAPER,
            GlassPalette.INK,
            GlassPalette.MUTED,
            GlassPalette.HAIRLINE,
            GlassPalette.EDGE,
            GlassPalette.ACCENT,
            GlassPalette.ACCENT_DARK,
            GlassPalette.ACTIVE,
            GlassPalette.PAUSED,
            GlassPalette.SHADOW,
            GlassPalette.MARKER_FILL
        )

        tokens.forEach { color ->
            assertEquals(Color.red(color), Color.green(color))
            assertEquals(Color.green(color), Color.blue(color))
        }
    }
}