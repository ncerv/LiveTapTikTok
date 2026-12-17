package com.ncerv.livetaptiktok

/**
 * Small native timing helper. The Android accessibility service owns gesture dispatch;
 * Rust clamps and normalizes the requested interval at the native boundary.
 */
class RustTimingEngine {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("tapengine")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun normalizeIntervalNative(value: Int): Int

    fun normalizeInterval(value: Int): Int {
        val safeValue = value.coerceIn(30, 2000)
        return if (nativeAvailable) {
            try {
                normalizeIntervalNative(safeValue).coerceIn(30, 2000)
            } catch (_: UnsatisfiedLinkError) {
                safeValue
            }
        } else {
            safeValue
        }
    }
}
