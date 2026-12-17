/// Return a conservative nominal period in milliseconds for a requested taps-per-second rate.
/// Rounding upward avoids scheduling faster than the selected CPS value.
pub fn interval_for_cps(cps: i32) -> i32 {
    let safe_cps = cps.clamp(1, 30);
    (1000 + safe_cps - 1) / safe_cps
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
    fn cps_is_clamped_and_rounded_up_to_milliseconds() {
        assert_eq!(interval_for_cps(0), 1000);
        assert_eq!(interval_for_cps(1), 1000);
        assert_eq!(interval_for_cps(10), 100);
        assert_eq!(interval_for_cps(17), 59);
        assert_eq!(interval_for_cps(30), 34);
        assert_eq!(interval_for_cps(90), 34);
    }
}
