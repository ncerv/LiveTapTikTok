# LiveTap TikTok

Android tap utility with a user-positioned target and compact floating controls.

## Changes in 1.2.0
- Narrow vertical floating panel with minimize/expand, close, drag-to-move, start/resume, pause, stop, and CPS controls.
- Panel uses NOT_FOCUSABLE and NOT_TOUCH_MODAL so touches outside its bounds are not consumed by that window.
- The movable target marker becomes NOT_TOUCHABLE while the session is active, allowing its target point to pass through to the app underneath. Pause the session to drag the marker.
- Marker coordinates are persisted from View.getLocationOnScreen(), using the actual screen-space center rather than assuming the status-bar inset or dp offset.
- The panel prevents starting when the marker center lies inside the panel rectangle.
- AccessibilityService records accepted dispatch requests, completed gestures, cancellations and dispatch rejections separately.
- Only one gesture is in flight at a time. The next dispatch is scheduled against the requested interval after the previous callback.
- CPS period rounds upward (17 CPS => 59 ms) so the requested schedule does not intentionally exceed the selected rate.
- The panel and marker are interactive only where they are drawn; the active marker itself passes touches through.

## Important Android limitation
AccessibilityService.dispatchGesture() injects a display gesture and Android may cancel an in-progress physical user gesture when a synthetic gesture is dispatched. Overlay flags can make touches outside the overlay windows pass through, but they cannot guarantee that a person can perform continuous manual touch gestures at the same time as repeated injected gestures. No setting here hides automation or bypasses platform controls.

## What counters mean
- Enviados: dispatchGesture() returned true (Android accepted the request).
- Completados Android: Android invoked GestureResultCallback.onCompleted().
- Cancelados: Android invoked onCancelled().
- Rechazados: dispatchGesture() returned false.
These are not TikTok likes. The app cannot inspect TikTok's server-side like count or assert that the game accepted an event.

## Build / validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the Rust library for ARM64/ARM32/x86_64, builds the APK and verifies its package/version and embedded native libraries. An Android emulator boot test is not run in CI because the hosted runner repeatedly timed out waiting for the emulator's adb port. TikTok LIVE / visual-heart testing requires a real device and a live session and is not claimed by CI.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service. The app does not read screen contents, modify TikTok, or conceal automation.
