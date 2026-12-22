package com.ncerv.livetaptiktok

import org.junit.Assert.assertEquals
import org.junit.Test

class GesturePerformanceMetricsTest {
    @Test
    fun countsDispatchOutcomesAndComputesEffectiveRate() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)

        repeat(10) { index ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            metrics.recordCompleted(20L, (index + 1) * 100L)
        }
        metrics.recordAttempt()
        metrics.recordRejected()

        val snapshot = metrics.snapshot(1_000L)
        assertEquals(11, snapshot.attempts)
        assertEquals(10, snapshot.accepted)
        assertEquals(10, snapshot.completed)
        assertEquals(0, snapshot.cancelled)
        assertEquals(1, snapshot.rejected)
        assertEquals(90.909f, snapshot.completionPercent, 0.01f)
        assertEquals(20L, snapshot.averageGestureMs)
        assertEquals(100L, snapshot.averageCompletionGapMs)
        assertEquals(100L, snapshot.maxCompletionGapMs)
        assertEquals(10f, snapshot.effectiveCps, 0.01f)
    }

    @Test
    fun reportsLargeCompletionGapInRollingWindow() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        listOf(100L, 160L, 220L, 900L, 960L).forEach { at ->
            metrics.recordAttempt()
            metrics.recordAccepted()
            metrics.recordCompleted(20L, at)
        }

        val snapshot = metrics.snapshot(1_000L)
        assertEquals(215L, snapshot.averageCompletionGapMs)
        assertEquals(680L, snapshot.maxCompletionGapMs)
    }

    @Test
    fun reportsOngoingSilenceAfterTheLastAndroidCompletion() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        metrics.recordAttempt()
        metrics.recordAccepted()
        metrics.recordCompleted(20L, 100L)

        val snapshot = metrics.snapshot(1_600L)
        assertEquals(0L, snapshot.averageCompletionGapMs)
        assertEquals(1_500L, snapshot.maxCompletionGapMs)
    }

    @Test
    fun rollingRateExcludesOldCompletions() {
        val metrics = GesturePerformanceMetrics()
        metrics.reset(0L)
        metrics.recordAttempt()
        metrics.recordAccepted()
        metrics.recordCompleted(15L, 100L)
        metrics.recordAttempt()
        metrics.recordAccepted()
        metrics.recordCompleted(15L, 6_000L)

        val snapshot = metrics.snapshot(6_000L)
        assertEquals(0L, snapshot.averageCompletionGapMs)
        assertEquals(0L, snapshot.maxCompletionGapMs)
        assertEquals(0.2f, snapshot.effectiveCps, 0.01f)
    }
}
