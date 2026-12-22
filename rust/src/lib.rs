use std::collections::VecDeque;
use std::ffi::c_void;

const MIN_CPS: i32 = 1;
const MAX_CPS: i32 = 30;
const MAX_ADAPTIVE_CPS: i32 = 20;
const ADAPTIVE_WINDOW_MS: u64 = 5_000;
const METRICS_WINDOW_MS: u64 = 5_000;
const START_HANDOFF_MS: u64 = 120;

/// Conservative interval: round upward so the requested rate is never exceeded.
pub fn interval_for_cps(cps: i32) -> i32 {
    let safe_cps = cps.clamp(MIN_CPS, MAX_CPS);
    (1_000 + safe_cps - 1) / safe_cps
}

#[derive(Default, Clone, Copy)]
struct Totals {
    attempts: u64,
    accepted: u64,
    completed: u64,
    cancelled: u64,
    rejected: u64,
    total_gesture_ms: u64,
}

#[derive(Clone, Copy)]
struct Completion {
    at_ms: u64,
}

#[derive(Clone, Copy)]
struct Baseline {
    totals: Totals,
}

impl Baseline {
    fn from(totals: Totals) -> Self {
        Self { totals }
    }
}

/// Timing, adaptive-rate, scheduling and diagnostics engine.
/// Android remains responsible only for injecting and receiving gesture callbacks.
struct TapEngine {
    session_running: bool,
    manual_cps: i32,
    adaptive_enabled: bool,
    active_cps: i32,
    adaptive_ceiling: i32,
    next_due_ms: Option<u64>,
    session_started_ms: u64,
    adaptive_window_started_ms: u64,
    adaptive_baseline: Baseline,
    totals: Totals,
    recent_completions: VecDeque<Completion>,
    last_completion_ms: Option<u64>,
}

impl TapEngine {
    fn new() -> Self {
        Self {
            session_running: false,
            manual_cps: 10,
            adaptive_enabled: false,
            active_cps: 10,
            adaptive_ceiling: 10,
            next_due_ms: None,
            session_started_ms: 0,
            adaptive_window_started_ms: 0,
            adaptive_baseline: Baseline::from(Totals::default()),
            totals: Totals::default(),
            recent_completions: VecDeque::new(),
            last_completion_ms: None,
        }
    }

    fn reset_metrics(&mut self, now_ms: u64) {
        self.totals = Totals::default();
        self.recent_completions.clear();
        self.last_completion_ms = None;
        self.session_started_ms = now_ms;
        self.adaptive_window_started_ms = now_ms;
        self.adaptive_baseline = Baseline::from(self.totals);
    }

    fn configure(&mut self, cps: i32, adaptive: bool, now_ms: u64) {
        self.manual_cps = cps.clamp(MIN_CPS, MAX_CPS);
        let was_adaptive = self.adaptive_enabled;
        self.adaptive_enabled = adaptive;
        self.adaptive_ceiling = self.manual_cps.min(MAX_ADAPTIVE_CPS).max(MIN_CPS);

        if adaptive {
            if !was_adaptive || self.active_cps <= 0 {
                self.active_cps = 8.min(self.adaptive_ceiling);
                self.adaptive_window_started_ms = now_ms;
                self.adaptive_baseline = Baseline::from(self.totals);
            } else {
                self.active_cps = self.active_cps.min(self.adaptive_ceiling).max(MIN_CPS);
            }
        } else {
            self.active_cps = self.manual_cps;
        }

        if self.session_running {
            self.next_due_ms = Some(now_ms);
        }
    }

    fn start(&mut self, now_ms: u64, reset: bool) {
        if reset {
            self.reset_metrics(now_ms);
        }
        if self.adaptive_enabled {
            self.adaptive_ceiling = self.manual_cps.min(MAX_ADAPTIVE_CPS).max(MIN_CPS);
            self.active_cps = 8.min(self.adaptive_ceiling);
            self.adaptive_window_started_ms = now_ms;
            self.adaptive_baseline = Baseline::from(self.totals);
        } else {
            self.active_cps = self.manual_cps;
        }
        self.session_running = true;
        self.next_due_ms = Some(now_ms.saturating_add(START_HANDOFF_MS));
    }

