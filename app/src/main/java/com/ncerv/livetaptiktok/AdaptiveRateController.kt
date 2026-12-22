package com.ncerv.livetaptiktok

import kotlin.math.ceil

/**
 * Adaptive CPS is deliberately limited to 20 based on the user's observed
 * recognition drop above that rate. Android callbacks are the only signal
 * available here; this controller cannot verify TikTok-side like registration.
 */
class AdaptiveRateController(
    initialCps: Int,
    ceilingCps: Int,
    startedAtMs: Long,
    baseline: GesturePerformanceMetrics.Snapshot
) {
    companion object {
        private const val WINDOW_MS = 5_000L
        const val MAX_ADAPTIVE_CPS = 20
    }

    var currentCps: Int = initialCps.coerceIn(
        1, ceilingCps.coerceIn(1, MAX_ADAPTIVE_CPS)
    )
        private set

    private var ceiling = ceilingCps.coerceIn(1, MAX_ADAPTIVE_CPS)
    private var windowStartedAtMs = startedAtMs
    private var baselineSnapshot = baseline

    fun setCeiling(value: Int) {
        ceiling = value.coerceIn(1, MAX_ADAPTIVE_CPS)
        currentCps = currentCps.coerceAtMost(ceiling).coerceAtLeast(1)
    }

    fun evaluate(nowMs: Long, snapshot: GesturePerformanceMetrics.Snapshot): Int {
        if (nowMs - windowStartedAtMs < WINDOW_MS) return currentCps

        val attemptsDelta = (snapshot.attempts - baselineSnapshot.attempts).coerceAtLeast(0)
        val completedDelta = (snapshot.completed - baselineSnapshot.completed).coerceAtLeast(0)
        val cancelledDelta = (snapshot.cancelled - baselineSnapshot.cancelled).coerceAtLeast(0)
        val rejectedDelta = (snapshot.rejected - baselineSnapshot.rejected).coerceAtLeast(0)
        val outcomeCount = completedDelta + cancelledDelta + rejectedDelta
        val durationDelta = (snapshot.totalGestureMs - baselineSnapshot.totalGestureMs).coerceAtLeast(0L)
        val averageCallbackMs = if (completedDelta == 0) 0L else durationDelta / completedDelta
        val requestedPeriodMs = ceil(1_000.0 / currentCps).toLong().coerceAtLeast(1L)

        if (attemptsDelta >= 3 && outcomeCount >= 3) {
            val failureCount = cancelledDelta + rejectedDelta
            val failureRate = failureCount.toFloat() / attemptsDelta.coerceAtLeast(1)
            val hasFailures = failureCount >= 2 || failureRate >= 0.02f
            val callbackTooSlow = completedDelta >= 3 &&
                averageCallbackMs >= requestedPeriodMs * 0.90

            when {
                hasFailures || callbackTooSlow -> {
                    currentCps = (currentCps - 2).coerceAtLeast(1)
                }
                completedDelta >= 3 && averageCallbackMs <= requestedPeriodMs * 0.65 -> {
                    // One CPS step per healthy five-second window: responsive, but gradual.
                    if (currentCps < ceiling) currentCps++
                }
            }
        }

        baselineSnapshot = snapshot
        windowStartedAtMs = nowMs
        return currentCps
    }
}
