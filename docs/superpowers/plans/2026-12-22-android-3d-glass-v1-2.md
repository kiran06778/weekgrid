# WeekGrid Gym Android v1.2 (Side-by-Side Package & 3D Glass Visuals) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship WeekGrid Gym v1.2 under `dev.weekgrid.gym.app` so it installs cleanly without signature conflict and renders the WeekGrid 3D 8-week bar scene, glassmorphism UI, weekday accents, Water Intake 3-line visuals, and glowing circular timers—verified in CI and synced locally to `android-gym/WeekGridGym-1.2.apk`.

**Architecture:** Pure 8-week scoring, motion-mode normalization, and 3D perspective projection live in `Logic.kt` (unit-tested in `LogicTest.kt`). A self-contained `Scene3d.kt` composable renders the depth-sorted 7×8 3D bar grid with accelerometer tilt and radial vignette behind translucent rim-lit glass panels in `Theme.kt`, while `TodayScreen.kt`, `TimerRing.kt`, `SettingsScreen.kt`, and `MainActivity.kt` adopt weekday accent glows, 3D week-strip pillars, promoted `WaterCard` placement, glowing timer arcs, and a `Full / Lite / Off` motion selector.

**Tech Stack:** Kotlin, Jetpack Compose (`Canvas`, `Brush`, Material 3), `kotlinx.serialization`, Android `SensorManager`, Gradle / GitHub Actions (`android-apk.yml`).

**Spec:** `docs/superpowers/specs/2026-12-22-android-3d-glass-v1-2-design.md`

## Global Constraints

- `applicationId = "dev.weekgrid.gym.app"`, `minSdk = 26`, `targetSdk = 35`, `versionCode = 3`, `versionName = "1.2"`.
- Zero new Gradle dependencies; preserve `AppState` JSON backwards compatibility so v1.0/v1.1 backups restore cleanly.
- Local macOS host lacks JDK 17 / Android SDK; `.github/workflows/android-apk.yml` executes `./gradlew testDebugUnitTest --tests dev.weekgrid.gym.LogicTest assembleRelease` and signs with `release.keystore`.

## Review Focus

- Restoring a v1.0/v1.1 backup JSON that lacks `Settings.motion` or `DayLog.water` must deserialize cleanly with `motion = "full"` and `water = emptyList()`.
- Brand-new install with `logs = emptyMap()` must produce 56 resting 3D cells (`score = -1f`) without `NoSuchElementException` or division by zero.
- Devices (or Robolectric tests) with `SensorManager == null` or no accelerometer must render `SceneBackground` with zero tilt and no crash.
- 3D perspective projection (`projectScenePoint`) must clamp `9f + z2` away from `0f` so extreme tilt/pitch inputs never produce `NaN` or `Infinity`.
- Arbitrary/corrupted `Settings.motion` strings must normalize to `"full"` via `normMotion(s)`.

---

### Task 1: Package ID v1.2, Motion Setting, and Pure 3D Scene Scoring & Projection Logic

**Files:**
- Modify: `android-gym/app/build.gradle.kts:14-20`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/Notifications.kt:32-38`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/Model.kt:49-62`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/Logic.kt:12-20,205`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/Store.kt:385-386`
- Test: `android-gym/app/src/test/java/dev/weekgrid/gym/LogicTest.kt`

**Interfaces:**
- Produces:
  - `const val MOTION_FULL = "full"`, `const val MOTION_LITE = "lite"`, `const val MOTION_OFF = "off"`, `val MOTION_LEVELS = listOf(MOTION_FULL, MOTION_LITE, MOTION_OFF)`
  - `fun normMotion(raw: String?): String`
  - `Settings.motion: String = MOTION_FULL`
  - `Store.setMotion(level: String)`
  - `data class SceneCell(val date: String, val col: Int, val row: Int, val score: Float)`
  - `data class Pt3(val x: Float, val y: Float, val z: Float)`
  - `fun daySceneScore(st: AppState, date: LocalDate, today: LocalDate): Float`
  - `fun buildSceneCells(st: AppState, today: LocalDate): List<SceneCell>`
  - `fun projectScenePoint(x: Float, y: Float, z: Float, width: Float, height: Float, yaw: Float, pitch: Float): Pt3`

