# Lattice Phase 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A usable Lattice on the owner's phone. It has fast check-ins (mood, energy, trackers, who you were with, note), long entries with `@person #tracker(value) +context ~place` tokens parsed from their text, a people list with pages, an encrypted database, export and import to one file, and an automatic local backup.

**Architecture:** A Kotlin Multiplatform repo built on hangr's patterns (`~/StudioProjects/closet/app-android`, the reference for any convention this plan does not restate). It has the modules `core/data` (Room KMP, the repositories, the token parser and the backup codec, all in commonMain), `core/ui` (the theme), `features/journal`, `features/people`, `features/settings`, `shared` (`App()` and the NavHost) and an Android-only `app`. Text is the source of truth for entries: the derived rows (mentions, text-sourced tracker events, contexts, places) are deleted and rebuilt on every save. Contact exists only as a row written by an explicit "with" tap.

**Tech Stack:** Kotlin 2.4.21, AGP 9.1.0, Compose Multiplatform 1.12.2, Room KMP 2.8.4 with the bundled SQLite driver (JVM and iOS) and SQLCipher for Android (Android), Koin 4.2.2, Kermit, kotlinx-datetime 0.8.0, kotlinx-serialization, JetBrains navigation-compose 2.9.2, WorkManager, Turbine and kotlin-test.

**Spec:** `docs/superpowers/specs/2026-12-04-lattice-design.md`

## Global Constraints

- The stack and conventions match hangr: Kotlin Multiplatform with the targets `android`, `jvm`, `iosArm64` and `iosSimulatorArm64` for every non-`app` module, plus Compose Multiplatform, Room KMP, Koin (no annotations) and Kermit. Start `gradle/libs.versions.toml` as a copy of hangr's and delete the entries this plan does not use.
- **Injectable clock:** read now and today through `AppClock` (`com.lattice.core.data.time`), never through `Clock.System`, `currentSystemDefault()` or `System.currentTimeMillis()`. CI enforces this.
- **One verification command before each PR**, recorded in `CLAUDE.md` and kept current by every task that adds a module:
  `./gradlew test :core:data:jvmTest :core:data:compileCommonMainKotlinMetadata :core:ui:jvmTest :features:journal:jvmTest :features:people:jvmTest :features:settings:jvmTest :shared:compileCommonMainKotlinMetadata lint assembleDebug`
- **Everything is local:** no INTERNET permission, no network library, no analytics. Set `android:allowBackup="false"`, because the database key is bound to the Keystore and a cloud restore could not open the database anyway.
- **The Android database is encrypted** with SQLCipher. JVM tests and the iOS target use the plain bundled driver; iOS is only a compile check.
- **No on-device AI in Phase 1.** Nothing in this phase may need Nano.
- **A mention is never contact.** `@person` in any text writes only `entry_mentions`. Only an explicit "with" tap in a check-in writes `entry_contacts`.
- **Copy:** user-facing wording never says "causes", "makes you" or anything like it. Phase 1 shows no insights.
- **Destructive actions** (delete an entry or a person, replace everything on import) go through an `AlertDialog` confirmation, as in hangr.
- **Repositories** return `DataResult<T>` and rethrow `CancellationException`. Copy hangr's `DataResult.kt` and `AppError.kt`.
- **Packages:** `com.lattice.<module>`, so `com.lattice.core.data` and `com.lattice.features.journal`. The applicationId is `com.lattice`.
- **Layout:** the Gradle root is the repo root. There is no `app-android/` subfolder, so CI paths have no prefix.
- **No product flavors.** Releases are signed with the owner's key, which the later signature-permission sharing depends on.

## Review Focus

1. **Midnight, DST and travel.** A check-in belongs to the local date on which it was made, and that date never shifts later if the phone's time zone changes. Pinned by `JournalRepositoryTest.localDateIsFixedAtWriteTime` (Task 5).
2. **Editing an entry's text.** Removing `@sam` or `#coffee(2)` from an entry removes that mention or tracker event. Tap-sourced tracker events and "with" contacts are kept. Pinned by `JournalRepositoryTest.editRebuildsTextDerivedRowsOnly` (Task 5).
3. **Tokens inside ordinary writing.** `sam@example.com`, `https://x.com/#top`, `@Sam's`, `#sleep(7,5)` and `C#` must behave as a person would expect. Pinned by the `TokenParserTest` edge cases (Task 2).
4. **A bad or newer import file.** Importing a corrupt file, a file with a future `formatVersion` or a file for the wrong app leaves the existing data untouched. Pinned by `BackupCodecTest.rejectsFutureVersionWithoutTouchingData` and `importIsAtomic` (Task 9).
5. **Renaming a person's handle.** Old entries written with `@oldhandle` still link to the person after the rename. Pinned by `PeopleRepositoryTest.renamedHandleKeepsOldMentions` (Task 5).

---

## File structure

```
settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml, gradlew*
.github/workflows/ci.yml, ios-compile.yml, release.yml
CLAUDE.md, .gitignore
core/data/src/commonMain/kotlin/com/lattice/core/data/
  time/AppClock.kt                 AppClock, SystemAppClock, FixedAppClock (copied from hangr)
  util/DataResult.kt, util/AppError.kt
  mood/Mood.kt                     Face, EnergyStep, Mood (valence, energy) mapping
  tokens/TokenParser.kt            parse(text) -> ParsedTokens
  db/LatticeDatabase.kt            @Database, configureLatticeDatabase(), seeding
  db/entities/*.kt                 one file per table group
  db/dao/*.kt                      JournalDao, PeopleDao, TrackerDao, BackupDao
  repository/JournalRepository.kt  check-ins and entries (save, edit, delete, timeline)
  repository/PeopleRepository.kt
  repository/TrackerRepository.kt
  backup/BackupCodec.kt            export and import of everything as one JSON document
  backup/BackupRepository.kt       snapshot to bytes, and import with replace-all
  di/DataKoinModule.kt             commonDataModule (+ per-platform modules)
core/data/src/androidMain/.../db/DatabaseBuilder.android.kt, db/DatabaseKeyStore.kt
core/data/src/jvmMain/.../db/DatabaseBuilder.jvm.kt
core/data/src/iosMain/.../db/DatabaseBuilder.ios.kt
core/ui/                           theme (copied and trimmed from hangr core/ui/theme), MoodFace composable
features/journal/                  CheckInScreen/ViewModel, TimelineScreen/ViewModel, EntryEditorScreen/ViewModel
features/people/                   PeopleListScreen/ViewModel, PersonScreen/ViewModel, PersonEditDialog
features/settings/                 SettingsScreen, TrackerBoardEditor, DataScreen (export, import, backup folder)
shared/                            App(): theme, bottom bar (Journal, People, Settings), NavHost
app/                               LatticeApp (startKoin), MainActivity, SAF launchers, BackupWorker, shortcuts.xml
```

