package com.ncerv.livetaptiktok

import kotlin.math.ceil

/**
 * Conservative adaptive CPS controller.
 *
 * The user-selected CPS remains the ceiling. It starts at up to 5 CPS, raises by
 * one only after two healthy measurement windows, and drops by two on a failure
 * or when callback latency approaches the requested period.
 */
class AdaptiveRateController(
    initialCps: Int,
    ceilingCps: Int,
    startedAtMs: Long,
    baseline: GesturePerformanceMetrics.Snapshot
) {
    companion object {
        private const val WINDOW_MS = 5_000L
    }

    var currentCps: Int = initialCps.coerceIn(1, ceilingCps.coerceIn(1, 30))
        private set

    private var ceiling = ceilingCps.coerceIn(1, 30)
    private var windowStartedAtMs = startedAtMs
    private var baselineSnapshot = baseline
    private var healthyWindows = 0

    fun setCeiling(value: Int) {
        ceiling = value.coerceIn(1, 30)
        currentCps = currentCps.coerceAtMost(ceiling).coerceAtLeast(1)
        healthyWindows = 0
    }

    fun evaluate(nowMs: Long, snapshot: GesturePerformanceMetrics.Snapshot): Int {
        if (nowMs - windowStartedAtMs < WINDOW_MS) return currentCps

        val attemptsDelta = (snapshot.attempts - baselineSnapshot.attempts).coerceAtLeast(0)
        val completedDelta = (snapshot.completed - baselineSnapshot.completed).coerceAtLeast(0)
        val cancelledDelta = (snapshot.cancelled - baselineSnapshot.cancelled).coerceAtLeast(0)
        val rejectedDelta = (snapshot.rejected - baselineSnapshot.rejected).coerceAtLeast(0)
        val outcomeCount = completedDelta + cancelledDelta + rejectedDelta
        val durationDelta = (snapshot.totalGestureMs - baselineSnapshot.totalGestureMs).coerceAtLeast(0L)
        val avgWindowMs = if (completedDelta == 0) 0L else durationDelta / completedDelta
        val requestedPeriodMs = ceil(1_000.0 / currentCps).toLong().coerceAtLeast(1L)

        if (attemptsDelta >= 3 && outcomeCount >= 3) {
            val failureCount = cancelledDelta + rejectedDelta
            val failureRate = failureCount.toFloat() / attemptsDelta.coerceAtLeast(1)
            val hasFailures = failureCount >= 2 || failureRate >= 0.02f
            val latencyTooHigh = completedDelta >= 3 &&
                avgWindowMs >= requestedPeriodMs * 0.90

            when {
                hasFailures || latencyTooHigh -> {
                    currentCps = (currentCps - 2).coerceAtLeast(1)
                    healthyWindows = 0
                }
                completedDelta >= 3 && avgWindowMs <= requestedPeriodMs * 0.65 -> {
                    healthyWindows++
                    if (healthyWindows >= 2 && currentCps < ceiling) {
                        currentCps++
                        healthyWindows = 0
                    }
                }
                else -> healthyWindows = 0
            }
        } else {
            healthyWindows = 0
        }

        baselineSnapshot = snapshot
        windowStartedAtMs = nowMs
        return currentCps
    }
}
