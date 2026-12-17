# LiveTap TikTok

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
These are not TikTok like confirmations.

## Build and validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the Rust library for ARM64/ARM32/x86_64, builds the APK, verifies the package/version and checks that all native libraries are included. A physical TikTok LIVE test is not performed by CI and must be verified on a real device.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service.
