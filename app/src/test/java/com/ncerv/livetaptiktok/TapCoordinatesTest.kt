package com.ncerv.livetaptiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapCoordinatesTest {
    @Test
    fun centerUsesActualOnScreenPositionAndViewDimensions() {
        assertEquals(TapPoint(540, 960), TapCoordinates.center(514, 934, 52, 52))
    }

    @Test
    fun detectsWhenTargetCenterWouldHitTheControlPanel() {
        assertTrue(TapCoordinates.contains(540, 960, 500, 900, 116, 280))
        assertFalse(TapCoordinates.contains(640, 960, 500, 900, 116, 280))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAnUnmeasuredMarker() {
        TapCoordinates.center(10, 10, 0, 52)
    }
}
