# IronLog Android alpha

[Download the signed APK and checksum](https://github.com/Yannam-Builds/Ironlog/releases/tag/v0.1.0-alpha.21)

IronLog 0.1.0-alpha.21 is a testing release for Android 8.0 and up. If you already use IronLog, export a backup before updating. Install the APK over the existing app to preserve on-device data.

## What's new in code 59

- **GPS recovery.** If Android stops IronLog during a run, ride or walk, open Home → Return to activity → Enable GPS / retry. Resume from the saved checkpoint or finish the activity. The map leaves a gap for the time without GPS fixes.
- **Strength sessions.** Discarding a workout now asks for confirmation. If a recovered session has sets but no running timer, the next successful set or warm-up restarts the clock.
- **Recovery.** Explore individual muscles in 2D or rotate the 3D map. Home and the workout widget use the same cardio history and recovery adjustments when choosing a training day.
- **Backups.** Browse older local copies, check the selected file before restoring it and choose separately whether to delete recovery copies of progress photos.

If you use cloud coaching, confirm your provider address and re-enter your API key in Settings → Intelligence → Cloud AI. Older keys need this step before IronLog can use them again.

The [release tag](https://github.com/Yannam-Builds/Ironlog/tree/v0.1.0-alpha.21) contains the Android source for this build. The gallery shows this release with demo data. The body-weight, rest-timer and widget pictures are from alpha 17. GPS recovery was tested with simulated locations on an Android 15 emulator. Outdoor accuracy and manufacturer power-saving behavior still need field tests.

## Strength training

- Search 1,733 built-in exercises, including alternate names. Filter by muscle group or equipment.
- Compare previous sets from the same plan day or any workout. Warm-up suggestions use your available equipment.
- Track estimated one-rep maxes, exercise volume, weekly training, and body-weight trends.

| Exercise library | Exercise progress | Body-weight trend |
| --- | --- | --- |
| <img src="../.github/assets/screens/alpha21-library.webp" width="220" alt="Exercise library with search and filters"> | <img src="../.github/assets/screens/alpha21-progress.webp" width="220" alt="Bench press estimated one-rep max history"> | <img src="../.github/assets/screens/alpha17-body-weight.webp" width="300" alt="A 30-day weight trend with a moving average and a goal line"> |

## Cardio and workouts on the go

- Record outdoor runs, rides, and walks with GPS. Review splits, replay a saved route on a 2D map or 3D terrain, and export GPX.
- Use the in-app shortcut to get back into a minimized workout. The optional workout island shows the active timer and set progress over other apps.
- Preview five home-screen widgets for the Iron Ledger, next workout, training week, body weight, and weekly activity.

![Workout island rest-over preview](../.github/assets/screens/alpha17-rest-over.webp)

![Five IronLog widget picker previews](../.github/assets/screens/alpha17-widget-picker-previews.webp)

The gallery uses fictional training data and a simulated GPS run. The workout island image comes from its built-in rest preview.

![Eight-screen IronLog feature gallery](../.github/assets/screens/alpha21-overview.webp)

The GPS screenshots use maps from [OpenFreeMap](https://openfreemap.org/) and [OpenMapTiles](https://openmaptiles.org/), data from [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), and terrain from [Mapterhorn](https://mapterhorn.com/attribution/).

Report a problem with your Android version, IronLog version, and the steps that reproduce it. [Open a GitHub issue](https://github.com/Yannam-Builds/Ironlog/issues)