## Schema (version 1, database file `lattice.db`)

| Table | Columns | Notes |
|---|---|---|
| `entries` | `id` INTEGER PK autoincrement, `kind` TEXT (`checkin`\|`entry`), `occurred_at` INTEGER (epoch ms), `local_date` TEXT (ISO `yyyy-MM-dd`), `valence` REAL NULL, `energy` REAL NULL, `text` TEXT NOT NULL DEFAULT `''`, `created_at` INTEGER, `updated_at` INTEGER | Check-ins and long entries share one table. A check-in always has a valence. Index on `local_date`. |
| `trackers` | `id` PK, `tag` TEXT UNIQUE (lowercase), `label` TEXT, `emoji` TEXT, `kind` TEXT (`toggle`\|`count`\|`value`), `unit` TEXT NULL, `on_board` INTEGER, `board_order` INTEGER, `archived` INTEGER | Seeded on create (see Task 3). |
| `tracker_events` | `id` PK, `entry_id` FK→entries CASCADE, `tracker_id` FK→trackers RESTRICT, `value` REAL NULL, `source` TEXT (`tap`\|`text`) | Index on `entry_id` and `tracker_id`. |
| `people` | `id` PK, `display_name` TEXT, `created_at` INTEGER, `archived` INTEGER | |
| `person_handles` | `handle` TEXT PK (lowercase), `person_id` FK→people CASCADE, `is_primary` INTEGER | Old handles stay as aliases after a rename. |
| `entry_contacts` | `entry_id` FK CASCADE, `person_id` FK CASCADE, `mode` TEXT NULL (`in_person`\|`call`\|`messages`), PK(`entry_id`,`person_id`) | **The only contact.** |
| `entry_mentions` | `entry_id` FK CASCADE, `person_id` FK CASCADE, PK(both) | Derived from text, rebuilt on save. |
| `entry_contexts` | `entry_id` FK CASCADE, `kind` TEXT (`context`\|`place`), `value` TEXT (lowercase), PK(all three) | Derived from text. |

Mood mapping (fixed points, `mood/Mood.kt`): the faces `AWFUL, BAD, MEH, GOOD, GREAT` map to valence `-1.0, -0.5, 0.0, 0.5, 1.0`, and the energy steps `LOW, OK, HIGH` map to `-1.0, 0.0, 1.0`. The grid writes any `(valence, energy)` in `[-1, 1]²`, rounded to 2 decimals.

---

### Task 1: Repo skeleton, CI and the clock

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts` (including hangr's `iosCompileCheck` aggregate), `gradle.properties` (copied from hangr), `gradle/libs.versions.toml`, the Gradle wrapper (copied from hangr), `.gitignore` (hangr's, plus `.idea/`), `CLAUDE.md`
- Create: `core/data/build.gradle.kts`, `core/data/src/commonMain/kotlin/com/lattice/core/data/time/AppClock.kt`, `util/DataResult.kt`, `util/AppError.kt`
- Create: `core/ui/build.gradle.kts` and `core/ui/src/commonMain/.../theme/` (hangr's theme trimmed to one accent, dark-first, with dynamic color on Android 12+)
- Create: `shared/build.gradle.kts` and `shared/src/commonMain/.../App.kt` (a placeholder `App()` showing "Lattice")
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `LatticeApp.kt`, `MainActivity.kt`, `di/AppKoinModule.kt`
- Create: `.github/workflows/ci.yml`, `ios-compile.yml`, `release.yml`
- Test: `core/data/src/commonTest/.../time/AppClockTest.kt`, `app/src/test/.../di/AppKoinGraphTest.kt`

**Interfaces:**
- Produces: `interface AppClock { fun now(): Instant; fun timeZone(): TimeZone; fun today(): LocalDate }`, `SystemAppClock`, `FixedAppClock(instant, zone = UTC)`, `DataResult<T>`, `asDataResult()`, `AppError`, `val allModules: List<Module>` and `LatticeTheme { }`.

- [ ] **Step 1: Write the failing test**

```kotlin
class AppClockTest {
    @Test fun todayUsesTheClocksZone() {
        val instant = Instant.parse("2026-12-05T03:30:00Z")
        assertEquals(LocalDate(2026, 12, 4), FixedAppClock(instant, TimeZone.of("America/Chicago")).today())
        assertEquals(LocalDate(2026, 12, 5), FixedAppClock(instant, TimeZone.UTC).today())
    }
}
```

`AppKoinGraphTest` calls `koinApplication { modules(allModules) }.koin` with Koin's `verify()` on each module, following hangr's `AppKoinGraphTest`.

- [ ] **Step 2: Run the test and confirm it fails.** Run `./gradlew :core:data:jvmTest`. Expected: a compilation failure, because `FixedAppClock` is not defined.
- [ ] **Step 3: Implement the skeleton.** Copy `AppClock.kt`, `DataResult.kt` and `AppError.kt` from hangr, changing only the package. Base `core/data/build.gradle.kts` on hangr's, without Ktor, ONNX, palette, security-crypto or DataStore, and with the same `test` lifecycle task. In `ci.yml`, copy hangr's file with `working-directory` removed and the matrix reduced to `test :core:data:jvmTest`, `lint` and `assembleDebug`. Its `clock-reads` job allows only `core/data/src/commonMain/kotlin/com/lattice/core/data/time/AppClock\.kt`. In `ios-compile.yml`, copy hangr's file with the paths changed. In `release.yml`, copy hangr's file with a single `assembleRelease` job and no flavor matrix; signing comes from the same secrets as hangr. `CLAUDE.md` is short. It covers the module map, the verification command from Global Constraints, the clock rule, the "mention is never contact" rule, the "text is the source of truth" rule and a pointer to the spec.
- [ ] **Step 4: Run the tests and confirm they pass.** Run `./gradlew test :core:data:jvmTest assembleDebug iosCompileCheck -Pkotlin.native.enableKlibsCrossCompilation=true`. Expected: BUILD SUCCESSFUL. Then install the debug build on a device and confirm the app opens to "Lattice".
- [ ] **Step 5: Commit** with the message `build: KMP skeleton, CI and AppClock`.

### Task 2: Mood mapping and the token parser

**Files:**
- Create: `core/data/src/commonMain/.../mood/Mood.kt` and `core/data/src/commonMain/.../tokens/TokenParser.kt`
- Test: `core/data/src/commonTest/.../mood/MoodTest.kt` and `core/data/src/commonTest/.../tokens/TokenParserTest.kt`

**Interfaces:**
- Produces:
  - `enum class Face(val valence: Double) { AWFUL(-1.0), BAD(-0.5), MEH(0.0), GOOD(0.5), GREAT(1.0) }` and `Face.nearest(valence: Double): Face`
  - `enum class EnergyStep(val energy: Double) { LOW(-1.0), OK(0.0), HIGH(1.0) }` and `EnergyStep.nearest(energy: Double): EnergyStep`
  - `data class Mood(val valence: Double, val energy: Double?)`. Its `init` requires both values to lie in `[-1, 1]`. It also offers `Mood.fromGrid(valence, energy)`, which clamps and rounds to 2 decimals.
  - `object TokenParser { fun parse(text: String): ParsedTokens }`
  - `data class ParsedTokens(val people: Set<String>, val trackers: List<TrackerToken>, val contexts: Set<String>, val places: Set<String>)`, where all names are lowercase
  - `data class TrackerToken(val tag: String, val value: Double?)`

- [ ] **Step 1: Write the failing tests**

```kotlin
class TokenParserTest {
    private fun p(s: String) = TokenParser.parse(s)