- [ ] **Step 1: Add unit tests in `android-gym/app/src/test/java/dev/weekgrid/gym/LogicTest.kt` covering Review Focus & 3D scene math**

```kotlin
    @Test fun sceneCellsAndScoresHandleEmptyAndLoggedHistory() {
        val today = LocalDate.of(2026, 12, 22) // Tuesday
        val emptyCells = buildSceneCells(AppState(), today)
        assertEquals(56, emptyCells.size)
        assertTrue(emptyCells.all { it.score == -1f })

        val mon = "2026-12-21"
        val tue = "2026-12-22"
        val wedFuture = "2026-12-23"
        val w = Workout("push", "Push A", listOf(bench))
        val st = AppState(
            workouts = listOf(w),
            schedule = mapOf("mon" to "push", "tue" to "push"),
            logs = mapOf(
                mon to DayLog(gym = mapOf("flat barbell bench" to List(4) { SetLog("40", "8") }), done = true),
                tue to DayLog(water = listOf(WaterLog(1500, 1000L, WATER_REGULAR))),
                wedFuture to DayLog(done = true),
            ),
            settings = Settings(waterGoal = 3000),
        )
        val cells = buildSceneCells(st, today)
        assertEquals(1f, cells.first { it.date == mon }.score, 0.001f)
        val tueScore = cells.first { it.date == tue }.score
        assertTrue(tueScore in 0.2f..0.6f)
        assertEquals(-1f, cells.first { it.date == wedFuture }.score, 0.001f)
    }

    @Test fun projectScenePointAndMotionNormalizerStayFiniteAndBackwardsCompatible() {
        assertEquals(MOTION_FULL, normMotion(null))
        assertEquals(MOTION_FULL, normMotion("unknown"))
        assertEquals(MOTION_LITE, normMotion("LITE"))
        assertEquals(MOTION_OFF, normMotion("off"))

        val p = projectScenePoint(3f, 2f, 4f, width = 1080f, height = 2400f, yaw = -0.62f, pitch = 0.78f)
        assertTrue(p.x.isFinite() && p.y.isFinite() && p.z.isFinite())

        val extreme = projectScenePoint(0f, -50f, -50f, width = 1080f, height = 2400f, yaw = 1.2f, pitch = 1.4f)
        assertTrue(extreme.x.isFinite() && extreme.y.isFinite() && extreme.z.isFinite())

        val legacyJson = """{"workouts":[],"schedule":{},"logs":{"2026-12-01":{"done":true}},"settings":{"rest":90}}"""
        val restored = json.decodeFromString(AppState.serializer(), legacyJson)
        assertEquals(MOTION_FULL, restored.settings.motion)
        assertTrue(restored.logs["2026-12-01"]!!.water.isEmpty())
    }
```

- [ ] **Step 2: Update `applicationId`, version, notification action constants, `Settings.motion`, `Store.setMotion`, and pure scene functions**

  - In `android-gym/app/build.gradle.kts`: set `applicationId = "dev.weekgrid.gym.app"`, `versionCode = 3`, `versionName = "1.2"`.
  - In `android-gym/app/src/main/java/dev/weekgrid/gym/Notifications.kt`: update `ACTION_*` constants to `"dev.weekgrid.gym.app.ACTION_..."`.
  - In `android-gym/app/src/main/java/dev/weekgrid/gym/Model.kt`: append `val motion: String = "full"` to `Settings`.
  - In `android-gym/app/src/main/java/dev/weekgrid/gym/Logic.kt`: implement `MOTION_*`, `normMotion`, `SceneCell`, `Pt3`, `daySceneScore`, `buildSceneCells`, and `projectScenePoint` (porting `scene.js` with `W = 7`, `H = 8`, `GAP = 1.25f`, clamping `9f + z2` to `>= 0.5f`; `daySceneScore` returns `-1f` when `date > today` or before the earliest logged date in `st.logs` that has any set/cardio/water/done, otherwise averages active pillars: planned/logged workout sets, planned/logged cardio, and logged water progress).
  - In `android-gym/app/src/main/java/dev/weekgrid/gym/Store.kt`: add `fun setMotion(level: String) = update { it.copy(settings = it.settings.copy(motion = normMotion(level))) }`.

- [ ] **Step 3: Review diff for Task 1**

