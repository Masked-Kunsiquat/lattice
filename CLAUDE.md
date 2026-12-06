# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

**Lattice** is a local-first Android journal app: mood check-ins, free-text entries, people and trackers. Kotlin Multiplatform with Compose Multiplatform, Room KMP, Koin (no annotations) and Kermit. No accounts, no network. The design is in `docs/superpowers/specs/2026-12-04-lattice-design.md` and the Phase 1 plan is in `docs/superpowers/plans/2026-12-04-lattice-phase-1.md`.

The Gradle root is the repo root. Package root `com.lattice`; applicationId `com.lattice`, and `com.lattice.debug` for debug builds (`applicationIdSuffix`), so a debug install is a separate app with its own data and never touches the real journal; no product flavors. The debug source set overrides `app_name` ("Lattice debug") and `res/xml/shortcuts.xml`, whose `targetPackage` must match the application id: change both copies together.

## Modules

```
app/          Android start-up: LatticeApp (startKoin), MainActivity, di/AppKoinModule (allModules)
shared/       KMP/CMP root: App()
core/ai/      KMP: Nano types copied from hangr, DetailSuggester contract, DetailPrompt, grounding (no Compose, no Android APIs)
core/data/    KMP: AppClock, DataResult, AppError, Koin data module (dataModule = commonDataModule + androidDataModule)
core/ui/      KMP/CMP: LatticeTheme (one accent, dark-first, dynamic color on Android 12+), uiModule, MoodFaces
features/journal/  KMP/CMP: TimelineDestination (start) + TimelineScreen, EntryEditorDestination + editor (token highlighting, mood grid), EntryDestination (read view: people rows, "Find details" suggestions card), CheckInDestination + screen, journalModule
features/people/   KMP/CMP: PeopleDestination + PersonDestination, people list, person page (With and Mentioned tabs plus the people-memory sections), add/edit dialog, CategoriesDestination + LabelsDestination (management screens), TodayDestination (digest items, Snoozed), peopleModule
features/settings/ KMP/CMP: SettingsDestination (tab) + TrackerBoardDestination (board editor) + RemindersDestination (digest and check-in reminders) + SuggestionsDestination (Nano toggle and status) + DataDestination (export/import), DocumentActions, settingsModule
```

Every non-`app` module targets `android`, `jvm`, `iosArm64` and `iosSimulatorArm64`. Each has a `test` lifecycle task that runs `testAndroidHostTest` and `jvmTest`, so the root `./gradlew test` covers them. The "Check in" launcher shortcut (`res/xml/shortcuts.xml`, action `com.lattice.shortcut.CHECK_IN`) is routed by `MainActivity` into `App(pendingShortcut)`.

## Room