    @Test fun parsesAllFourKinds() {
        val t = p("Lunch with @Sam at ~cafe_luna, #coffee(2) and #walk +work")
        assertEquals(setOf("sam"), t.people)
        assertEquals(listOf(TrackerToken("coffee", 2.0), TrackerToken("walk", null)), t.trackers)
        assertEquals(setOf("work"), t.contexts)
        assertEquals(setOf("cafe_luna"), t.places)
    }
    @Test fun decimalValuesAcceptDotOrComma() {
        assertEquals(listOf(TrackerToken("sleep", 7.5), TrackerToken("sleep", 6.25)), p("#sleep(7.5) #sleep(6,25)").trackers)
    }
    @Test fun nonNumericValueKeepsTagDropsValue() = assertEquals(listOf(TrackerToken("sleep", null)), p("#sleep(lots)").trackers)
    @Test fun emailIsNotAMention() = assertEquals(emptySet(), p("mail sam@example.com").people)
    @Test fun urlFragmentIsNotATracker() = assertEquals(emptyList(), p("see https://x.com/#top").trackers)
    @Test fun possessiveAndTrailingPunctuationStop() = assertEquals(setOf("sam", "jo"), p("@Sam's idea, then @jo.").people)
    @Test fun languageNameIsNotATracker() = assertEquals(emptyList(), p("I wrote C# today").trackers)
    @Test fun unicodeLettersAllowed() = assertEquals(setOf("zoë"), p("with @Zoë").people)
    @Test fun bareSigilsIgnored() = assertEquals(ParsedTokens(emptySet(), emptyList(), emptySet(), emptySet()), p("@ # + ~ a + b"))
    @Test fun repeatedTrackerKeepsEachOccurrence() = assertEquals(2, p("#coffee #coffee").trackers.size)
    @Test fun openingBracketOrQuoteMayPrecede() = assertEquals(setOf("sam"), p("(\"@sam\")").people)
}
class MoodTest {
    @Test fun facesMapToFixedValence() = assertEquals(listOf(-1.0, -0.5, 0.0, 0.5, 1.0), Face.entries.map { it.valence })
    @Test fun gridClampsAndRounds() = assertEquals(Mood(1.0, -0.33), Mood.fromGrid(1.7, -0.3333))
    @Test fun nearestFace() = assertEquals(Face.GOOD, Face.nearest(0.4))
    @Test fun outOfRangeRejected() { assertFailsWith<IllegalArgumentException> { Mood(1.5, null) } }
}
```

- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :core:data:jvmTest --tests "*TokenParserTest" --tests "*MoodTest"`. Expected: a compilation failure.
- [ ] **Step 3: Implement `TokenParser.parse(text: String): ParsedTokens`** as a single left-to-right character scanner, without a regex, so that it behaves the same on Kotlin/Native.
  - A sigil (`@ # + ~`) starts a token only at the start of the text, or after whitespace or one of `( [ { " '`.
  - The name is the longest run of characters that are `isLetterOrDigit()` or `_`, and it must not be empty. Lowercase it.
  - After a `#` name, an immediately following `(`…`)` is the value. Trim it, replace `,` with `.`, and use `toDoubleOrNull()`.
  - Never consume past the closing `)`.
