/// Return the nominal period in milliseconds for a supported taps-per-second setting.
/// Android's AccessibilityService still dispatches and measures the actual gestures.
pub fn interval_for_cps(cps: i32) -> i32 {
    1000 / cps.clamp(1, 30)
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTimingEngine_intervalForCpsNative(
    _env: *mut core::ffi::c_void,
    _this: *mut core::ffi::c_void,
    cps: i32,
) -> i32 {
    interval_for_cps(cps)
}

#[cfg(test)]
mod tests {
    use super::interval_for_cps;

    #[test]
    fn cps_is_clamped_and_converted_to_milliseconds() {
        assert_eq!(interval_for_cps(0), 1000);
        assert_eq!(interval_for_cps(1), 1000);
        assert_eq!(interval_for_cps(10), 100);
        assert_eq!(interval_for_cps(30), 33);
        assert_eq!(interval_for_cps(90), 33);
    }
}
