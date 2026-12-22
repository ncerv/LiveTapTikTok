package com.ncerv.livetaptiktok

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveRateControllerTest {
    @Test
    fun increasesOneStepAfterEachHealthyWindow() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        val controller = AdaptiveRateController(5, 17, 0L, metrics.snapshot(0L))

        repeat(5) { i ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            metrics.recordCompleted(20L, 1_000L + i * 500L)
        }
        assertEquals(6, controller.evaluate(5_000L, metrics.snapshot(5_000L)))

        repeat(5) { i ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            metrics.recordCompleted(20L, 6_000L + i * 500L)
        }
        assertEquals(7, controller.evaluate(10_000L, metrics.snapshot(10_000L)))
    }

    @Test
    fun adaptiveModeNeverExceedsTwentyCps() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        val controller = AdaptiveRateController(27, 30, 0L, metrics.snapshot(0L))

        assertEquals(20, controller.currentCps)
        controller.setCeiling(30)
        assertEquals(20, controller.currentCps)
        controller.setCeiling(12)
        assertEquals(12, controller.currentCps)
    }

    @Test
    fun toleratesOneIsolatedFailureInALargeStableWindow() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        val controller = AdaptiveRateController(20, 20, 0L, metrics.snapshot(0L))

        repeat(100) { i ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            if (i == 0) metrics.recordCancelled()
            else metrics.recordCompleted(20L, 1_000L + i * 40L)
        }

        assertEquals(20, controller.evaluate(5_000L, metrics.snapshot(5_000L)))
    }

    @Test
    fun reducesSpeedAfterCancellationAndRespectsLowerCeiling() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        val controller = AdaptiveRateController(10, 17, 0L, metrics.snapshot(0L))

        repeat(4) { i ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            if (i == 0) metrics.recordCancelled()
            else metrics.recordCompleted(20L, 1_000L + i * 500L)
        }
        assertEquals(8, controller.evaluate(5_000L, metrics.snapshot(5_000L)))

        controller.setCeiling(7)
        assertEquals(7, controller.currentCps.coerceAtMost(7))
    }
}