- [ ] **Step 4: Run the tests and confirm they pass.** Use the same command. Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(data): mood mapping and token parser`.

### Task 3: Room schema, database configuration and seed trackers

**Files:**
- Create: `core/data/src/commonMain/.../db/LatticeDatabase.kt`, `db/entities/{EntryEntities,TrackerEntities,PeopleEntities}.kt` and `db/dao/{JournalDao,PeopleDao,TrackerDao}.kt`
- Create: `core/data/src/jvmMain/.../db/DatabaseBuilder.jvm.kt` and `core/data/src/iosMain/.../db/DatabaseBuilder.ios.kt`
- Create: `core/data/schemas/` (exported by KSP and committed)
- Test: `core/data/src/jvmTest/.../db/FreshInstallSchemaTest.kt` and `core/data/src/jvmTest/.../db/TestDb.kt` (an in-memory helper)

**Interfaces:**
- Consumes: `AppClock` (Task 1).
- Produces:
  - `LatticeDatabase` (version 1) with `journalDao()`, `peopleDao()` and `trackerDao()`
  - `fun RoomDatabase.Builder<LatticeDatabase>.configureLatticeDatabase(): RoomDatabase.Builder<LatticeDatabase>`. It sets `Dispatchers.IO`, `PRAGMA foreign_keys = ON` in `onOpen`, and seeding in `onCreate`. It does **not** set a driver; each platform builder sets that.
  - `getDatabaseBuilder(file: File)` on the JVM, which uses `BundledSQLiteDriver`
  - `fun inMemoryTestDb(): LatticeDatabase` in jvmTest
  - The entity classes are `EntryEntity`, `TrackerEntity`, `TrackerEventEntity`, `PersonEntity`, `PersonHandleEntity`, `EntryContactEntity`, `EntryMentionEntity` and `EntryContextEntity`, with the columns in the Schema table above.
  - Enum-like columns are the Kotlin enums `EntryKind { CHECKIN, ENTRY }`, `TrackerKind { TOGGLE, COUNT, VALUE }`, `EventSource { TAP, TEXT }`, `ContactMode { IN_PERSON, CALL, MESSAGES }` and `ContextKind { CONTEXT, PLACE }`, stored as lowercase text through a `Converters` class. `ContactMode` lives here, not in Task 5.

- [ ] **Step 1: Write the failing test.** `FreshInstallSchemaTest` checks four things:
  - `PRAGMA foreign_keys` returns 1.
  - The `trackers` table holds exactly the 12 seed tags, in board order: `sleep` (value, unit `h`), `coffee` (count), `alcohol` (count), `exercise`, `walk`, `outside`, `work`, `reading`, `gaming`, `cooking`, `cleaning` and `meds`. The ones without a kind are `toggle`, and all of them are `on_board = 1`.
  - Inserting an `entry_contacts` row for a missing entry fails.
  - Deleting a tracker referenced by a `tracker_events` row fails (RESTRICT).
- [ ] **Step 2: Run the test and confirm it fails.** Run `./gradlew :core:data:jvmTest --tests "*FreshInstallSchemaTest"`. Expected: a compilation failure.
- [ ] **Step 3: Implement the entities, the DAOs (the minimal queries the test needs, which Task 5 extends) and `configureLatticeDatabase()`.** Then run `./gradlew :core:data:kspJvm` and commit the schema JSON. The seed runs in the `onCreate` callback through raw `INSERT` statements on the `SQLiteConnection`.
- [ ] **Step 4: Run the test and confirm it passes.** Use the same command. Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(data): schema v1 and seed trackers`.

### Task 4: The encrypted Android database

**Files:**
- Create: `core/data/src/androidMain/.../db/DatabaseKeyStore.kt` and `core/data/src/androidMain/.../db/DatabaseBuilder.android.kt`
- Modify: `gradle/libs.versions.toml` (add `net.zetetic:sqlcipher-android`, the latest 4.x on Maven Central, and `androidx.sqlite:sqlite`), `core/data/build.gradle.kts`, `di/DataKoinModule.kt` (`androidDataModule` binds `LatticeDatabase`)
- Test: `core/data/src/androidDeviceTest/.../db/EncryptedDatabaseTest.kt`

**Interfaces:**
- Consumes: `configureLatticeDatabase()` (Task 3).
- Produces:
  - `class DatabaseKeyStore(context: Context) { fun passphrase(): ByteArray }`. On the first call it creates a random 32-byte passphrase and wraps it with an Android Keystore AES-256-GCM key (alias `lattice_db_wrap`). It stores the IV and the ciphertext in `noBackupFilesDir/db.key` and returns the same bytes on every later call.
  - `fun LatticeDatabase.Companion.getDatabase(context: Context): LatticeDatabase`, a singleton that builds with `.openHelperFactory(SupportOpenHelperFactory(passphrase))` on top of `configureLatticeDatabase()`
  - `fun LatticeDatabase.Companion.closeAndReset()`, which Task 9's import uses

