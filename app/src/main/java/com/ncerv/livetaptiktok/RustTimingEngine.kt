package com.ncerv.livetaptiktok

/**
 * Rust calculates a conservative requested period from CPS.
 * Android AccessibilityService remains responsible for dispatching and measuring each gesture.
 */
class RustTimingEngine {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("tapengine")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun intervalForCpsNative(cps: Int): Int

    fun intervalForCps(value: Int): Int {
        val safeCps = value.coerceIn(1, 30)
        if (nativeAvailable) {
            try {
                return intervalForCpsNative(safeCps).coerceIn(34, 1000)
            } catch (_: UnsatisfiedLinkError) {
                // Kotlin fallback keeps the app operational if a native ABI is unavailable.
            }
        }
        return ((1000 + safeCps - 1) / safeCps).coerceIn(34, 1000)
    }
}