Run: `git diff android-gym/app/build.gradle.kts android-gym/app/src/main/java/dev/weekgrid/gym/ android-gym/app/src/test/`
Expected: Clean types, imports (`kotlin.math.cos`, `kotlin.math.sin`, `kotlin.math.min`), and defaults intact.

---

### Task 2: Glassmorphism Theme Tokens & Live 3D 8-Week Scene Composable

**Files:**
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/ui/Theme.kt`
- Create: `android-gym/app/src/main/java/dev/weekgrid/gym/ui/Scene3d.kt`

**Interfaces:**
- Consumes: `MOTION_FULL`, `MOTION_LITE`, `MOTION_OFF`, `normMotion`, `buildSceneCells`, `projectScenePoint`, `Store`
- Produces:
  - `C.glass`, `C.glassSolid`, `C.glassHi`, `C.rim`, `C.dayColors: List<Color>`, `fun dayAccent(d: LocalDate): Color`
  - Glass-styled `Panel(modifier, border, bg, glass = true, pad, content)` in `Theme.kt`
  - `@Composable fun SceneBackground(store: Store, focusDate: LocalDate, paused: Boolean = false)` in `Scene3d.kt`

- [ ] **Step 1: Upgrade `Theme.kt` with WeekGrid weekday palette and translucent rim-lit glass surfaces**

  - Add `C.glass = Color(0xA60E0E13)`, `C.glassSolid = Color(0xDE0E0E13)`, `C.glassHi = Color(0x14FFFFFF)`, `C.rim = Color(0x22FFFFFF)`, and `DAY_COLORS` (`0xFF8FA8E8`, `0xFFB3A4E0`, `0xFF86CFB0`, `0xFFDCC08A`, `0xFFD99AA0`, `0xFF8FC4D6`, `0xFFD6A3C4`) with `fun dayAccent(d: LocalDate): Color = C.dayColors[(d.dayOfWeek.value - 1) % 7]`.
  - Update `Panel(...)` default `border: Color = C.rim`, `bg: Color = C.glass`, painting a subtle top-left `Brush.linearGradient(listOf(C.glassHi, Color.Transparent))` sheen over `bg` inside the rounded `18.dp` clip so the 3D scene shows softly behind panels.

- [ ] **Step 2: Create `android-gym/app/src/main/java/dev/weekgrid/gym/ui/Scene3d.kt`**

  - Implement `@Composable fun SceneBackground(store: Store, focusDate: LocalDate, paused: Boolean = false)`:
    - Reads `motion = normMotion(store.state.settings.motion)` and `cells = remember(store.state, LocalDate.now()) { buildSceneCells(store.state, LocalDate.now()) }`.
    - Registers `Sensor.TYPE_ACCELEROMETER` via `DisposableEffect(paused, motion)` when `!paused && motion == MOTION_FULL` (wrapped in `runCatching`, smoothed into `tiltX`/`tiltY` in `-0.5f..0.5f`).
    - Runs frame clock via `withFrameNanos` (`30 fps` in `MOTION_FULL`, `15 fps` in `MOTION_LITE`, no loop in `MOTION_OFF` or `paused`).
    - Draws the depth-sorted 7×8 3D prisms (2 camera-facing side faces shaded `0.42f` / `0.60f` + top face `1.0f` in each column's `C.dayColors[col]`, resting grey `Color(0xFF3C3C44)` when `score < 0f`, bright rim stroke on `score >= 0.7f`, `today`, or `focusDate`), followed by a radial dark vignette overlay (`Color.Transparent` center to `Color(0xCC000000)` / `Color.Black` edges) so text stays high-contrast.

- [ ] **Step 3: Review `Theme.kt` and `Scene3d.kt` imports and call signatures**

Run: `git status -s android-gym/`
Expected: `Theme.kt` modified (`Panel` callers remain source-compatible via default parameters) and `Scene3d.kt` created.

---

### Task 3: Wire 3D Glass Visuals Across MainActivity, TodayScreen, TimerRing, and SettingsScreen

**Files:**
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/MainActivity.kt:117-157`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/ui/TodayScreen.kt:65-177`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/ui/TimerRing.kt:300-326`
- Modify: `android-gym/app/src/main/java/dev/weekgrid/gym/ui/SettingsScreen.kt:90-125,255-265`