`LatticeDatabase` (`core/data/.../db`) is file `lattice.db`, version 2; the schema JSON is exported to `core/data/schemas/` and committed (`1.json` is never edited). Every schema change needs a migration and a new committed schema version. `MIGRATION_1_2` (`Migrations.kt`) adds the people-memory tables with SQL copied from `2.json`; `MigrationTest` checks it against the committed schemas. `configureLatticeDatabase()` sets no driver: each platform builder does (JVM and iOS: `BundledSQLiteDriver`; Android: no driver, SQLCipher via Room's `openHelperFactory(SupportOpenHelperFactory(passphrase))` in `getDatabase(context)`). Seeding (12 trackers, plus the people-memory built-ins via `seedPeopleMemory`: categories notes/likes/dislikes and labels family/friend/work, which `MIGRATION_1_2` also calls) runs in `onCreate`, `PRAGMA foreign_keys = ON` in `onOpen`. The Android passphrase is 32 random bytes wrapped by a Keystore AES-GCM key (`lattice_db_wrap`) in `noBackupFilesDir/db.key` (`DatabaseKeyStore`); never log it. Backup and device transfer exclude every domain (`res/xml/data_extraction_rules.xml`, `backup_rules.xml` for API 30 and lower); if a database still arrives without its key, or its key does not match (SQLCipher "file is not a database"; `recovery/isUnopenableDatabase`), `MainActivity` opens the database before `App()` and shows `recovery/KeyLostScreen`. "Try again" restarts the process; the confirmed "Start fresh" (`LostDatabaseRecovery`) renames the sidecars and then `lattice.db` (last, so an interruption leaves it in place) and then `db.key` to `<name>.lost-<millis>` (never deletes them), deletes the Keystore alias only if it is unusable (`DatabaseKeyStore.dropWrappingKeyIfUnusable`), and restarts. Instrumented DB tests (`EncryptedDatabaseTest`) run on a device with `./gradlew :core:data:connectedAndroidDeviceTest`. JVM tests in any module use `inMemoryLatticeDatabase()` (`com.lattice.core.data.db.testing`, core/data jvmMain).

## Export and import

`core/data/.../backup`: `BackupRepository.snapshot()` reads every table in one read transaction; `BackupCodec` writes it as `BackupDocument` JSON (`app = "lattice"`, `formatVersion = 2`, values exactly as the DB stores them: epoch-ms instants, ISO `localDate`, lowercase enums, ids preserved). `BackupCodec.decode` throws only `BackupFormatException` and refuses non-JSON, another app, a newer format, missing or unknown fields and broken references. Format 2 adds the people-memory tables (categories, details, dates, gifts, relationship labels, person labels, links, stay in touch); snoozes are not exported. Format 1 files still import: the eight new lists are filled empty (a v1 file that contains one of them is refused), and `replaceAll` restores any missing built-in category or label by `builtin_key` after the inserts and clears snoozes in the same transaction. `replaceAll` deletes and re-inserts everything in ONE write transaction with foreign keys on, so a bad file changes nothing. Changing any entity means changing its row DTO and, if the meaning changes, bumping `BACKUP_FORMAT_VERSION`. On Android, the SAF pickers are `app/.../data/DocumentIo.kt`, passed into `App(documents = ...)`; the import runs in place (that one transaction; the database file is not replaced), then `MainActivity.restartAfterImport()` calls `closeAndReset()` and restarts the process, because ViewModel and Koin singleton state is stale (recreating the activity is not enough).

## Automatic backup

`app/.../backup`: `BackupFolderStore` (implements `AutoBackupSettings` from features/settings; DataStore plus the persistable SAF permission), `BackupScheduler` (unique periodic work `lattice-auto-backup`, 24 h, battery not low, `UPDATE`) and `BackupWorker` (Koin `workerOf`; `workManagerFactory()` in `LatticeApp`, `WorkManagerInitializer` removed in the manifest). It writes `lattice-backup-<AppClock.today()>.json` via a `.tmp` name and rename (direct write if the provider cannot rename), then `filesToDelete` keeps the newest 7 by the date in the name and ignores everything else. A lost permission or folder clears the folder, cancels the work and flags it for the Data screen. A periodic job cannot be forced early: in a debug build run `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez backup_now true`.

## Reminders

`app/.../reminders`: `ReminderStore` (DataStore `reminders`; implements `ReminderSettings` and `SuggestionSettings`, clamps minutes to 0..1439, and keeps `lastDigestOn` / `lastCheckInReminderOn`; every `ReminderSettings` setter calls `ReminderScheduler.reschedule()`), `ReminderScheduler` (unique one-time work `lattice-digest` → `DigestWorker` and `lattice-checkin-reminder` → `CheckInReminderWorker`, delay `DigestRules.nextRun` from `AppClock`; a disabled reminder's work is cancelled). Policies: REPLACE after a setting change and from `TimeChangeReceiver` on a time set or zone change, KEEP from `LatticeApp.onCreate` (the process may have started to run a worker) and from `TimeChangeReceiver` at boot (the queued work survives a reboot, and REPLACE could race an overdue run), APPEND_OR_REPLACE from inside a worker for its own work. Each worker stops if its reminder is off. A run that wakes before today's slot (`DigestRules.slotReached`: Doze held yesterday's run past midnight) records nothing and only queues the run for today's slot. Otherwise it decides with `decideDigest` (after `sweepSnoozes` and `planNow()` at run time) or `decideCheckInReminder` (`entriesToday()`), **records today on every decided run, Skip included (PAUSED too), before it posts on Send** (a cancelled or killed run then cannot alert twice: one missed alert beats two): that is the at-most-once rule, and without it `nextRun` returns zero and the work spins. Then it queues the next run. An unexpected exception is caught (CancellationException rethrown), records the run's day, queues the next run and returns success; if that recovery fails too it returns `Result.retry()` (the retry sees ALREADY_SENT and only queues), so the daily chain never ends. A run that crosses midnight before it posts (database work and the bookkeeping write included) does not post (`confirmSameDay`, checked right after the write). `ReminderScheduler` serializes all scheduling behind a Mutex, reads the settings inside it and awaits each WorkManager `Operation`. The digest is `VISIBILITY_PRIVATE` with a generic public version ("Lattice", "N reminders") so names and details stay off the lock screen. Channels `reminders` "Reminders" and `check_in` "Check-in reminder"; notification ids 1001 (digest) and 1002 (check-in); posting checks `POST_NOTIFICATIONS` and `areNotificationsEnabled()` first. The digest tap opens `MainActivity` with `com.lattice.action.OPEN_TODAY` (→ `AppShortcut.TODAY` → `TodayDestination`), the check-in tap with `ACTION_CHECK_IN`. Snooze actions are explicit broadcasts to `SnoozeReceiver` (not exported; one item: "Tomorrow" and "1 week", several: "Snooze all until tomorrow"), built with `FLAG_CANCEL_CURRENT` so an older digest's button goes dead instead of snoozing the newer digest's items. `DigestWorker` posts the digest and `SnoozeReceiver` reads, compares and cancels it under one process-wide `DigestNotificationLock`. PendingIntent request codes are fixed constants, never time-derived. Debug hooks run only on a fresh activity start (not on recreation). Debug hook: `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez digest_now true` forgets today's digest and runs it now, even before today's slot (input flag `DigestWorker.KEY_RUN_NOW`).

## Suggestions (Gemini Nano)

`core/ai` holds the contracts (`NanoInitializer`, `DetailSuggester`, `OnDeviceAiException` with user messages, `DetailPrompt`, grounding of every suggestion against the entry text). The prompt numbers the categories and every reply, structured or plain, names the category by its number (a name may contain `|`); a suggestion with no word tokens passes grounding only if it occurs literally in its sentence. `app/.../ai` holds the only ML Kit code: `MlKitNanoInitializer` (checkStatus, then download progress; model download runs in AICore) and `MlKitDetailSuggester` (Prompt API, `NanoDetailReply`, `GenAiErrors` mapping to `OnDeviceAiException.Reason`), both bound in `AppKoinModule`. The toggle is `SuggestionSettings` (implemented by `ReminderStore`), off by default; "Find details" appears on the entry read view only when it is on. Suggestions only run with Lattice on screen: the read view stops a running search when it is paused (the card then shows the BACKGROUND_BLOCKED message and Try again) and drops a request still waiting then; a request that arrives before it is resumed (the route flag on first open, an edit save) waits for `resumeSuggestions`; turning the setting off stops a search and closes the card. Saved details keep their source entry ("from your entry" on the person page).

## Verification

Run before each PR:

```bash
./gradlew test :core:ai:jvmTest :core:ai:compileCommonMainKotlinMetadata :core:data:jvmTest :core:data:compileCommonMainKotlinMetadata :core:ui:jvmTest :features:journal:jvmTest :features:journal:compileCommonMainKotlinMetadata :features:people:jvmTest :features:people:compileCommonMainKotlinMetadata :features:settings:jvmTest :features:settings:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata lint assembleDebug
```

Then check that the debug APK requests no network permission (no output and exit 0 expected; it fails if the APK or aapt2 is missing; CI's `build` job runs the same check; the subshell keeps `set -e` out of your shell):

```bash
(
  set -euo pipefail
  APK=app/build/outputs/apk/debug/app-debug.apk
  test -f "$APK"
  AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)aapt2
  PERMS=$("$AAPT2" dump permissions "$APK")
  grep -q '^package: com.lattice' <<<"$PERMS"
  if grep -E 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)' <<<"$PERMS"; then exit 1; fi
)
```

This lists only the modules that exist now. Each task that adds a module extends it (the full target list is in the plan's Global Constraints). CI runs `test :core:data:jvmTest`, `lint` and `assembleDebug`, and `ios-compile.yml` runs `iosCompileCheck` (add `-Pkotlin.native.enableKlibsCrossCompilation=true` locally).

## Rules

- **Clock:** read now and today through `AppClock` (`com.lattice.core.data.time`; `SystemAppClock` in production, `FixedAppClock` in tests), never `Clock.System`, `currentSystemDefault()`, `System.currentTimeMillis()`, `Instant.now()`, `LocalDate(Time).now()`, `java.util.Date(`, `Calendar.getInstance` or `SystemClock.`. The only exception is `AppClock.kt`. CI's `clock-reads` job fails on any other direct read.
- **A mention is never contact.** `@person` in any text writes only `entry_mentions`. Only an explicit "with" tap in a check-in writes `entry_contacts`.
- **Text is the source of truth.** Mentions, contexts and places are derived from entry text and rebuilt on save.
- **Local only:** no INTERNET permission, no network library, no analytics; `android:allowBackup="false"`. ML Kit GenAI (Gemini Nano in `app/.../ai`) brings INTERNET and ACCESS_NETWORK_STATE in through its transport library; the app manifest removes both with `tools:node="remove"` and CI checks the debug APK.
- **Repositories** return `DataResult<T>` and rethrow `CancellationException`.
- **Destructive actions** go through an `AlertDialog` confirmation.
- **Copy** never says "causes" or "makes you"; Phase 1 shows no insights.
