# WeekGrid Gym (Android)

Native Android app for the gym part of WeekGrid. Kotlin + Jetpack Compose. Everything is stored on the phone (no website, no sync).

- **Today:** the day's workout from your weekly plan, week strip, change the workout for one day, cardio card
- **Logging:** heavy/form rep ranges, form cues, last session and "try X kg" tips, quick pick under the set you're filling
  (weight list 2.5-50 kg plus your own weights, rep buttons 1-10 / 1-15 / 1-20 by target, second buttons for timed holds),
  tapping reps logs the set and starts rest, long-press a set to clear it, extra sets and exercises for the day
- **Rest timer** (1:00 / 1:30 / 2:00, heavy sets at least 2:00) with vibration, **cardio timer** (count up or countdown), packing checklist before marking done
- **History** with exercise search, **Settings** for weekly plan, workout editor, cardio plan, packing list, custom weights, backup and restore

The screen stays on while a workout is open.

## Build

```
./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest    # logic tests + screen tests (Robolectric)
```

Needs JDK 17+ and the Android SDK (Android Studio works too: open this folder).
Release builds are signed with `release.keystore` via `keystore.properties`. Both are kept out of git.
Keep them: an update signed with a different key can't install over the app without uninstalling it, and uninstalling deletes your logs (save a backup first).

Screen tests run Robolectric offline: put `android-all-instrumented-14-robolectric-10818077-i7.jar` from Maven Central in `app/build/robolectric-jars/`.

The starting workouts and cardio plan come from `app/src/main/assets/seed.json`.
