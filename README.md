# Lattice

[![CI](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Masked-Kunsiquat/lattice)](https://github.com/Masked-Kunsiquat/lattice/releases/latest)
[![Docs](https://img.shields.io/badge/docs-user%20guide-blue)](https://masked-kunsiquat.github.io/lattice/)
[![CodeQL](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/github-code-scanning/codeql/badge.svg)](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/github-code-scanning/codeql)
[![AI security scan](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/github-code-scanning/ai-scan/badge.svg?branch=main)](https://github.com/Masked-Kunsiquat/lattice/actions/workflows/github-code-scanning/ai-scan)

A local-first Android journal: moods, words, people and trackers. No account, no cloud, no network permission. Everything stays on the phone, encrypted.

**[Read the user guide](https://masked-kunsiquat.github.io/lattice/)**: installing, getting started, backups, privacy and troubleshooting.

## Features

- **Journal**: a timeline of entries, each with any of a mood, energy, trackers, people, text and photos. `@person`, `~place` and `+context` in the text are picked up on save.
- **Checking in**: tap a face and save. Below it is a board of trackers (toggles, counts and values such as hours of sleep), with "Today so far".
- **Search**: entry text, people, mood range, places, contexts, dates and tracker conditions.
- **People**: who you were with and who you mentioned, plus a photo, dates, gift ideas, notes, likes, dislikes and labels, and a daily Today digest.
- **Insights**: what tends to go with better or worse days, worked out on the phone.
- **Photos**: stripped of metadata and stored encrypted.
- **Suggestions**: optional, on supported phones; Gemini Nano runs on the device and suggests details about people from an entry.
- **Backups**: zip export and import, daily automatic backups to a folder you choose, encrypted with a password if you like, and import from Daylio.

## Privacy

- The database is SQLCipher, with its key wrapped by the Android Keystore.
- Each photo file is encrypted with AES-256-GCM.
- The APK requests no `INTERNET` permission, and CI checks that it doesn't.
- Android backup and device transfer are off.

## Tech stack

Kotlin Multiplatform and Compose Multiplatform (Android today; JVM and iOS compile in CI), Room KMP with SQLCipher, Koin, Kermit, Coil, WorkManager and ML Kit GenAI (Gemini Nano).

```
app/               Android entry point, workers, ML Kit
shared/            App() and navigation
core/data          database, repositories, backup, search, insights, Daylio import
core/ui            theme and shared components
core/ai            Nano contracts and prompts
core/sample        debug-only sample data
features/journal   timeline, entry form, search, photos
features/people    people, Today digest
features/insights  the Insights tab
features/settings  settings, reminders, data
```

## Building

```bash
./gradlew assembleDebug    # debug build: com.lattice.debug, a separate app with its own data
./gradlew test             # JVM and Android host tests
```

Release builds are signed by `tools/build-release.sh` locally, and by `release.yml` when a `v*` tag is pushed to `main`. See [CHANGELOG.md](CHANGELOG.md) for releases.
