use std::ffi::c_void;

/// Normalize the tap interval in native code. Gesture dispatch remains in Android's
/// AccessibilityService so taps use the platform-supported input API.
#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTimingEngine_normalizeIntervalNative(
    _env: *mut c_void,
    _this: *mut c_void,
    value: i32,
) -> i32 {
    value.clamp(30, 2_000)
}
