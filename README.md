# LiveTap — Pixel Edition 1.5.0

## Global tapping
- LiveTap no consulta el paquete que está al frente ni exige que TikTok esté abierto.
- Una sesión iniciada envía los gestos al punto TAP guardado en cualquier app visible.
- La sesión sigue funcionando al cambiar de app; usa PAUSA o DETENER antes de tocar el teléfono con normalidad.
- El marcador pasa a ser no táctil durante la sesión para que el gesto atraviese la superposición. El panel flotante permanece visible como control de seguridad.
- La configuración de Accesibilidad no solicita acceso al contenido de las ventanas.

## Rust tap engine
The Rust library now owns:
- CPS validation and millisecond interval calculation.
- Session timing and the next-deadline scheduler.
- Adaptive CPS controller, with a 20 CPS ceiling in adaptive mode.
- Attempt/accepted/completed/cancelled/rejected counters.
- Rolling effective CPS, callback duration, average completion gap and current silence since the last completion.

Kotlin is retained as the thin Android integration layer for APIs that must be called from the Android framework: AccessibilityService, dispatchGesture(), overlay windows, permissions and native UI. The interface is intentionally native Android; the tap engine and its timing/metrics decisions run in Rust through JNI.

## Pixel-art interface
- Colorful arcade palette: midnight violet, cyan, magenta, amber, orange and green.
- Stepped pixel edges, hard shadows, monospace display type and square action controls.
- Compact 118 dp floating dock, collapsed by default; quick start/pause, expand, and close.
- Marker uses the same pixel treatment and remains draggable while paused.

## Diagnostics
- Android gesture-completion metrics do not confirm the target app's own processing or visual response.
- The maximum gap includes both the largest adjacent completion gap in the five-second rolling window and ongoing silence since the most recent Android completion.
- These metrics are intended to distinguish pauses in Android gesture callbacks from behavior occurring inside the destination app. They do not bypass or alter destination-app limits.

## Build and validation
GitHub Actions runs Rust unit tests, Kotlin unit tests, builds the native library for ARM64/ARM32/x86_64, builds the APK, verifies package/version and checks that all native libraries are packaged.
A physical test on the user's device is still required; CI cannot validate app-specific visual feedback or destination-app processing.

## Permissions
The user must grant overlay permission and explicitly enable the LiveTap Accessibility Service.
