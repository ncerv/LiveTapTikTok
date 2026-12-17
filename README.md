# LiveTap TikTok

LiveTap is an Android tap utility with a user-positioned target marker and visible floating controls.

## Functionality
- Settings screen with overlay/accessibility permission status.
- CPS selector from 1 to 30, persisted between app launches.
- Independent movable target marker; its screen coordinates are saved.
- Floating start/pause/resume/stop controls and CPS +/- controls.
- Accessibility gestures are generated only while a TikTok package is the active window.
- The next gesture is scheduled after Android reports the previous gesture completed or cancelled; overlapping gestures are not queued.
- Separate counters for gestures completed, cancelled and rejected by the Android dispatcher.
- Visible special-use foreground service keeps the user-started floating controls available.
- Rust computes the nominal interval. Kotlin/Android AccessibilityService sends and measures gestures.

## Build and verification
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the native Rust library for Android ABIs, builds the APK, checks the package/version metadata and runs an emulator installation/overlay smoke test.

A successful emulator smoke test does not prove a tap is accepted or counted by TikTok's game server. That must be tested in the target app on a physical device.

## Permissions
The application requires the user to grant overlay permission and explicitly enable the LiveTap Accessibility Service. It does not read screen contents and does not conceal automation or bypass TikTok's controls.