**Interfaces:**
- Consumes: `SceneBackground`, `dayAccent`, `daySceneScore`, `C.glass`, `C.glassSolid`, `C.rim`, `MOTION_LEVELS`, `normMotion`, `Store.setMotion`

- [ ] **Step 1: Mount `SceneBackground` and frosted glass tab bar in `MainActivity.kt`**

  - Inside `Root(store)` outer `Box(Modifier.fillMaxSize().background(C.bg))`, render `SceneBackground(store, focusDate = (top as? Screen.Log)?.date ?: LocalDate.now(), paused = top is Screen.Log || store.dialOpen)` behind the padded `Column`.
  - Style the bottom tab bar container with `C.glass` + `C.rim` border and highlight the selected tab with `C.raise2.copy(alpha = 0.85f)` and its tab accent color (`C.mint` Today, `C.sky` History, `C.dayColors[6]` Settings).

- [ ] **Step 2: Add weekday hero glow, 3D week-strip pillars, and promote `WaterCard` on `TodayScreen.kt`**

  - Tint the selected day's hero header with a soft radial accent glow (`dayAccent(sel).copy(alpha = 0.22f)`) and render the weekday/title with crisp accent pill badge.
  - Upgrade `WeekStrip` day tiles to 3D glass pillars (`64.dp` tall, `C.glass` fill, bottom progress fill bar in `dayAccent(d)` scaled by `daySceneScore(store.state, d, today).coerceAtLeast(0f)`, selected tile lifted `-3.dp` with `dayAccent(d)` border).
  - Place `WaterCard(store, d)` immediately after the workout panel (above `CardioCard`) so the 3 horizontal water goal lines are visible right below the workout card.

- [ ] **Step 3: Add glowing neon halo to `TimerRing.kt` and motion selector + v1.2 label to `SettingsScreen.kt`**

  - In `TimerRing.kt` `Canvas`: draw an outer glow `Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round)` at `s.accent.copy(alpha = 0.22f)` behind the `15.dp` main countdown arc when `normMotion(st.settings.motion) != MOTION_OFF`.
  - In `SettingsScreen.kt`: add a **3D scene & motion** panel with `Full`, `Lite`, `Off` chips calling `store.setMotion(...)`, and update the footer version text to `"WeekGrid Gym 1.2"`.

- [ ] **Step 4: Commit all Android v1.2 source & test changes**

```bash
git add docs/superpowers/ android-gym/app/
git commit -m "Android v1.2: new package id and 3D glass week scene visuals"
```

---

### Task 4: CI Verification, GitHub Release Publish, and Local APK Sync & Audit

**Files:**
- Remove: `android-gym/WeekGridGym-1.0.apk`
- Create (untracked, gitignored): `android-gym/WeekGridGym-1.2.apk`

- [ ] **Step 1: Push to `main` and watch `Build Android APK` GitHub Actions run**

Run: `git push origin main` then `gh run list --workflow=android-apk.yml --limit 3` and `gh run watch <run-id> --exit-status`
Expected: `LogicTest` and `assembleRelease` pass; `WeekGridGym-1.2.apk` and `WeekGridGym.apk` upload to `android-latest` release.

- [ ] **Step 2: Download `WeekGridGym-1.2.apk` into `android-gym/` and remove stale `WeekGridGym-1.0.apk`**

Run:
```bash
curl -sSL -o android-gym/WeekGridGym-1.2.apk https://github.com/kiran06778/weekgrid/releases/download/android-latest/WeekGridGym-1.2.apk
rm -f android-gym/WeekGridGym-1.0.apk
```

- [ ] **Step 3: Audit `android-gym/WeekGridGym-1.2.apk` binary contents**

Verify via Python inspection of `android-gym/WeekGridGym-1.2.apk`:
- `AndroidManifest.xml` contains package `"dev.weekgrid.gym.app"` and version `"1.2"`.
- `classes.dex` contains `"WeekGrid Gym 1.2"`, `"3D scene & motion"`, `"Water intake"`, `"Daily total"`, `"Gym session"`, and `"Skip rest"`.
- APK Signing Block v2 SHA-256 certificate matches `990afcd2f501aa4488a39373d212a41487f4601be818772fb8892a137f0c2701`.