- [ ] **Step 1: Write the failing device test.** `EncryptedDatabaseTest` writes one entry through `getDatabase(context)` and calls `closeAndReset()`. It then checks two things. First, the first 16 bytes of `getDatabasePath("lattice.db")` are not `"SQLite format 3\u0000"`. Second, reopening through `getDatabase` reads the entry back.
- [ ] **Step 2: Run the test and confirm it fails.** Run `./gradlew :core:data:connectedAndroidDeviceTest` on a device. Expected: FAIL, because `getDatabase` is not defined.
- [ ] **Step 3: Implement `DatabaseKeyStore` and the Android builder.** Call `System.loadLibrary("sqlcipher")` before the first open. **Fallback** (recorded in the spec's "My calls"): if Room 2.8.4 refuses `openHelperFactory` while room-runtime KMP is in use, stop and report it with the error. Do not switch to plain SQLite silently.
- [ ] **Step 4: Run the test and confirm it passes.** Use the same command. Expected: PASS. Also run `./gradlew :core:data:jvmTest` to confirm the JVM tests are unaffected.
- [ ] **Step 5: Commit** with the message `feat(data): SQLCipher-encrypted database on Android`.

### Task 5: Repositories (journal, people, trackers)

**Files:**
- Create: `core/data/src/commonMain/.../repository/{JournalRepository,PeopleRepository,TrackerRepository}.kt` and `core/data/src/commonMain/.../di/DataKoinModule.kt` (`commonDataModule`)
- Modify: `db/dao/*.kt` (add the queries below)
- Test: `core/data/src/jvmTest/.../repository/{JournalRepositoryTest,PeopleRepositoryTest,TrackerRepositoryTest}.kt` and `core/data/src/jvmTest/.../di/DataKoinModuleTest.kt`

**Interfaces:**
- Consumes: `TokenParser`, `Mood` (Task 2); the DAOs and `inMemoryTestDb()` (Task 3); `AppClock` (Task 1).
- Produces (domain models live in `com.lattice.core.data.model`):
  - `data class CheckInDraft(val mood: Mood, val taps: List<TrackerTap>, val with: List<WithPerson>, val note: String)`
  - `data class TrackerTap(val trackerId: Long, val value: Double?)`
  - `data class WithPerson(val personId: Long, val mode: ContactMode?)`
  - `data class EntryDraft(val text: String, val mood: Mood?, val occurredAt: Instant)`
  - `data class TrackerUse(val trackerId: Long, val tag: String, val emoji: String, val value: Double?, val source: EventSource)` and `data class PersonRef(val id: Long, val displayName: String)`. `EntryKind`, `TrackerKind` and `EventSource` are the Task 3 enums.
  - `data class TimelineItem(val id: Long, val kind: EntryKind, val occurredAt: Instant, val localDate: LocalDate, val mood: Mood?, val text: String, val trackers: List<TrackerUse>, val withPeople: List<PersonRef>, val mentioned: List<PersonRef>)`
  - `JournalRepository(db, clock)`:
    - `suspend fun saveCheckIn(draft: CheckInDraft): DataResult<Long>`
    - `suspend fun saveEntry(id: Long?, draft: EntryDraft): DataResult<Long>`
    - `suspend fun delete(id: Long): DataResult<Unit>`
    - `fun timeline(): Flow<List<TimelineItem>>`, newest first
    - `fun item(id: Long): Flow<TimelineItem?>`
    - `suspend fun unknownHandles(text: String): Set<String>`
  - `PeopleRepository(db, journal, clock)`:
    - `fun people(): Flow<List<PersonSummary>>`, where `PersonSummary(id, displayName, handle, lastWith: LocalDate?)` is sorted by `lastWith` descending with nulls last, then by name
    - `suspend fun create(displayName: String, handle: String): DataResult<Long>`
    - `suspend fun rename(id: Long, displayName: String, newHandle: String): DataResult<Unit>`
    - `suspend fun setArchived(id: Long, archived: Boolean)`
    - `suspend fun delete(id: Long): DataResult<Unit>`
    - `fun page(id: Long): Flow<PersonPage?>`, where `PersonPage(person, handles, withHistory: List<TimelineItem>, mentionedIn: List<TimelineItem>, lastWith: LocalDate?)`
  - `TrackerRepository(db)`:
    - `fun board(): Flow<List<TrackerEntity>>`, which returns trackers with `on_board` set and not archived, by `board_order`
    - `fun all(): Flow<List<TrackerEntity>>`
    - `suspend fun upsert(t: TrackerEntity)`
    - `suspend fun reorder(ids: List<Long>)`
    - `suspend fun setArchived(id: Long, archived: Boolean)`
    - `suspend fun ensureTags(tags: Collection<String>): Map<String, Long>`, which creates unknown tags as `toggle` with `on_board = 0` (or `value` when a value was written)

Rules the implementer cannot infer:
- `localDate` is computed once, at write time, from `clock.timeZone()`, and stored. It is never recomputed on read.
- `saveEntry` and `saveCheckIn` run in one transaction:
  1. Write the entry row.
  2. Delete the `source = text` tracker events, the mentions and the contexts.
  3. Parse the text and re-insert them.
  - Mentions of unknown handles are skipped and stay in the text.
  - Tap events and contacts are written only by `saveCheckIn` and are never touched when an entry's text is re-parsed.
- Editing a check-in's note goes through `saveEntry(id, …)` with the check-in's existing mood, and its taps and contacts stay.
- `PeopleRepository.create` rebuilds the mentions for every entry whose text contains `@<handle>`. This links old entries once the person exists.
- `rename` keeps the old handle as a non-primary row in `person_handles`.
- `create` and `rename` reject a handle that another person already holds, with `ValidationError.InvalidInput`.
- `lastWith` comes only from `entry_contacts`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// JournalRepositoryTest (FixedAppClock, inMemoryTestDb, sam created as @sam)
@Test fun mentionIsNeverContact() = runTest {
    journal.saveEntry(null, EntryDraft("Thinking about @sam", null, clock.now()))
    val page = people.page(samId).first()!!
    assertEquals(1, page.mentionedIn.size); assertTrue(page.withHistory.isEmpty()); assertNull(page.lastWith)
}
@Test fun withTapIsContact() = runTest {
    journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), listOf(WithPerson(samId, ContactMode.CALL)), ""))
    assertEquals(clock.today(), people.page(samId).first()!!.lastWith)
}
@Test fun localDateIsFixedAtWriteTime() = runTest {
    // 2026-12-05T03:30Z written in America/Chicago is 2026-12-04
    val id = (chicagoJournal.saveCheckIn(draft) as DataResult.Success).data
    assertEquals(LocalDate(2026, 12, 4), utcJournal.item(id).first()!!.localDate)  // same db, UTC clock
}
@Test fun editRebuildsTextDerivedRowsOnly() = runTest {
    val id = ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, 0.0), listOf(TrackerTap(walkId, null)), listOf(WithPerson(samId, null)), "@sam #coffee(2) +work")))
    journal.saveEntry(id, EntryDraft("just tired", Mood(0.0, 0.0), clock.now()))
    val item = journal.item(id).first()!!
    assertEquals(listOf("walk"), item.trackers.map { it.tag }); assertTrue(item.mentioned.isEmpty())
    assertEquals(listOf(samId), item.withPeople.map { it.id })
}
@Test fun unknownTrackerTagIsCreatedOffBoard() = runTest {
    journal.saveEntry(null, EntryDraft("#sauna(20)", null, clock.now()))
    val sauna = trackers.all().first().single { it.tag == "sauna" }
    assertFalse(sauna.onBoard); assertEquals(TrackerKind.VALUE, sauna.kind)
}
// PeopleRepositoryTest
@Test fun creatingPersonLinksEarlierMentions() { /* an entry "@jo" saved first; create("Jo","jo"); page.mentionedIn.size == 1 */ }
@Test fun renamedHandleKeepsOldMentions() { /* an entry "@sam"; rename(samId,"Sam K","samk"); a new entry "@samk"; mentionedIn.size == 2 */ }
@Test fun duplicateHandleRejected() { /* create("Other","sam") is DataResult.Error with ValidationError.InvalidInput */ }
@Test fun deletePersonKeepsEntryText() { /* delete(samId); the entry text is still "@sam ..."; the entry still exists */ }
// TrackerRepositoryTest
@Test fun reorderPersists() { /* reorder(reversed ids); board() order is reversed */ }
@Test fun archivedTrackerLeavesBoardButKeepsHistory() { /* the event row still resolves its tag in the timeline */ }
```

`DataKoinModuleTest` calls `commonDataModule.verify(extraTypes = listOf(LatticeDatabase::class))`.

- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :core:data:jvmTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement the three repositories and the DAO queries.** `timeline()` is one `@Transaction` query that returns `EntryEntity` with `@Relation`s, mapped to `TimelineItem`.
- [ ] **Step 4: Run the tests and confirm they pass.** Run `./gradlew :core:data:jvmTest :core:data:compileCommonMainKotlinMetadata`. Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(data): journal, people and tracker repositories`.

### Task 6: The check-in screen

