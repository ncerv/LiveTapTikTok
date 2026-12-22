# LiveTap TikTok

## 1.4.1 — foreground stability, diagnostics and compact premium UI
- Restored event-driven foreground detection using Android window-state/window-change package events, matching the 1.2.2 behavior that was previously working for the user.
- Restored the 1.2.2 foreground flow: Android window-state, windows-changed and window-content-changed events are coalesced into active-root package checks; while TikTok is not resolved, the service retries every 500 ms.
- Removed the window-content-changed event subscription to reduce noisy accessibility events.
- The service now publishes one UI state update after the gesture callback instead of one after dispatch acceptance and another after completion.
- Added rolling callback spacing measurements: average interval and maximum interval between Android gesture-completion callbacks in the last five seconds. These show whether pauses occur in Android's dispatch pipeline.
- Replaced the main screen with a restrained graphite/ivory interface, monospaced timing values, thin dividers and a single acid-green action accent. Removed the previous gradients, glow and decorative pills.
- Replaced the floating card with a compact 118 dp dock, collapsed by default. A small run/pause control stays available in the dock; the expanded panel contains CPS, adaptive mode, pause/stop and callback diagnostics.
- Preserved the sequential GestureDescription dispatch path, target marker coordinates and gesture duration formula.
- Adaptive mode starts at up to 8 CPS, increases by one CPS per healthy five-second window and remains limited to 20 CPS. Manual mode continues to allow 1–30 CPS.

## Gesture diagnostics
- Attempts, Android-accepted requests, completed callbacks, cancellations and immediate rejections are tracked separately.
- Effective CPS is based on completed callbacks in a rolling five-second window.
- Average callback duration measures elapsed time from dispatch request to Android callback.
- Average/max completion gap measures spacing between adjacent completed gestures in the same rolling window. A large maximum gap indicates that Android-side completions themselves paused.
- These measurements do not confirm that TikTok counted a like or minigame point.

## Background behavior
The service reads only the active accessibility root's package name during foreground checks. It does not inspect view text, labels or TikTok content.

## Build and validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the Rust library for ARM64/ARM32/x86_64, builds the APK, verifies the package/version and checks all native libraries. CI cannot perform a physical TikTok LIVE test; the new callback-gap diagnostics are intended to separate Android scheduling pauses from TikTok-side visual/like handling on a real device.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service.
