# LiveTap TikTok

Android autoclicker prototype for TikTok LIVE mini-games.

## Features
- Movable floating target marker.
- Stores marker coordinates between launches.
- Accessibility-based tap dispatch, no root required.
- TikTok foreground detection to pause taps outside TikTok.
- Configurable timing engine interface with Rust JNI implementation source and Kotlin fallback.
- GitHub Actions builds a debug APK on each push.

## Build
Open with Android Studio or run `gradle assembleDebug`.

The current initial prototype uses a fixed 60 ms interval. A settings screen for adjusting tap rate and more robust multi-version TikTok package detection remain future work.

## Permissions
Enable "Display over other apps" and the app's Accessibility Service in Android Settings. Android may restrict overlays or accessibility behavior depending on OS version and app policy.
