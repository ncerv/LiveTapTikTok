package com.ncerv.livetaptiktok

/**
 * JNI facade for the Rust tap engine.
 *
 * Rust owns rate selection, the deadline scheduler, adaptive CPS and all dispatch
 * metrics. Kotlin calls this facade only from the Android accessibility service
 * because Android itself owns AccessibilityService.dispatchGesture().
 */
class RustTapEngine : AutoCloseable {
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

    companion object {
        const val MAX_ADAPTIVE_CPS = 20

        private val nativeLoaded: Boolean = try {
            System.loadLibrary("tapengine")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    private val handle: Long

    init {
        check(nativeLoaded) {
            "No se pudo cargar el motor Rust de LiveTap para esta arquitectura."
        }
        handle = nativeCreate()
        check(handle != 0L) { "No se pudo crear el motor Rust de LiveTap." }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigure(handle: Long, cps: Int, adaptive: Boolean, nowMs: Long)
    private external fun nativeStart(handle: Long, nowMs: Long, reset: Boolean)
    private external fun nativePause(handle: Long)
    private external fun nativeStop(handle: Long)
    private external fun nativeActiveCps(handle: Long): Int
    private external fun nativeIntervalMs(handle: Long, cps: Int): Int
    private external fun nativeDelayUntilDue(handle: Long, nowMs: Long): Long
    private external fun nativeRecordAttempt(handle: Long, nowMs: Long)
    private external fun nativeRecordAccepted(handle: Long)
    private external fun nativeRecordCompleted(handle: Long, durationMs: Long, nowMs: Long)
    private external fun nativeRecordCancelled(handle: Long)
    private external fun nativeRecordRejected(handle: Long)
    private external fun nativeEvaluateAdaptive(handle: Long, nowMs: Long): Int
    private external fun nativeMetric(handle: Long, index: Int, nowMs: Long): Long

    fun configure(cps: Int, adaptive: Boolean, nowMs: Long) =
        nativeConfigure(handle, cps.coerceIn(1, 30), adaptive, nowMs)

    fun start(nowMs: Long, reset: Boolean) = nativeStart(handle, nowMs, reset)
    fun pause() = nativePause(handle)
    fun stop() = nativeStop(handle)
    fun activeCps(): Int = nativeActiveCps(handle).coerceIn(1, 30)
    fun intervalMs(cps: Int): Int = nativeIntervalMs(handle, cps).coerceIn(34, 1_000)
    fun delayUntilDue(nowMs: Long): Long = nativeDelayUntilDue(handle, nowMs)
    fun recordAttempt(nowMs: Long) = nativeRecordAttempt(handle, nowMs)
    fun recordAccepted() = nativeRecordAccepted(handle)
    fun recordCompleted(durationMs: Long, nowMs: Long) =
        nativeRecordCompleted(handle, durationMs.coerceAtLeast(0), nowMs)
    fun recordCancelled() = nativeRecordCancelled(handle)
    fun recordRejected() = nativeRecordRejected(handle)
    fun evaluateAdaptiveRate(nowMs: Long): Int = nativeEvaluateAdaptive(handle, nowMs)

    fun snapshot(nowMs: Long) = Snapshot(
        attempts = metric(0, nowMs).toInt(),
        accepted = metric(1, nowMs).toInt(),
        completed = metric(2, nowMs).toInt(),
        cancelled = metric(3, nowMs).toInt(),
        rejected = metric(4, nowMs).toInt(),
        completionPercent = metric(5, nowMs) / 1_000f,
        effectiveCps = metric(6, nowMs) / 1_000f,
        averageGestureMs = metric(7, nowMs),
        totalGestureMs = metric(8, nowMs),
        averageCompletionGapMs = metric(9, nowMs),
        maxCompletionGapMs = metric(10, nowMs)
    )

    private fun metric(index: Int, nowMs: Long) = nativeMetric(handle, index, nowMs)

    override fun close() = nativeDestroy(handle)
}
