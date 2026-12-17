package com.ncerv.livetaptiktok

import org.junit.Assert.assertEquals
import org.junit.Test

class RustTimingEngineTest {
    @Test
    fun requestedCpsIsClampedAndConvertedToPeriod() {
        val engine = RustTimingEngine()
        assertEquals(1000, engine.intervalForCps(0))
        assertEquals(1000, engine.intervalForCps(1))
        assertEquals(100, engine.intervalForCps(10))
        assertEquals(33, engine.intervalForCps(30))
        assertEquals(33, engine.intervalForCps(100))
    }
}
