---
paths:
  - "core/sample/**"
  - "app/src/debug/**"
---

# Sample data (debug)

`adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez sample_data true` fills an empty debug journal with 8 weeks of invented history through the real repositories (`core/sample`: `seedSampleData` on a `SeedClock`; photos are drawn in `app/src/debug/.../DebugModules.kt`), then restarts the process; add `--ei sample_days 1400` (7..3650) for a longer journal, such as timing Insights' All time view (photos stay on the last 8 weeks, `PHOTO_DAYS`). It refuses (a toast, nothing written) when any entry or person exists: to re-seed, clear the app's data. `core/sample` is a `debugImplementation` dependency; `app/src/release` binds an empty `debugModules`, so a release build has no seeder code. The journal is repeatable for the same `now`, time zone, seed and starting state (the seeder's defaults: an empty journal with the 12 seeded trackers).
