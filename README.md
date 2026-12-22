# LiveTap TikTok

## 1.4.0 — visual redesign and adaptive CPS
- Main screen and floating panel use a unified dark interface with clearer status, speed, controls and permission sections.
- The floating panel now includes the adaptive-mode toggle so it can be changed without leaving TikTok.
- Adaptive mode starts at up to 8 CPS, evaluates Android gesture callbacks in 5-second windows and increases by 1 CPS after each healthy window.
- Adaptive mode has a hard ceiling of 20 CPS, based on the user's reported loss of continuous visual recognition above that level. Manual mode keeps the selected 1–30 CPS setting and displays a warning above 20 CPS.
- The controller reduces speed after repeated callback failures or high callback latency. This is a conservative response to Android gesture performance, not a method for bypassing app-side limits.
- The controller cannot detect whether TikTok counted a like or minigame point. Android callback completion and TikTok-side registration remain separate measurements.

## Gesture and timing behavior
- The gesture loop remains strictly sequential: no new dispatchGesture() call starts until the prior callback completes or cancels.
- Target coordinates, marker positioning, gesture path and gesture-duration formula are preserved.
- Android metrics remain split into attempts, accepted dispatches, completed callbacks, cancelled callbacks and immediate rejections.
- Effective CPS is computed from completed callbacks in a rolling 5-second window. Callback latency is measured from dispatch request to Android callback.
- Completion percentage is completed callbacks divided by all dispatch attempts; rejected dispatches are included in the denominator.

## 1.2.2 foreground detection
- On Start/Resume, inspect rootInActiveWindow and compare only its package name against the TikTok package allowlist.
- Refresh on window-state, windows-changed, and window-content-changed events. Event bursts are debounced.
- While a session is RUNNING but TikTok is not yet resolved, retry the active-root package check every 500 ms.
- When TikTok leaves foreground, scheduled dispatch stops. When TikTok returns, the existing gesture scheduler resumes.
- On AccessibilityService reconnect, restore the persisted session intent, check the current active window and resume only when TikTok is confirmed.
- On service unbind/destroy, mark accessibility unavailable, stop pending work and publish the disconnected state; the persisted RUNNING intent remains available for a subsequent reconnect.
- Manual PAUSE and STOP cancel both tap scheduling and foreground retry.

## Accessibility data
The service reads only the active root's packageName to detect whether TikTok is in the foreground. It does not inspect text, labels, or the view hierarchy.

## Build and validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the Rust library for ARM64/ARM32/x86_64, builds the APK, verifies the package/version and checks that all native libraries are included. CI cannot perform a physical TikTok LIVE test; behavior on the user's device must still be validated.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service.
