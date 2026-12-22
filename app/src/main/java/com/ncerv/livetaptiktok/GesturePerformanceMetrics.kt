package com.ncerv.livetaptiktok

import java.util.ArrayDeque
import kotlin.math.min

/**
 * Measures only Android dispatch/callback outcomes. It never represents TikTok likes.
 * All methods are called on the AccessibilityService main thread.
 */
class GesturePerformanceMetrics(
    private val rollingWindowMs: Long = 5_000L
) {
    data class Snapshot(
        val attempts: Int,
        val accepted: Int,
        val completed: Int,
        val cancelled: Int,
        val rejected: Int,
        val completionPercent: Float,
        val effectiveCps: Float,
        val averageGestureMs: Long,
        val totalGestureMs: Long,
        val averageCompletionGapMs: Long,
        val maxCompletionGapMs: Long
    )

    private val recentCompletions = ArrayDeque<Long>()
    private var sessionStartedAtMs = 0L
    private var totalGestureMs = 0L
    private var lastCompletionAtMs = 0L

    var attempts = 0
        private set
    var accepted = 0
        private set
    var completed = 0
        private set
    var cancelled = 0
        private set
    var rejected = 0
        private set

    fun reset(nowMs: Long) {
        attempts = 0
        accepted = 0
        completed = 0
        cancelled = 0
        rejected = 0
        totalGestureMs = 0L
        lastCompletionAtMs = 0L
        recentCompletions.clear()
        sessionStartedAtMs = nowMs
    }

    fun recordAttempt() {
        attempts++
    }

    fun recordAccepted() {
        accepted++
    }

    fun recordCompleted(durationMs: Long, completedAtMs: Long) {
        completed++
        totalGestureMs += durationMs.coerceAtLeast(0L)
        lastCompletionAtMs = completedAtMs
        recentCompletions.addLast(completedAtMs)
        prune(completedAtMs)
    }

    fun recordCancelled() {
        cancelled++
    }

    fun recordRejected() {
        rejected++
    }

    fun snapshot(nowMs: Long): Snapshot {
        prune(nowMs)
        val elapsedMs = (nowMs - sessionStartedAtMs).coerceAtLeast(1L)
        val measurementMs = min(rollingWindowMs, elapsedMs).coerceAtLeast(1L)
        val completionPercent = if (attempts == 0) 0f
            else completed * 100f / attempts
        val effectiveCps = recentCompletions.size * 1_000f / measurementMs
        val averageMs = if (completed == 0) 0L else totalGestureMs / completed
        val timestamps = recentCompletions.toList()
        val gaps = timestamps.zipWithNext { previous, current -> current - previous }
        val averageGapMs = if (gaps.isEmpty()) 0L else gaps.sum() / gaps.size
        val historicalMaxGapMs = gaps.maxOrNull() ?: 0L
        val currentSilenceMs = if (lastCompletionAtMs == 0L) 0L else (nowMs - lastCompletionAtMs).coerceAtLeast(0L)
        val maxGapMs = maxOf(historicalMaxGapMs, currentSilenceMs)
        return Snapshot(
            attempts = attempts,
            accepted = accepted,
            completed = completed,
            cancelled = cancelled,
            rejected = rejected,
            completionPercent = completionPercent,
            effectiveCps = effectiveCps,
            averageGestureMs = averageMs,
            totalGestureMs = totalGestureMs,
            averageCompletionGapMs = averageGapMs,
            maxCompletionGapMs = maxGapMs
        )
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - rollingWindowMs
        while (recentCompletions.isNotEmpty() && recentCompletions.peekFirst() < cutoff) {
            recentCompletions.removeFirst()
        }
    }
}