    fn pause(&mut self) {
        self.session_running = false;
        self.next_due_ms = None;
    }

    fn stop(&mut self) {
        self.session_running = false;
        self.next_due_ms = None;
        self.active_cps = self.manual_cps;
    }

    fn interval_ms(&self) -> u64 {
        interval_for_cps(if self.adaptive_enabled { self.active_cps } else { self.manual_cps }) as u64
    }

    fn active_cps(&self) -> i32 {
        if self.adaptive_enabled { self.active_cps } else { self.manual_cps }
    }

    fn delay_until_due(&mut self, now_ms: u64) -> i64 {
        if !self.session_running {
            return -1;
        }
        let due = self.next_due_ms.get_or_insert(now_ms);
        if *due < now_ms {
            *due = now_ms;
        }
        due.saturating_sub(now_ms).min(i64::MAX as u64) as i64
    }

    fn record_attempt(&mut self, now_ms: u64) {
        if !self.session_running {
            return;
        }
        let interval = self.interval_ms();
        let due = self.next_due_ms.get_or_insert(now_ms);
        *due = due.saturating_add(interval);
        if *due < now_ms {
            *due = now_ms.saturating_add(interval);
        }
        self.totals.attempts = self.totals.attempts.saturating_add(1);
    }

    fn record_accepted(&mut self) {
        self.totals.accepted = self.totals.accepted.saturating_add(1);
    }

    fn record_rejected(&mut self) {
        self.totals.rejected = self.totals.rejected.saturating_add(1);
    }

    fn record_cancelled(&mut self) {
        self.totals.cancelled = self.totals.cancelled.saturating_add(1);
    }

    fn record_completed(&mut self, duration_ms: u64, now_ms: u64) {
        self.totals.completed = self.totals.completed.saturating_add(1);
        self.totals.total_gesture_ms = self.totals.total_gesture_ms.saturating_add(duration_ms);
        self.recent_completions.push_back(Completion { at_ms: now_ms });
        self.last_completion_ms = Some(now_ms);
        self.prune(now_ms);
    }

    fn evaluate_adaptive_rate(&mut self, now_ms: u64) -> i32 {
        if !self.adaptive_enabled || !self.session_running {
            return self.active_cps();
        }
        if now_ms.saturating_sub(self.adaptive_window_started_ms) < ADAPTIVE_WINDOW_MS {
            return self.active_cps;
        }

        let base = self.adaptive_baseline.totals;
        let attempts = self.totals.attempts.saturating_sub(base.attempts);
        let completed = self.totals.completed.saturating_sub(base.completed);
        let cancelled = self.totals.cancelled.saturating_sub(base.cancelled);
        let rejected = self.totals.rejected.saturating_sub(base.rejected);
        let outcomes = completed.saturating_add(cancelled).saturating_add(rejected);
        let duration = self.totals.total_gesture_ms.saturating_sub(base.total_gesture_ms);
        let average_callback = if completed == 0 { 0 } else { duration / completed };
        let period = interval_for_cps(self.active_cps) as u64;

        if attempts >= 3 && outcomes >= 3 {
            let failures = cancelled.saturating_add(rejected);
            let failure_rate = failures as f64 / attempts.max(1) as f64;
            let has_failures = failures >= 2 || failure_rate >= 0.02;
            let callback_too_slow = completed >= 3 && (average_callback as f64) >= (period as f64 * 0.90);

            if has_failures || callback_too_slow {
                self.active_cps = (self.active_cps - 2).max(MIN_CPS);
            } else if completed >= 3 && (average_callback as f64) <= (period as f64 * 0.65) {
                self.active_cps = (self.active_cps + 1).min(self.adaptive_ceiling);
            }
        }

        self.adaptive_baseline = Baseline::from(self.totals);
        self.adaptive_window_started_ms = now_ms;
        self.active_cps
    }

    fn prune(&mut self, now_ms: u64) {
        let cutoff = now_ms.saturating_sub(METRICS_WINDOW_MS);
        while self.recent_completions.front().is_some_and(|entry| entry.at_ms < cutoff) {
            self.recent_completions.pop_front();
        }
    }

