<p align="center">
  <img src=".github/assets/ironlog-hero.svg" width="100%" alt="IronLog">
</p>

<p align="center">
  <a href="https://github.com/Yannam-Builds/Ironlog/actions/workflows/android.yml"><img src="https://github.com/Yannam-Builds/Ironlog/actions/workflows/android.yml/badge.svg" alt="Android CI"></a>
  <a href="https://github.com/Yannam-Builds/Ironlog/actions/workflows/web-pages.yml"><img src="https://github.com/Yannam-Builds/Ironlog/actions/workflows/web-pages.yml/badge.svg" alt="IronLog Web"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-3C8D72" alt="License"></a>
  <a href="https://github.com/Yannam-Builds/Ironlog/releases"><img src="https://img.shields.io/github/downloads/Yannam-Builds/Ironlog/total?label=downloads&amp;color=3C8D72" alt="Total release downloads"></a>
</p>

<p align="center">
  <strong>Log your lifts, runs and rides in one place.</strong><br>
  See your last set, replay a route and check which muscles are ready to train.
</p>

<p align="center">
  <a href="https://github.com/Yannam-Builds/Ironlog/releases/tag/v0.1.0-alpha.21"><strong>Download the Android alpha</strong></a>
  &nbsp; · &nbsp; <a href="https://yannam-builds.github.io/Ironlog/app/">Web app</a>
  &nbsp; · &nbsp; <a href="#changes-since-alpha-17">What's new</a>
  &nbsp; · &nbsp; <a href="#screenshots">Screenshots</a>
  &nbsp; · &nbsp; <a href="#features">Features</a>
  &nbsp; · &nbsp; <a href="#build">Build</a>
</p>

## Changes since alpha 17

