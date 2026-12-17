# LiveTap TikTok

## 1.3.0 gesture performance and adaptive CPS
- The gesture loop remains strictly sequential: no new dispatchGesture() call is started until the prior callback completes or cancels.
- Android metrics are split into attempts, accepted dispatches, completed callbacks, cancelled callbacks and immediate rejections.
- Effective CPS is computed from completed callbacks in a rolling 5-second window; average gesture latency is measured from dispatch request to Android callback.
- Completion percentage is completed callbacks divided by all dispatch attempts, so immediate dispatch rejections are reflected. None of these counters represent TikTok likes.
- Manual CPS remains unchanged when adaptive mode is off. When enabled, the selected manual CPS is the ceiling; the controller starts at up to 5 CPS, rises by one after two healthy windows, and backs off by two after cancellations, rejections, or high callback latency.
- Adaptive measurements and thresholds are conservative heuristics. They must be evaluated on a physical device because Android load, accessibility callback latency and app lifecycle vary by device.


Android tap utility with a user-positioned target and compact floating controls.

## 1.2.2 foreground detection changes
- On Start/Resume, immediately inspect rootInActiveWindow and compare only its package name against the TikTok package allowlist.
- Also refresh on window-state, windows-changed, and window-content-changed events. Event bursts are debounced.
- While a session is RUNNING but TikTok is not yet resolved, retry the active-root package check every 500 ms.
- When TikTok leaves foreground, scheduled dispatch stops. When TikTok returns, the existing gesture scheduler resumes.
- On AccessibilityService reconnect, restore the persisted session intent, check the current active window and resume only when TikTok is confirmed.
- On service unbind/destroy, mark accessibility unavailable, stop pending work and publish the disconnected state; the persisted RUNNING intent remains available for a subsequent reconnect.
- Manual PAUSE and STOP cancel both tap scheduling and foreground retry.
- The gesture path, duration, CPS period calculation, target coordinates and dispatchGesture callback logic are unchanged.

## Accessibility data
The service now needs Android's retrieve-window-content capability to access rootInActiveWindow. It reads only the active root's packageName; it does not inspect text, labels, or the view hierarchy. This makes immediate foreground identification possible when the service is enabled after the user has already opened TikTok.

## Counters
- Enviados: dispatchGesture() returned true.
- Completados Android: Android invoked onCompleted().
- Cancelados: Android invoked onCancelled().
- Rechazados: dispatchGesture() returned false.
These are not TikTok like confirmations. (retained for 1.2.2 stats semantics)

## Build and validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the Rust library for ARM64/ARM32/x86_64, builds the APK, verifies the package/version and checks that all native libraries are included. A physical TikTok LIVE test is not performed by CI and must be verified on a real device.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service.