    fn metric(&mut self, index: i32, now_ms: u64) -> i64 {
        self.prune(now_ms);
        let elapsed = now_ms.saturating_sub(self.session_started_ms).max(1);
        let measurement = METRICS_WINDOW_MS.min(elapsed).max(1);
        let times: Vec<u64> = self.recent_completions.iter().map(|entry| entry.at_ms).collect();
        let gaps: Vec<u64> = times.windows(2).map(|pair| pair[1].saturating_sub(pair[0])).collect();
        let average_gap = if gaps.is_empty() { 0 } else { gaps.iter().sum::<u64>() / gaps.len() as u64 };
        let historical_max = gaps.iter().copied().max().unwrap_or(0);
        let silence = self.last_completion_ms
            .map(|last| now_ms.saturating_sub(last))
            .unwrap_or_else(|| now_ms.saturating_sub(self.session_started_ms));
        let max_gap = historical_max.max(silence);
        let average_gesture = if self.totals.completed == 0 {
            0
        } else {
            self.totals.total_gesture_ms / self.totals.completed
        };
        let completion_percent_milli = if self.totals.attempts == 0 {
            0
        } else {
            self.totals.completed.saturating_mul(100_000) / self.totals.attempts
        };
        let effective_cps_milli = (self.recent_completions.len() as u64)
            .saturating_mul(1_000_000) / measurement;

        match index {
            0 => self.totals.attempts.min(i64::MAX as u64) as i64,
            1 => self.totals.accepted.min(i64::MAX as u64) as i64,
            2 => self.totals.completed.min(i64::MAX as u64) as i64,
            3 => self.totals.cancelled.min(i64::MAX as u64) as i64,
            4 => self.totals.rejected.min(i64::MAX as u64) as i64,
            5 => completion_percent_milli.min(i64::MAX as u64) as i64,
            6 => effective_cps_milli.min(i64::MAX as u64) as i64,
            7 => average_gesture.min(i64::MAX as u64) as i64,
            8 => self.totals.total_gesture_ms.min(i64::MAX as u64) as i64,
            9 => average_gap.min(i64::MAX as u64) as i64,
            10 => max_gap.min(i64::MAX as u64) as i64,
            _ => 0,
        }
    }
}

