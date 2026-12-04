# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

**Lattice** is a local-first Android journal app: mood check-ins, free-text entries, people and trackers. Kotlin Multiplatform with Compose Multiplatform, Room KMP, Koin (no annotations) and Kermit. No accounts, no network. The design is in `docs/superpowers/specs/2026-12-04-lattice-design.md` and the Phase 1 plan is in `docs/superpowers/plans/2026-12-04-lattice-phase-1.md`.

The Gradle root is the repo root. Package root `com.lattice`; applicationId `com.lattice`; no product flavors.

## Modules

```
app/          Android start-up: LatticeApp (startKoin), MainActivity, di/AppKoinModule (allModules)
shared/       KMP/CMP root: App()
core/data/    KMP: AppClock, DataResult, AppError, Koin data module (dataModule = commonDataModule + androidDataModule)
core/ui/      KMP/CMP: LatticeTheme (one accent, dark-first, dynamic color on Android 12+), uiModule, MoodFaces
features/journal/  KMP/CMP: TimelineDestination (start) + TimelineScreen, EntryEditorDestination + editor (token highlighting, mood grid), CheckInDestination + screen, journalModule
features/people/   KMP/CMP: PeopleDestination + PersonDestination, people list, person page (With and Mentioned tabs), add/edit dialog, peopleModule
```

Every non-`app` module targets `android`, `jvm`, `iosArm64` and `iosSimulatorArm64`. Each has a `test` lifecycle task that runs `testAndroidHostTest` and `jvmTest`, so the root `./gradlew test` covers them. Later tasks add `features/settings`. The "Check in" launcher shortcut (`res/xml/shortcuts.xml`, action `com.lattice.shortcut.CHECK_IN`) is routed by `MainActivity` into `App(pendingShortcut)`.

## Room

`LatticeDatabase` (`core/data/.../db`) is file `lattice.db`, version 1; the schema JSON is exported to `core/data/schemas/` and committed. Every schema change needs a migration and a new committed schema version. `configureLatticeDatabase()` sets no driver: each platform builder does (JVM and iOS: `BundledSQLiteDriver`; Android: no driver, SQLCipher via Room's `openHelperFactory(SupportOpenHelperFactory(passphrase))` in `getDatabase(context)`). Seeding (12 trackers) runs in `onCreate`, `PRAGMA foreign_keys = ON` in `onOpen`. The Android passphrase is 32 random bytes wrapped by a Keystore AES-GCM key (`lattice_db_wrap`) in `noBackupFilesDir/db.key` (`DatabaseKeyStore`); never log it. Instrumented DB tests (`EncryptedDatabaseTest`) run on a device with `./gradlew :core:data:connectedAndroidDeviceTest`. JVM tests in any module use `inMemoryLatticeDatabase()` (`com.lattice.core.data.db.testing`, core/data jvmMain).

## Verification

Run before each PR:

```bash
./gradlew test :core:data:jvmTest :core:data:compileCommonMainKotlinMetadata :core:ui:jvmTest :features:journal:jvmTest :features:journal:compileCommonMainKotlinMetadata :features:people:jvmTest :features:people:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata lint assembleDebug
```

This lists only the modules that exist now. Each task that adds a module extends it (the full target list is in the plan's Global Constraints). CI runs `test :core:data:jvmTest`, `lint` and `assembleDebug`, and `ios-compile.yml` runs `iosCompileCheck` (add `-Pkotlin.native.enableKlibsCrossCompilation=true` locally).

## Rules

- **Clock:** read now and today through `AppClock` (`com.lattice.core.data.time`; `SystemAppClock` in production, `FixedAppClock` in tests), never `Clock.System`, `currentSystemDefault()` or `System.currentTimeMillis()`. The only exception is `AppClock.kt`. CI's `clock-reads` job fails on any other direct read.
- **A mention is never contact.** `@person` in any text writes only `entry_mentions`. Only an explicit "with" tap in a check-in writes `entry_contacts`.
- **Text is the source of truth.** Mentions, contexts and places are derived from entry text and rebuilt on save.
- **Local only:** no INTERNET permission, no network library, no analytics; `android:allowBackup="false"`.
- **Repositories** return `DataResult<T>` and rethrow `CancellationException`.
- **Destructive actions** go through an `AlertDialog` confirmation.
- **Copy** never says "causes" or "makes you"; Phase 1 shows no insights.