[**Android 0.1.0-alpha.21 · code 59**](https://github.com/Yannam-Builds/Ironlog/releases/tag/v0.1.0-alpha.21) brings back interrupted GPS sessions and fixes exercise swaps that could leave the wrong tracking fields on screen. Home now has a rotatable 3D muscle map alongside the front and back views.

**Updating from code 55?** Export a backup first, then install the signed APK over your existing app. If you use cloud coaching, confirm your provider address and re-enter your key under Settings → Intelligence → Cloud AI. [Installation guide](docs/android-alpha.md) · [Android source for this release](https://github.com/Yannam-Builds/Ironlog/tree/v0.1.0-alpha.21/app)

<details>
<summary><strong>Strength training, exercise swaps and timers</strong></summary>

- Swapping exercises switches the input fields, previous sets, warm-ups and rest defaults to the replacement. Old drafts clear. Swapping Bench Press for Plank now gives you one seconds field.
- Completed sets stay with the exercise you logged. Add a new row for the remaining work. Duplicate and reordered plan slots keep their identities, and IronLog rejects swaps against stale or finished sessions.
- A session-only swap leaves the plan alone. Choosing **Session + plan** saves both changes together.
- Weighted machines such as Ab Crunch Machine accept an external load. History and shared text show timed sets in seconds. Deleting a set updates volume and removes stale rest labels without resetting the remaining time.
- Discarding a workout now asks for confirmation. Home waits for the current session to load before offering another one.
- When a recovered workout has sets but no running timer, the next successful set or queued warm-up starts the timer and updates the notification.
- Workout summaries wrap on small screens. Rating controls have larger touch targets. Plate equivalents, loading feedback and timer guidance are clearer.

</details>

<details>
<summary><strong>GPS recording, route playback and imports</strong></summary>

- If Android stops IronLog, choose **Home → Return to activity → Enable GPS / retry**. Resume or finish the saved activity. Recording, paused and auto-paused sessions keep their earlier points. The clock excludes the interruption, and the map leaves a gap.
- Back during GPS startup cancels the pending recording. Old notification actions cannot discard a new activity. Replacing a backup protects an interrupted session.
- The map and voice cues share new GPS samples instead of rereading the full route every second. Zoomed-out maps draw fewer points while preserving segment endpoints. Splits, replay, exports and statistics use the full recording.
- Import or export timestamped runs, rides and walks in FIT format. Endpoint privacy controls apply to FIT exports. Keep a full IronLog backup to retain original GPS precision.
- Merging mile records keeps the fastest positive time. Indoor cardio labels use the correct separator.

</details>

<details>
<summary><strong>Backup, restore and privacy</strong></summary>

- Portable `.ironlog` backups store GPS points in lossless binary blocks. Existing V1 and V2 routes and JSON backups remain supported. Automatic backups can reuse unchanged route blocks, and each backup stands on its own.
- Restore all data or merge just cardio and GPS or just the remaining training data. You can keep existing activities when identifiers conflict.
- Backup Center shows restore progress in the background. Interrupted work can resume from saved batches. Cancellation and failed validation protect the existing database, and a completed job cannot apply the same changes twice.
- The local picker shows backups beyond the first eight. Choosing a different file invalidates the old preview. Restore uses the exact contents you reviewed.
- Automatic backups follow the restored switch at startup and after restore. A disabled worker checks again before writing or rotating files.
- Clearing progress photos explains which recovery copies remain. You can remove those separately while keeping the rest of the checkpoint.
- Restoring settings cannot redirect an existing cloud key to another provider. Keys are tied to the confirmed server address, and switching providers clears unfinished key entries.

</details>

<details>
<summary><strong>Muscle recovery, Home, widgets and setup</strong></summary>

- Switch between **Anatomy** and **Recovery**, then expand the map to rotate, zoom or select from 50 named regions. Pain markings remain visible. Shared estimates identify their muscle group, and regions without separate scores stay unscored.
- The 3D view has softer lighting, more defined muscles and smoother edges. Picking follows the visible surface as you rotate. The 2D views remain available if 3D cannot load.
- Home and the workout widget use the same cardio history, calibration and pain flags. Automatic multi-day suggestions wait for training history to load.
- Home calculates recovery in the background and caches static muscle drawings. In our Android 15 emulator test, Home’s 95th-percentile frame time fell from 32 to 26 ms between codes 58 and 59. The first scroll still had occasional slower frames.
- Weekly stats respect kg or lb and use singular labels for one set or session. On smaller screens the onboarding schedule fits into two rows. A two-day starter plan is ranked and saved using the same two sessions.
- Updated widget previews, map gestures, camera spacing, haptic fallbacks, large-text controls and system window insets. The compact recording test now uses the real dashboard at twice the normal text size.
- Fixed database read cleanup on the wrong thread in plan loading and test fixtures. Removed unused libraries, updated Android dependencies and reduced lint warnings from 210 to just dependency-version notices.

</details>

## Screenshots

These are screens from Android 0.1.0-alpha.21 with demo training data. **Alex** is made up, and the runs are simulated.

[<img src=".github/assets/screens/alpha21-overview.webp" width="100%" alt="Eight IronLog Android screens showing Home, set logging, the 3D muscle map, workout history, a saved GPS route, 3D replay, exercise progress and a run share card">](docs/android-alpha.md)

| Home | Plans | Logging a workout |
| :---: | :---: | :---: |
| <img src=".github/assets/screens/alpha21-home.webp" width="230" alt="Home with today's Push workout, its recovery estimate and cardio shortcuts"> | <img src=".github/assets/screens/alpha21-plans.webp" width="230" alt="Plans tab with the Four-Day Strength program and its four training days"> | <img src=".github/assets/screens/alpha21-workout.webp" width="230" alt="Workout screen with a logged bench press set, warm-up controls and the rest timer"> |
| Today's workout is picked from your plan and recovery. | Switch programs or start any day. | Previous sets and warm-ups sit next to the logger. |

| 3D muscle map | History | Exercise progress |
| :---: | :---: | :---: |
| <img src=".github/assets/screens/alpha21-muscles.webp" width="230" alt="Rotated 3D muscle map in Recovery colors, with red quads and green upper-body muscles"> | <img src=".github/assets/screens/alpha21-history.webp" width="230" alt="Workout history with filters for strength and cardio"> | <img src=".github/assets/screens/alpha21-progress.webp" width="230" alt="Bench press progress with an estimated one-rep max of 104 kg and a line chart"> |
| Turn it, zoom in or tap a muscle. Colors are estimates. | Lifts and cardio share one log. | Estimated 1RM, load, reps and volume. |

| Saved run | 2D replay | 3D replay |
| :---: | :---: | :---: |
| <img src=".github/assets/screens/alpha21-run.webp" width="230" alt="Saved 9.53 km run around Central Park on a dark map with split markers"> | <img src=".github/assets/screens/alpha21-replay-2d.webp" width="230" alt="Top-down replay of the same route, scrubbed partway through the run"> | <img src=".github/assets/screens/alpha21-replay-3d.webp" width="230" alt="The same route replayed on a tilted 3D map with a follow camera"> |
| Route, splits, pace and time. | Scrub to any moment of the run. | Follow it again on terrain. |

| Share Studio | Exercise library | Iron Ledger |
| :---: | :---: | :---: |
| <img src=".github/assets/screens/alpha21-share.webp" width="230" alt="Share Studio with a run card showing distance, pace, time and the route"> | <img src=".github/assets/screens/alpha21-library.webp" width="230" alt="Exercise library with 1,733 exercises, search and filters"> | <img src=".github/assets/screens/alpha21-ledger.webp" width="230" alt="Iron Ledger with a Titanium grade, level progress and the training event log"> |
| Choose what the card shows, then save or share it. | Search 1,733 exercises or add your own. | Logged training earns XP toward the next grade. |

| Light | AMOLED | Theme picker |
| :---: | :---: | :---: |
| <img src=".github/assets/screens/alpha21-home-light.webp" width="230" alt="Home in the Periwinkle accent on the Light surface"> | <img src=".github/assets/screens/alpha21-home-amoled.webp" width="230" alt="Home in the Mint accent on the pure-black AMOLED surface"> | <img src=".github/assets/screens/alpha21-themes.webp" width="230" alt="Appearance settings with twenty accent colors, Wallpaper, and Grey, AMOLED and Light surfaces"> |
| Periwinkle on Light. | Mint on black. | Twenty accents plus wallpaper colors, on three surfaces. |

The screenshots come from a demo build of the alpha.21 source in an Android emulator. Maps by [OpenFreeMap](https://openfreemap.org/) and [OpenMapTiles](https://openmaptiles.org/), data [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright), terrain credited by [Mapterhorn](https://mapterhorn.com/attribution/).

## Features

These describe the native Android app. The web app covers the core strength flow; see [what differs](web/docs/domain-parity.md).

### Lifting

- Log load, reps, set type (warm-up, drop, AMRAP, to failure), RPE or RIR, and notes.
- See what you lifted last time, either in any workout or only on the same plan day.
- Warm-ups are calculated from the bar and plates in your gym profile.
- Rest timers per exercise and set type. Pause, add 30 seconds or skip from the notification.
- Supersets, exercise swaps and one-off target changes without editing the plan.
- Minimize a workout and reopen it from the in-app shortcut. An opt-in workout island can show time, rest, and set progress over other apps.
- Fix or back-fill finished workouts, including the date and duration.

### Plans

- Search **1,733 built-in exercises** by name, alternate name, equipment, or muscle group. Add your own exercises as needed.
- Start from the program library, build your own, or generate one with the AI plan creator.
- Share a plan as a QR code and import one by scanning.
- Rep ranges carry into logging, and progression suggestions say why they want more weight.
- Personal records with estimated one-rep maxes, plus a progress chart per exercise.

### Running, riding, walking

- Live GPS map with distance, pace or speed, elevation and auto-pause. Recording continues with the screen off.
- Light, dark, terrain and satellite maps, with optional 3D tilt.
- Spoken split and pause announcements.
- Treadmill, stationary bike, rower and StairMaster sessions without GPS.
- Kilometre or mile splits, 2D and 3D replay, GPX export and FIT import and export.
- Share Studio for route cards, with endpoint hiding so your start and finish stay private.

### Recovery and body

- Front, back and rotatable 3D views highlight estimated recovery and pain flags.
- Optional read-only Health Connect data adds sleep, resting heart rate and HRV context. It does not change the recovery score.
- Body weight, measurements, and progress photos compared side by side by date.

### Stats

- Weekly totals kept separate for strength, running, cycling, walking and indoor work.
- Volume by muscle group and week, the last fourteen days at a glance, streaks and averages.

### The Iron Ledger

Qualifying sessions earn grades from Graphite up to Apex, along with badges and streaks. Short or empty sessions do not count, which keeps the grade honest.

### Your setup

- Fifteen colour themes, a choice of typefaces, adjustable spacing, kg or lb.
- An optional card shine that follows the tilt of your phone. Battery mode turns decoration off.
- Home-screen widgets, workout reminders with quiet hours, and rest alerts.

### Your data

- Training history stays on your device. No IronLog account is required. Optional cloud coaching sends requests to your chosen provider.
- Encrypted snapshots, scheduled local backups, portable .ironlog archives and restore previews.
- Import from IronLog, Strong, Hevy and OpenWeight; export JSON or CSV.

## Build

For the Android alpha, check out the release tag. Use Android SDK 36 and JDK 17 or 21.

```sh
git switch --detach v0.1.0-alpha.21
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Use `gradlew.bat` on Windows. Release signing stays local, so never commit `local.properties` or a keystore.

The web app needs Node 24:

```sh
cd web
npm ci
npm test
npm run build
npm run verify:output
```

The Android app uses Kotlin, Jetpack Compose, ObjectBox, WorkManager, Health Connect, CameraX with ML Kit, Jetpack Glance and MapLibre. The [web app](web/README.md) is React, TypeScript and IndexedDB. CI runs the Android tests and browser acceptance in Chromium and WebKit; see [Contributing](CONTRIBUTING.md) and [Security](SECURITY.md).

## Status and license

Before a Play Store release IronLog still needs wider device testing, Play data-safety and Health Connect declarations, a final privacy and foreground-service review, and signing-key remediation. Known issues are tracked in the [app audit](docs/reviews/2026-08-31-ironlog-app-audit.md) and the [notification and settings audit](docs/reviews/2026-09-01-notification-feature-harmony-settings-audit.md).

First-party source is licensed under [Apache 2.0](LICENSE). The IronLog name, logo and original artwork are reserved. Third-party software, fonts, data and artwork keep their own terms; see [Third-party notices](THIRD_PARTY_NOTICES.md). Earlier releases keep the terms they shipped with.