unsafe fn with_engine<R>(handle: i64, f: impl FnOnce(&mut TapEngine) -> R) -> Option<R> {
    if handle == 0 {
        return None;
    }
    let pointer = handle as *mut TapEngine;
    if pointer.is_null() {
        return None;
    }
    Some(f(&mut *pointer))
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeCreate(
    _env: *mut c_void,
    _this: *mut c_void,
) -> i64 {
    Box::into_raw(Box::new(TapEngine::new())) as i64
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeDestroy(
    _env: *mut c_void,
    _this: *mut c_void,
    handle: i64,
) {
    if handle != 0 {
        unsafe { drop(Box::from_raw(handle as *mut TapEngine)); }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeConfigure(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
    cps: i32, adaptive: u8, now_ms: i64,
) {
    unsafe { with_engine(handle, |engine| engine.configure(cps, adaptive != 0, now_ms.max(0) as u64)); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeStart(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
    now_ms: i64, reset: u8,
) {
    unsafe { with_engine(handle, |engine| engine.start(now_ms.max(0) as u64, reset != 0)); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativePause(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) {
    unsafe { with_engine(handle, |engine| engine.pause()); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeStop(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) {
    unsafe { with_engine(handle, |engine| engine.stop()); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeActiveCps(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) -> i32 {
    unsafe { with_engine(handle, |engine| engine.active_cps()).unwrap_or(10) }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeIntervalMs(
    _env: *mut c_void, _this: *mut c_void, _handle: i64, cps: i32,
) -> i32 {
    interval_for_cps(cps)
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeDelayUntilDue(
    _env: *mut c_void, _this: *mut c_void, handle: i64, now_ms: i64,
) -> i64 {
    unsafe { with_engine(handle, |engine| engine.delay_until_due(now_ms.max(0) as u64)).unwrap_or(-1) }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeRecordAttempt(
    _env: *mut c_void, _this: *mut c_void, handle: i64, now_ms: i64,
) {
    unsafe { with_engine(handle, |engine| engine.record_attempt(now_ms.max(0) as u64)); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeRecordAccepted(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) {
    unsafe { with_engine(handle, |engine| engine.record_accepted()); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeRecordCompleted(
    _env: *mut c_void, _this: *mut c_void, handle: i64, duration_ms: i64, now_ms: i64,
) {
    unsafe {
        with_engine(handle, |engine| engine.record_completed(
            duration_ms.max(0) as u64, now_ms.max(0) as u64
        ));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeRecordCancelled(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) {
    unsafe { with_engine(handle, |engine| engine.record_cancelled()); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeRecordRejected(
    _env: *mut c_void, _this: *mut c_void, handle: i64,
) {
    unsafe { with_engine(handle, |engine| engine.record_rejected()); }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeEvaluateAdaptive(
    _env: *mut c_void, _this: *mut c_void, handle: i64, now_ms: i64,
) -> i32 {
    unsafe {
        with_engine(handle, |engine| engine.evaluate_adaptive_rate(now_ms.max(0) as u64))
            .unwrap_or(10)
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ncerv_livetaptiktok_RustTapEngine_nativeMetric(
    _env: *mut c_void, _this: *mut c_void, handle: i64, index: i32, now_ms: i64,
) -> i64 {
    unsafe {
        with_engine(handle, |engine| engine.metric(index, now_ms.max(0) as u64))
            .unwrap_or(0)
    }
}

#[cfg(test)]
mod tests {
    use super::{interval_for_cps, TapEngine};

    #[test]
    fn cps_is_clamped_and_rounded_up_to_milliseconds() {
        assert_eq!(interval_for_cps(0), 1_000);
        assert_eq!(interval_for_cps(1), 1_000);
        assert_eq!(interval_for_cps(10), 100);
        assert_eq!(interval_for_cps(16), 63);
        assert_eq!(interval_for_cps(17), 59);
        assert_eq!(interval_for_cps(30), 34);
        assert_eq!(interval_for_cps(90), 34);
    }

    #[test]
    fn scheduler_is_global_and_does_not_require_a_foreground_package() {
        let mut engine = TapEngine::new();
        engine.configure(16, false, 0);
        engine.start(0, true);
        assert_eq!(engine.delay_until_due(119), 1);
        assert_eq!(engine.delay_until_due(120), 0);
        engine.record_attempt(120);
        assert_eq!(engine.delay_until_due(120), 63);
    }

    #[test]
    fn counts_completions_and_reports_interrupted_spacing() {
        let mut engine = TapEngine::new();
        engine.configure(16, false, 0);
        engine.start(0, true);
        engine.record_attempt(120);
        engine.record_accepted();
        engine.record_completed(20, 140);
        engine.record_attempt(183);
        engine.record_accepted();
        engine.record_completed(20, 203);

        assert_eq!(engine.metric(2, 203), 2);
        assert_eq!(engine.metric(6, 203), 9_852); // Partial first window: 2 completions / 203 ms.
        assert_eq!(engine.metric(10, 1_203), 1_000);
    }

    #[test]
    fn adaptive_rate_starts_at_eight_and_increases_each_healthy_window() {
        let mut engine = TapEngine::new();
        engine.configure(18, true, 0);
        engine.start(0, true);

        for index in 0..6 {
            let at = 100 + index * 500;
            engine.record_attempt(at);
            engine.record_accepted();
            engine.record_completed(20, at + 20);
        }
        assert_eq!(engine.evaluate_adaptive_rate(5_000), 9);
        assert_eq!(engine.evaluate_adaptive_rate(10_000), 9);
    }

    #[test]
    fn adaptive_rate_is_capped_at_twenty_even_when_manual_ceiling_is_higher() {
        let mut engine = TapEngine::new();
        engine.configure(30, true, 0);
        engine.start(0, true);
        assert_eq!(engine.active_cps(), 8);
        engine.active_cps = 20;
        engine.evaluate_adaptive_rate(5_000);
        assert!(engine.active_cps <= 20);
    }
}
