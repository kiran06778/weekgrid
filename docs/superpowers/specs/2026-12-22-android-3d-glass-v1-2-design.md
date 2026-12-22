# WeekGrid Gym Android v1.2 — Side-by-Side Package & 3D Glass Visuals Design

## Intent & Why
The phone currently has the Nov 30 CI build of `dev.weekgrid.gym`, which was signed with an ephemeral GitHub Actions debug keystore. Because `release.keystore` differs from that lost debug key, Android rejects in-place updates (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). At the same time, the Android app (`android-gym`) uses a flat solid-black theme (`Theme.kt`) and lacks the WeekGrid web app's signature live 3D 8-week bar scene and glassmorphism (`svelte/src/lib/scene.js`, `svelte/src/app.css`), while the local workspace still holds the stale Nov 23 `WeekGridGym-1.0.apk`.

Shipping **v1.2** under `applicationId = "dev.weekgrid.gym.app"` lets the phone install immediately without conflict (while preserving JSON backup/restore compatibility from the old app) and brings all WeekGrid visuals—3D 8-week bar grid, glass panels, weekday accents, Water Intake horizontal goal lines, and glowing circular timer rings—into one signed APK both on GitHub Releases and locally in `android-gym/`.

## Goals, Non-Goals, and Anti-Goals
- **Goals:**
  - Change `applicationId` to `"dev.weekgrid.gym.app"` (`versionCode = 3`, `versionName = "1.2"`), signed with `release.keystore`.
  - Port `scene.js` to Jetpack Compose: a 7×8 3D perspective bar grid of the last 8 weeks' daily completion (workout sets, cardio, water), slowly orbiting at 30 fps (`15 fps` on `Lite`, static single render on `Off`, paused during active `WorkoutScreen` or `TimerRingOverlay`) and reacting to phone tilt via `SensorManager`.
  - Upgrade `Theme.kt`, `MainActivity.kt`, `TodayScreen.kt`, `TimerRing.kt`, and `SettingsScreen.kt` to translucent rim-lit glass panels, weekday color accents + hero glow, 3D week-strip pillars, glowing circular timer arc halo, `Full / Lite / Off` motion toggle, and `WaterCard` positioned directly above `CardioCard` on `TodayScreen`.
  - Publish `WeekGridGym-1.2.apk` via GitHub Actions and sync the built `WeekGridGym-1.2.apk` into `android-gym/` (removing stale `WeekGridGym-1.0.apk`).
- **Non-goals:** Cloud sync or altering the `AppState` JSON backup format (backups exported from v1.0/v1.1 must restore cleanly into v1.2).
- **Anti-goals:** GPU-heavy `RenderEffect` blur passes or background animation loops running while the user is actively logging sets on `WorkoutScreen`.

## Constraints
- `minSdk = 26`, `targetSdk = 35`, Kotlin + Jetpack Compose BOM `2025.06.01`, zero new Gradle dependencies.
- Local macOS host has Java 8 only (no JDK 17 / Android SDK); unit tests (`LogicTest`) and signed release APK assembly run in GitHub Actions (`.github/workflows/android-apk.yml`).
- New `Settings` fields (`motion: String = "full"`) must sit at the end with defaults so `kotlinx.serialization` restores v1.0/v1.1 JSON files without error.

## Approaches Considered
1. **Native Compose `Canvas` 3D projection + gradient-rim glass surfaces (Chosen):** Direct port of `scene.js` painter's-algorithm 3D bar projection onto a Compose `Canvas` with radial vignette, paired with translucent `rgba(14,14,18,0.64)` glass panels and top-left specular rim gradients. Works on API 26+, requires zero extra dependencies, and matches the Svelte app's visual identity and `Full / Lite / Off` motion tiers.
2. **Android `RenderEffect` / AGSL blur + OpenGL `GLSurfaceView`:** Requires Android 12–13+ for real-time blur/shaders and adds lifecycle/battery overhead during gym timers. Rejected.

## User Decisions & Builder Calls
- **User decided:** Option B (`applicationId = "dev.weekgrid.gym.app"`) for conflict-free side-by-side install, plus bringing all visuals (3D scene + glass look, Water Intake 3 horizontal goal lines, and circular timer visuals) into the APK.
- **Builder calls:**
  - Daily 3D bar height blends workout set progress, cardio status, and water goal progress for logged days up to today (`-1f` resting stub height for unlogged/future days, matching `scene.js`).
  - Use `Sensor.TYPE_ACCELEROMETER` (universally present and low-power, wrapped in `runCatching`) smoothed with exponential damping for subtle 3D grid tilt.
  - Place `WaterCard` right below the workout card (above `CardioCard`) on `TodayScreen` so the 3 horizontal goal lines are higher on screen.