**Files:**
- Create: `features/journal/build.gradle.kts` (KMP + CMP, as hangr's `features/stats`) and `features/journal/src/commonMain/.../checkin/{CheckInViewModel,CheckInScreen,CheckInUiState}.kt`, `features/journal/src/commonMain/.../JournalNavigation.kt`, `features/journal/src/commonMain/.../di/JournalKoinModule.kt`
- Create: `core/ui/src/commonMain/.../components/MoodFaces.kt` (a row of five face buttons, used again by the timeline)
- Modify: `shared/.../App.kt` (the NavHost, with the bottom bar Journal, People and Settings, where Journal is the start), `app/src/main/res/xml/shortcuts.xml` and `MainActivity.kt` (the "Check in" launcher shortcut opens `CheckInDestination`)
- Test: `features/journal/src/jvmTest/.../checkin/CheckInViewModelTest.kt` and `features/journal/src/jvmTest/.../di/JournalKoinModuleTest.kt`

**Interfaces:**
- Consumes: `JournalRepository.saveCheckIn`, `TrackerRepository.board()`, `PeopleRepository.people()`, `Face`, `EnergyStep`, `Mood` (Tasks 2 and 5).
- Produces:
  - `@Serializable data class CheckInDestination(val face: Face? = null)`
  - `fun NavGraphBuilder.checkInScreen(onDone: () -> Unit)`
  - `CheckInViewModel(journal, trackers, people)` with the methods `selectFace(Face)`, `selectEnergy(EnergyStep?)`, `tapTracker(id)`, `setTrackerValue(id, Double?)`, `toggleWith(personId)`, `setMode(personId, ContactMode?)`, `setNote(String)` and `save()`
  - `CheckInUiState(face: Face?, energy: EnergyStep?, board: List<BoardTracker>, people: List<PersonChip>, note: String, canSave: Boolean, saved: Boolean)`

Behavior:
- `canSave` is true as soon as a face is chosen. Energy, trackers, people and the note are all optional.
- Opening with `face` preselected, from the timeline's face row or the shortcut, makes the fastest path one tap plus Save.
- A `toggle` tracker flips on and off.
- A `count` tracker adds 1 per tap and shows the count. A long press resets it.
- A `value` tracker opens a numeric field and saves `value`. Clearing the field removes the tap.
- A person chip toggles "with" with mode `null`. Once a chip is selected it shows three optional mode chips (in person, call, messages).
- The people row shows the 8 most recent from `people()` (non-archived), and a "more" chip opens the full list.
- The note field is collapsed until tapped.

- [ ] **Step 1: Write the failing tests.** These go in `CheckInViewModelTest`, using fakes over `inMemoryTestDb()` or the real repositories with a `FixedAppClock`.
  - `cannotSaveWithoutFace`: `canSave == false` initially, and `true` after `selectFace(GOOD)`.
  - `saveWritesMoodOnly`: select GOOD, then save. The stored item has `Mood(0.5, null)` and no trackers or people, and `saved == true`.
  - `countTrackerAccumulates`: tap coffee three times, then save. The single event has `value == 3.0`.
  - `withModeStored`: `toggleWith(sam)` and `setMode(sam, IN_PERSON)`, then save. The contact mode is `IN_PERSON`.
  - `energyStepMapsToFixedPoint`: `selectEnergy(LOW)` gives a stored energy of `-1.0`.

`JournalKoinModuleTest` calls `journalModule.verify()` with the core/data types as `extraTypes`.
- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :features:journal:jvmTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement the ViewModel, the screen, the navigation wiring and the shortcut.**
- [ ] **Step 4: Run the tests and confirm they pass.** Run `./gradlew :features:journal:jvmTest assembleDebug`. Expected: PASS. Then, on the device: launch the shortcut, tap a face and save. Time it with a stopwatch from the tap on the launcher; it must take under 5 s.
- [ ] **Step 5: Commit** with the message `feat(journal): check-in screen and launcher shortcut`.

### Task 7: The timeline and the entry editor

**Files:**
- Create: `features/journal/src/commonMain/.../timeline/{TimelineViewModel,TimelineScreen}.kt` and `features/journal/src/commonMain/.../entry/{EntryEditorViewModel,EntryEditorScreen,MoodGrid,TokenHighlighting}.kt`
- Modify: `JournalNavigation.kt`, `JournalKoinModule.kt`
- Test: `features/journal/src/jvmTest/.../timeline/TimelineViewModelTest.kt`, `features/journal/src/jvmTest/.../entry/EntryEditorViewModelTest.kt` and `features/journal/src/commonTest/.../entry/TokenHighlightingTest.kt`

**Interfaces:**
- Consumes: `JournalRepository` (`timeline`, `item`, `saveEntry`, `delete`, `unknownHandles`), `PeopleRepository.create`, `TokenParser` and `MoodFaces`.
- Produces:
  - `@Serializable object TimelineDestination`
  - `@Serializable data class EntryEditorDestination(val id: Long? = null)`
  - `fun tokenSpans(text: String): List<TokenSpan>`, where `TokenSpan(start: Int, endExclusive: Int, kind: TokenKind)` uses the same scanning rules as `TokenParser`. Add `TokenParser.scan(text): List<TokenSpan>` in core/data and have `parse` build on it, so the rules live in one place.
  - `TimelineUiState(days: List<DaySection>)`, where `DaySection(date: LocalDate, averageValence: Double?, items: List<TimelineItem>)`

Behavior:
- **Timeline:**
  - The `MoodFaces` row sits on top; tapping a face navigates to `CheckInDestination(face)`. A FAB "Write" opens the editor.
  - Items are grouped by `localDate`, newest first. Each day header shows the face nearest to that day's average valence.
  - Tapping a check-in opens it in the editor, where only the note, time and mood are editable.
- **Editor:**
  - The text field highlights tokens by kind.
  - The mood grid is optional: a 2D pad, valence on x and energy on y, with a "clear" action.
  - The time defaults to now and can be edited (date and time pickers), for back-dating.
  - Save is enabled when the text is non-blank or a mood is set.
  - If `unknownHandles(text)` is non-empty on save, the entry saves first. Then a sheet lists each unknown handle with "Add as person" (name prefilled from the handle, editable) or "Not now".
  - Delete sits behind a confirm dialog.

- [ ] **Step 1: Write the failing tests**
  - `TokenHighlightingTest.spansMatchParser`: for `"@sam #coffee(2) +work ~home"`, the spans are four, in order and of kinds `PERSON, TRACKER, CONTEXT, PLACE`, and the tracker span covers `#coffee(2)` including its parentheses.
  - `TimelineViewModelTest.groupsByLocalDateNewestFirst`: two entries on 12-03 and one on 12-04 give `days.map { it.date } == [12-04, 12-03]`, and the 12-03 average is the mean of its two valences.
  - `EntryEditorViewModelTest.unknownHandlePromptsAfterSave`: saving `"met @jo"` stores the entry and sets `pendingNewPeople == setOf("jo")`. Then `addPerson("jo", "Jo")` makes the entry's `mentioned` contain Jo.
  - `EntryEditorViewModelTest.editingCheckInKeepsTaps`: open a check-in that has a walk tap and change its note. Walk stays.
  - `EntryEditorViewModelTest.cannotSaveEmpty`: blank text and no mood give `canSave == false`.
- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :features:journal:jvmTest :core:data:jvmTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement `TokenParser.scan`, refactor `parse` onto it, and build the screens.** The Task 2 tests must still pass.
- [ ] **Step 4: Run the tests and confirm they pass.** Use the same command. Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(journal): timeline and entry editor with token highlighting`.

### Task 8: The people list and pages

**Files:**
- Create: `features/people/build.gradle.kts` and `features/people/src/commonMain/.../{PeopleListViewModel,PeopleListScreen,PersonViewModel,PersonScreen,PersonEditDialog,PeopleNavigation}.kt`, `features/people/src/commonMain/.../di/PeopleKoinModule.kt`
- Modify: `shared/.../App.kt`, `app/.../di/AppKoinModule.kt`
- Test: `features/people/src/jvmTest/.../PeopleListViewModelTest.kt`, `PersonViewModelTest.kt` and `di/PeopleKoinModuleTest.kt`

**Interfaces:**
- Consumes: `PeopleRepository` (all of it) and `TimelineItem`.
- Produces: `@Serializable object PeopleDestination`, `@Serializable data class PersonDestination(val id: Long)` and `fun NavGraphBuilder.peopleGraph(onOpenEntry: (Long) -> Unit, navController: NavController)`.

Behavior:
- **List:** people sorted as `people()` returns them, each row showing the name, `@handle` and "last with: <date>" (or "no check-ins with them yet"). Archived people sit in a collapsed "Archived" section. A FAB adds a person.
- **Add and edit dialog:**
  - The name and handle fields are required.
  - The handle is prefilled from the name: lowercase, letters, digits and `_`.
  - A duplicate handle shows an inline error.
- **Page:**
  - The header shows the name, the primary handle, other handles as "also @…", and "last with".
  - Two tabs: "With" (`withHistory`) and "Mentioned" (`mentionedIn`), each a list of timeline items that opens the editor.
  - The overflow menu offers edit, archive or unarchive, and delete (with a confirm whose copy says the entries are kept).
  - Phase 2 adds details, dates and gift ideas, so Phase 1 shows **no** placeholder sections for them.

- [ ] **Step 1: Write the failing tests**
  - `PeopleListViewModelTest.archivedSeparated`: one active person and one archived person give `active.size == 1` and `archived.size == 1`.
  - `PeopleListViewModelTest.handleSuggestedFromName`: `"Zoë Ann"` suggests `"zoëann"`.
  - `PersonViewModelTest.duplicateHandleShowsError`: saving the handle `sam` for another person gives `editError == HandleTaken`.
  - `PersonViewModelTest.tabsSeparateWithFromMentioned`: one check-in with Sam and one entry mentioning `@sam` give `with.size == 1` and `mentioned.size == 1`.
- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :features:people:jvmTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement the screens, the ViewModels and the navigation.** Add `peopleModule` to `allModules`.
- [ ] **Step 4: Run the tests and confirm they pass.** Run `./gradlew :features:people:jvmTest test`. Expected: PASS, including `AppKoinGraphTest`.
- [ ] **Step 5: Commit** with the message `feat(people): people list and person pages`.

### Task 9: Export, import and tracker settings

**Files:**
- Create: `core/data/src/commonMain/.../backup/{BackupCodec,BackupDocument,BackupRepository}.kt` and `db/dao/BackupDao.kt`
- Create: `features/settings/build.gradle.kts` and `features/settings/src/commonMain/.../{SettingsScreen,TrackerBoardEditor,TrackerBoardViewModel,DataScreen,DataViewModel,SettingsNavigation}.kt`, `features/settings/src/commonMain/.../di/SettingsKoinModule.kt`
- Create: `app/src/main/kotlin/com/lattice/data/DocumentIo.kt` (SAF `CreateDocument` and `OpenDocument` launchers, passed to `App()` as lambdas)
- Test: `core/data/src/jvmTest/.../backup/BackupCodecTest.kt`, `features/settings/src/jvmTest/.../TrackerBoardViewModelTest.kt` and `di/SettingsKoinModuleTest.kt`

**Interfaces:**
- Consumes: every DAO (Task 3), `AppClock`, `TrackerRepository` (Task 5) and `closeAndReset()` (Task 4).
- Produces:
  - `@Serializable data class BackupDocument(val app: String = "lattice", val formatVersion: Int = 1, val exportedAt: Instant, val entries: List<…>, val trackers: List<…>, val trackerEvents: List<…>, val people: List<…>, val personHandles: List<…>, val contacts: List<…>, val mentions: List<…>, val contexts: List<…>)`. It has one `@Serializable` row DTO per table, with the same fields as the entities and the IDs preserved.
  - `object BackupCodec { fun encode(doc: BackupDocument): ByteArray; fun decode(bytes: ByteArray): BackupDocument }`. `decode` throws `BackupFormatException(reason)` for unparseable JSON, `app != "lattice"` or `formatVersion > 1`.
  - `BackupRepository(db, clock)`: `suspend fun snapshot(): BackupDocument` and `suspend fun replaceAll(doc: BackupDocument): DataResult<Unit>`. `replaceAll` runs in one transaction: it deletes every table's rows, then inserts in FK order.
  - `DataViewModel` with `export(write: suspend (ByteArray) -> Unit)` and `import(bytes: ByteArray)`. The import confirm dialog says it replaces everything and shows the counts in the file.
  - `TrackerBoardViewModel`: `add`, `edit` (label, emoji, kind, unit, on board), `reorder` and `archive`.

Exported filename: `lattice-export-<yyyy-MM-dd>.json`. The Data screen states that the file is not encrypted and should be stored somewhere private.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun roundTripPreservesEverything() = runTest {
    seedOneOfEverything(db)              // a check-in with a tap, a contact and a note with tokens; a person with 2 handles
    val doc = backup.snapshot()
    val fresh = inMemoryTestDb(); BackupRepository(fresh, clock).replaceAll(BackupCodec.decode(BackupCodec.encode(doc)))
    assertEquals(doc.copy(exportedAt = Instant.DISTANT_PAST), BackupRepository(fresh, clock).snapshot().copy(exportedAt = Instant.DISTANT_PAST))
}
@Test fun rejectsFutureVersionWithoutTouchingData() = runTest {
    val before = backup.snapshot()
    val bytes = BackupCodec.encode(before).decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":2").encodeToByteArray()
    assertFailsWith<BackupFormatException> { BackupCodec.decode(bytes) }
    assertEquals(before.entries, backup.snapshot().entries)
}
@Test fun rejectsOtherApp() { /* "app":"hangr" -> BackupFormatException */ }
@Test fun importIsAtomic() = runTest {
    val before = backup.snapshot()
    val broken = before.copy(trackerEvents = before.trackerEvents + before.trackerEvents.first().copy(id = 999, trackerId = 424242))  // FK violation
    assertIs<DataResult.Error>(backup.replaceAll(broken))
    assertEquals(before.copy(exportedAt = Instant.DISTANT_PAST), backup.snapshot().copy(exportedAt = Instant.DISTANT_PAST))
}
```

`TrackerBoardViewModelTest` covers two cases. In `reorderUpdatesBoard`, the board order follows the drag result. In `cannotAddDuplicateTag`, adding `coffee` again gives `error == TagTaken`.
- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :core:data:jvmTest :features:settings:jvmTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement the codec, the repository, the settings screens and the SAF wiring.** After a successful import in the app, call `closeAndReset()` and recreate the activity, as hangr's restore does, so that no stale Flows survive.
- [ ] **Step 4: Run the tests and confirm they pass.** Run `./gradlew :core:data:jvmTest :features:settings:jvmTest test assembleDebug`. Expected: PASS. Then, on the device: export, add a check-in, import the file, and confirm that the added check-in is gone and everything else is present.
- [ ] **Step 5: Commit** with the message `feat: export/import and tracker board settings`.

### Task 10: Automatic local backup

**Files:**
- Create: `app/src/main/kotlin/com/lattice/backup/{BackupWorker,BackupScheduler,BackupFolderStore}.kt`
- Modify: `features/settings/.../DataScreen.kt` and `DataViewModel.kt` (the "Automatic backup folder" picker and the "last backup" line), `app/.../di/AppKoinModule.kt`, and `LatticeApp.kt` (`workManagerFactory()`, plus the manifest removal of `WorkManagerInitializer`, as in hangr)
- Test: `app/src/test/.../backup/BackupRetentionTest.kt`

**Interfaces:**
- Consumes: `BackupRepository.snapshot()` and `BackupCodec.encode` (Task 9), and `AppClock`.
- Produces:
  - `interface AutoBackupSettings { val folderUri: Flow<String?>; val lastBackup: Flow<Instant?>; suspend fun setFolder(uri: String?) }`, declared in `features/settings` commonMain and implemented by `BackupFolderStore` in `app`, which persists in a small DataStore and takes the persistable URI permission
  - `BackupWorker`, a periodic job every 24 h with the battery-not-low constraint
  - `fun filesToDelete(names: List<String>, keep: Int = 7): List<String>`

Behavior:
- Turning the feature on means picking a folder with `OpenDocumentTree`. The worker writes `lattice-backup-<yyyy-MM-dd>.json` there, overwriting the same day's file, and then deletes all but the newest 7 `lattice-backup-*.json` files. It never touches other files.
- If the URI permission has been lost, the worker clears the folder and the Data screen shows "Backup folder no longer available — choose it again".

- [ ] **Step 1: Write the failing tests.** `BackupRetentionTest` covers three cases:
  - `keepsNewestSeven`: 9 dated names give the two oldest.
  - `ignoresForeignFiles`: `notes.txt` and `lattice-export-2026-01-01.json` are never returned.
  - `fewerThanKeep`: 3 names give an empty list.
- [ ] **Step 2: Run the tests and confirm they fail.** Run `./gradlew :app:testDebugUnitTest --tests "*BackupRetentionTest"`. Expected: a compilation failure.
- [ ] **Step 3: Implement the worker, the scheduler, the folder store and the Data screen section.**
- [ ] **Step 4: Run the tests and confirm they pass.** Use the same command. Then run the full verification command from Global Constraints, and `iosCompileCheck -Pkotlin.native.enableKlibsCrossCompilation=true`. Expected: all PASS. Then, on the device: pick a folder, trigger the worker through `adb shell cmd jobscheduler run -f com.lattice <jobId>` or the WorkManager test hook, and confirm that the file appears.
- [ ] **Step 5: Commit** with the message `feat: automatic daily local backup to a chosen folder`.

---

## Decisions this plan makes that the owner should check

- **The place token is `~place`**, as in `~cafe_luna`. A multi-word place uses `_`. The spec named a place token without a syntax.
- **Check-ins and entries share one `entries` table**, with `kind` telling them apart. A check-in's note is parsed for tokens just like an entry's text.
- **An unknown `@handle` is not auto-created.** You are asked after saving, and the mention links later if you add the person. **An unknown `#tag` is auto-created** as an off-board tracker.
- **Renamed handles stay as aliases**, so old text keeps linking.
- **Export files are plain JSON**, with a warning on the screen. An encrypted export is a possible later addition.
- **The automatic backup (Task 10) is in Phase 1**, although the spec's phase list leaves it out. It protects your data from the first day of real use. Drop Task 10 if you prefer.
- **The default tracker board:** sleep (h), coffee, alcohol, exercise, walk, outside, work, reading, gaming, cooking, cleaning and meds.
- **The person page has no "mood around them" in Phase 1.** It is an insight, so it arrives in Phase 3 under the honesty rules.
- **The applicationId is `com.lattice`.** Check that it does not clash with the archived old Lattice if that app is still installed.
