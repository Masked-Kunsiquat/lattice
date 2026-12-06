# Lattice Phase 2 (people memory) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn a person's page into a memory (details, dates, gifts, relationships, stay in touch), add a daily digest and an optional check-in reminder, and let Gemini Nano suggest details from entries. Every feature also works without Nano.

**Architecture:**
- **Data.** Room goes to version 2 with one written migration. There are three new repositories in `core/data`:
  - `PersonMemoryRepository`: categories, details, dates, gifts.
  - `RelationshipRepository`: labels and links.
  - `ReminderRepository`: stay in touch, snoozes, and today's plan.
- **Pure logic.** All reminder maths is pure, in `core/data/.../reminders`, and runs on the JVM. Android adds only WorkManager workers, receivers and notifications in `app`.
- **Nano.** A new KMP module, `core/ai`, holds the platform-neutral Nano types (copied from hangr), the `DetailSuggester` interface, the prompt and the grounding filter. The ML Kit implementation lives in `app`.
- **UI.** New UI is written as stateless `…Content` composables, so headless Compose tests on the `jvm` target can drive them without Koin.

**Tech Stack:**
- Kotlin 2.4.21, Compose Multiplatform 1.12.2 (material3 1.9.0).
- Room KMP 2.8.4 plus room-testing, kotlinx-datetime 0.8.0, Koin 4.2.2.
- WorkManager 2.10.0, DataStore Preferences 1.3.0.
- ML Kit `genai-prompt 1.0.0-beta5` and `genai-schema-compiler 1.0.0-alpha2` (KSP 2.3.14).

**Spec:** `docs/superpowers/specs/2026-12-04-lattice-phase-2-people-memory-design.md`. The parent spec is `docs/superpowers/specs/2026-12-04-lattice-design.md`, and project rules are in `CLAUDE.md`.

## Global Constraints

- **AppClock is the only clock.**
  - Read now and today through `AppClock` (`com.lattice.core.data.time`), never `Clock.System`, `currentSystemDefault()`, `System.currentTimeMillis()`, `Instant.now()`, `LocalDate(Time).now()`, `java.util.Date(`, `Calendar.getInstance` or `SystemClock.`.
  - CI's `clock-reads` job enforces this. Workers and receivers inject `AppClock` too.
- **Repositories** return `DataResult<T>` (via `dataCall`) and rethrow `CancellationException`.
- **Destructive actions** go through an `AlertDialog` confirmation.
- **Copy rules.**
  - Copy never says "causes" or "makes you".
  - There are no judgements about people: no score, no vibe.
  - Phase 2 shows no insights.
- **A mention is never contact.**
  - Only `entry_contacts` (an explicit "with") resets stay in touch.
  - "Last with" is the entry's stored `local_date`.
- **Nothing is saved to a person without a tap.** Nano never writes facts: every kept suggestion's words come from the entry's own sentence.
- **Local only.**
  - There is no INTERNET permission and no analytics.
  - The merged manifest must not contain `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE` (Task 13 removes the ones ML Kit's transport library adds, and CI checks it).
- **Schema rules.**
  - `LatticeDatabase` is version 2, with `MIGRATION_1_2` and a committed `core/data/schemas/com.lattice.core.data.db.LatticeDatabase/2.json`. `1.json` is never edited.
  - `BACKUP_FORMAT_VERSION = 2`. The decoder still imports version 1 files, and exports always write version 2.
- **Built-in seeds** (fresh install and migration, identical):
  - categories `notes` "Notes" (sort 0), `likes` "Likes" (1), `dislikes` "Dislikes" (2);
  - labels `family` "Family" (0), `friend` "Friend" (1), `work` "Work" (2).
- **Defaults.**
  - The digest is off, at 19:00 (minute of day 1140).
  - The check-in reminder is off, at 21:00 (1260).
  - Suggestions are off.
  - A birthday's heads-up is 3 days; any other date's heads-up is 0 (the day itself).
  - Stay-in-touch weeks range from 1 to 52.
  - Snooze durations are 1 day or 7 days, and so is Pause.
  - Nano gives 0–3 suggestions per person, for at most 3 people per entry.
- **Settings.** Notification and suggestion settings live in DataStore, not the database, and are not backed up. Snoozes are not backed up either.
- **Copied code.** Copied hangr files carry this header line: `// Copied from hangr (closet/app-android/<path>) on 2026-12-04; merge into a shared core/ai in Phase 5.`
- **Testing.**
  - Testing uses JVM tests and headless Compose UI tests (`runComposeUiTest`, `jvm` target). There is no emulator.
  - Device tests are written but run only in the end-of-phase smoke test, on the owner's phone in the debug app (`com.lattice.debug`).
- **Gradle.**
  - Always pass `--max-workers=2` and run one Gradle job at a time.
  - Run `./gradlew --stop` after a batch.
  - Every non-`app` module targets `android`, `jvm`, `iosArm64` and `iosSimulatorArm64`, and has a `test` lifecycle task.
- **Verification.**
  - The CLAUDE.md verification command must pass before the final PR.
  - The task that adds `core/ai` extends that command with `:core:ai:jvmTest :core:ai:compileCommonMainKotlinMetadata`.

## Review Focus

1. **The digest after a time-zone or DST change, a late worker, or a re-enqueue on app start.** The owner expects exactly one digest a day, near the chosen local time: never two, and never a skipped day because the app was opened after the slot but before the delayed worker ran. *Pinned by `nextRun` and `decideDigest` tests in Task 5.*
2. **A snooze or notification action for an item that no longer exists** (the person or date was deleted while the notification was showing). The owner expects nothing to happen, no crash, and the item gone from Today. *Pinned in Task 5 (`snoozeOfDeletedItemIsNoOp`, `sweepDropsOrphanAndPastSnoozes`) and Task 12 (the receiver ignores unknown keys).*
3. **Importing an export.** A v1 file (no new tables), or a v2 file missing a built-in, must leave Notes/Likes/Dislikes and Family/Friend/Work present exactly once, with nothing else changed. *Pinned in Task 2.*
4. **A detail whose source entry was edited or deleted.** The owner expects the detail's text to stay as saved. The "from your entry" link opens the entry if it exists, and disappears once the entry is deleted. *Pinned in Task 3 (repository) and Task 6 (UI).*
5. **A very long entry, or one with many people, sent to Nano.** The owner expects a bounded request, a plain "too long" message (not a crash or a hang), and the entry staying saved. *Pinned in Task 14 (`capsPeopleAndSentences`, `failureShowsReasonAndKeepsEntry`).*

---

## File map

```
core/data/src/commonMain/kotlin/com/lattice/core/data/
  db/entities/MemoryEntities.kt         NEW  categories, details, dates, gifts
  db/entities/RelationshipEntities.kt   NEW  labels, person_labels, person_links
  db/entities/ReminderEntities.kt       NEW  stay_in_touch, snoozes
  db/Enums.kt, db/Converters.kt         MOD  GiftStatus
  db/Migrations.kt                      NEW  MIGRATION_1_2, seedPeopleMemory()
  db/LatticeDatabase.kt                 MOD  version 2, entities, DAOs, migrations, seed on create
  db/dao/MemoryDao.kt, RelationshipDao.kt, ReminderDao.kt   NEW
  db/dao/BackupDao.kt, JournalDao.kt    MOD
  backup/BackupDocument.kt, BackupCodec.kt, BackupRepository.kt   MOD  format 2
  model/MemoryModels.kt                 NEW
  repository/PersonMemoryRepository.kt, RelationshipRepository.kt, ReminderRepository.kt   NEW
  reminders/DateMath.kt, ReminderPlanner.kt, DigestRules.kt, DigestText.kt   NEW (pure)
  settings/ReminderSettings.kt, SuggestionSettings.kt   NEW  interfaces
  di/DataKoinModule.kt                  MOD
core/data/src/jvmMain/.../testing/InMemorySettings.kt   NEW  fakes for any module's tests
core/data/schemas/.../2.json            NEW (generated)
core/ai/                                NEW KMP module (com.lattice.core.ai)
features/people/   PersonScreen + sections, dialogs, CategoriesScreen, LabelsScreen, TodayScreen, list filter
features/journal/  entry/read/EntryScreen + EntryViewModel + suggestion card; editor returns to it
features/settings/ RemindersScreen, SuggestionsScreen, NotificationAccess
shared/App.kt      MOD  routes, App(notifications = …), AppShortcut.TODAY
app/  ai/ (ML Kit), reminders/ (DataStore, schedulers, workers, receivers, notifications), manifest, ksp
```

---

### Task 1: Schema version 2 and the migration

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/entities/MemoryEntities.kt`, `RelationshipEntities.kt`, `ReminderEntities.kt`, `db/Migrations.kt`, `db/dao/MemoryDao.kt`, `db/dao/RelationshipDao.kt`, `db/dao/ReminderDao.kt`
- Modify: `db/LatticeDatabase.kt`, `db/Enums.kt`, `db/Converters.kt`, `core/data/build.gradle.kts` (jvmTest: `libs.room.testing`)
- Generated, commit: `core/data/schemas/com.lattice.core.data.db.LatticeDatabase/2.json`
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/db/MigrationTest.kt`, `FreshInstallSchemaTest.kt` (extend); `core/data/src/androidDeviceTest/.../EncryptedDatabaseTest.kt` (extend; not run until the smoke test)

**Interfaces:**
- Produces these tables. All ids are `@PrimaryKey(autoGenerate = true) Long`. Times are epoch-ms `Long` and dates are ISO `String`. Every `person_id` FK is CASCADE, and every FK column is indexed.
  - `detail_categories(id, name TEXT, builtin_key TEXT NULL UNIQUE, sort_order INT, hidden BOOL)` → `DetailCategoryEntity`
  - `person_details(id, person_id FK CASCADE, category_id FK→detail_categories CASCADE, text, source_entry_id FK→entries SET NULL NULL, created_at, updated_at)` → `PersonDetailEntity`
  - `person_dates(id, person_id, label, month INT, day INT, year INT NULL, repeats_yearly BOOL, heads_up_days INT NULL, created_at)` → `PersonDateEntity`. `heads_up_days` null means no reminder.
  - `gifts(id, person_id, text, occasion NULL, status TEXT, bought_on TEXT NULL, given_on TEXT NULL, created_at, updated_at)` → `GiftEntity`, with `status: GiftStatus`
  - `relationship_labels(id, name, builtin_key NULL UNIQUE, sort_order)` → `RelationshipLabelEntity`
  - `person_labels(person_id FK CASCADE, label_id FK CASCADE, PK(person_id,label_id))` → `PersonLabelEntity`
  - `person_links(id, person_a FK CASCADE, person_b FK CASCADE, label_a_to_b, label_b_to_a, UNIQUE(person_a, person_b))` → `PersonLinkEntity`
    - `label_a_to_b` is what **b** is to **a**: it is shown next to b's name on a's page. `label_b_to_a` is what a is to b.
    - Rows are stored with `person_a < person_b`.
  - `stay_in_touch(person_id PK FK CASCADE, every_weeks INT, enabled_at)` → `StayInTouchEntity`
  - `snoozes(item_key TEXT PK, until TEXT)` → `SnoozeEntity`
- Produces `enum class GiftStatus { @SerialName("idea") IDEA, @SerialName("bought") BOUGHT, @SerialName("given") GIVEN }` and its converters (lowercase, like the others).
- Produces `val MIGRATION_1_2: Migration` and `internal fun seedPeopleMemory(connection: SQLiteConnection)`. Both `onCreate` and `MIGRATION_1_2` call the seed function, so fresh installs and upgrades seed identically.
- Produces the DAO accessors `memoryDao()`, `relationshipDao()` and `reminderDao()` on `LatticeDatabase`. Their query sets are whatever Tasks 2–5 need, and those tasks add the queries.

- [ ] **Step 1: Write the failing tests.**
  - `MigrationTest`, using `androidx.room.testing.MigrationTestHelper(schemaDirectoryPath = Path("schemas"), databasePath = <temp file>, driver = BundledSQLiteDriver(), databaseClass = LatticeDatabase::class)`:
    - `migratesV1WithDataIntact`: create v1 and insert one entry, one person with a handle, one contact and one mention through raw SQL. Then call `runMigrationsAndValidate(2, listOf(MIGRATION_1_2))`. Assert those rows still exist unchanged.
    - `migrationSeedsBuiltIns`: after migrating, `SELECT builtin_key, name, sort_order FROM detail_categories ORDER BY sort_order` returns `[(notes,Notes,0),(likes,Likes,1),(dislikes,Dislikes,2)]`, and labels return `[(family,Family,0),(friend,Friend,1),(work,Work,2)]`.
  - `FreshInstallSchemaTest`:
    - `seedsBuiltInCategoriesAndLabels` makes the same two assertions on `inMemoryTestDb()`.
    - `deletingEntryNullsDetailSource`: insert a detail with `source_entry_id`, delete the entry, and assert the detail exists with a null `source_entry_id`.
    - `deletingPersonCascadesMemory`: insert a person with one row in each new person-owned table, delete the person, and assert every table is empty except the seeds.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:data:jvmTest --tests 'com.lattice.core.data.db.*'`. Expected: they fail to compile, or fail on the version.
- [ ] **Step 3: Implement.**
  - Add the entities, enum and converters. Set `version = 2`.
  - Add `.addMigrations(MIGRATION_1_2)` in `configureLatticeDatabase()`, and call `seedPeopleMemory(connection)` in `onCreate` after `seedTrackers`.
  - Build once to export `2.json`. `MIGRATION_1_2`'s `CREATE TABLE` and `CREATE INDEX` statements must be copied verbatim from `2.json`'s `createSql` and `indices`, or validation fails.
  - Add the empty DAO interfaces.
- [ ] **Step 4: Extend `EncryptedDatabaseTest` with `migratesEncryptedV1ToV2`** (do not run it): an encrypted v1 file opened by the v2 build keeps its rows and gains the seeds.
- [ ] **Step 5: Run the tests and see them pass** (same command). Then run `./gradlew --max-workers=2 :core:data:compileCommonMainKotlinMetadata`.
- [ ] **Step 6: Commit** the entities, migration, DAOs, `2.json` and tests: `feat(data): schema v2 for people memory with migration from v1`. Also update CLAUDE.md's Room paragraph: version 2, `MIGRATION_1_2`, and the seeds.

---

### Task 2: Backup format 2

**Files:**
- Modify: `core/data/.../backup/BackupDocument.kt`, `BackupCodec.kt`, `BackupRepository.kt`, `db/dao/BackupDao.kt`
- Test: `core/data/src/jvmTest/.../backup/BackupCodecTest.kt`, plus a new `BackupRepositoryV2Test.kt`

**Interfaces:**
- Consumes the Task 1 entities.
- Produces `BACKUP_FORMAT_VERSION = 2` and new `BackupDocument` lists, appended in this order:
  - `detailCategories: List<DetailCategoryRow>`, `details: List<PersonDetailRow>`, `dates: List<PersonDateRow>`, `gifts: List<GiftRow>`;
  - `relationshipLabels: List<RelationshipLabelRow>`, `personLabels: List<PersonLabelRow>`, `personLinks: List<PersonLinkRow>`, `stayInTouch: List<StayInTouchRow>`.
  - Each row type mirrors its entity field for field, with values exactly as stored.
  - Snoozes are not exported.

- [ ] **Step 1: Write the failing tests.**
  - `roundTripsEveryV2Table`: a snapshot with one row per new table → encode → decode → `replaceAll` into a fresh DB → snapshot equals the original, apart from `exportedAt`.
  - `importsV1FileWithEmptyNewTables`: decode a v1 JSON fixture (the current format, `formatVersion: 1`) and assert the eight new lists are empty. Then `replaceAll`, and assert the built-in categories and labels each exist exactly once.
  - `v1FileContainingANewTableIsRejected`: a v1 file that has a `"details"` key → `BackupFormatException`.
  - `v2FileMissingABuiltInGetsItBack`: a v2 file whose `detailCategories` lacks `dislikes` imports, and afterwards `dislikes` "Dislikes" exists once.
  - `rejectsBrokenV2References`: each of these throws `BackupFormatException`:
    - a detail whose category is missing;
    - a detail whose person is missing;
    - a detail whose source entry is missing;
    - a link with `personA == personB`;
    - a duplicate `builtinKey`;
    - a gift status outside idea/bought/given;
    - a date with month 13 or day 32;
    - a `bought_on`/`given_on` that isn't a valid ISO date.
  - `exportsFormat2`: `snapshot()` has `formatVersion == 2`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:data:jvmTest --tests 'com.lattice.core.data.backup.*'`.
- [ ] **Step 3: Implement.**
  - **Decode.** For `formatVersion == 1`, if any of the eight new keys is present, reject the file as damaged. Otherwise add the eight keys as empty arrays to the `JsonObject` before `decodeFromJsonElement`. A v2 file requires every key.
  - **`replaceAll`.** Delete children before parents: details, dates, gifts, person_labels, links and stay_in_touch go before people; detail_categories and relationship_labels are deleted after details and person_labels. Insert parents first.
  - **Built-ins.** After the inserts, insert any missing built-in category or label (by `builtin_key`) with the default name and the next sort order.
  - **Snoozes.** Clear snoozes in the same transaction, because their keys refer to replaced ids.
- [ ] **Step 4: Run the tests and see them pass.**
- [ ] **Step 5: Commit**: `feat(backup): format 2 with people memory; v1 files still import`. Also update the CLAUDE.md Export paragraph: format 2, v1 import, and snoozes not exported.

---

### Task 3: PersonMemoryRepository (categories, details, dates, gifts)

**Files:**
- Create: `core/data/.../model/MemoryModels.kt`, `repository/PersonMemoryRepository.kt`, `reminders/DateMath.kt`
- Modify: `db/dao/MemoryDao.kt`, `di/DataKoinModule.kt` (`singleOf(::PersonMemoryRepository)`)
- Test: `core/data/src/jvmTest/.../repository/PersonMemoryRepositoryTest.kt`, `reminders/DateMathTest.kt`; extend `RepoFixture` with `memory`

**Interfaces:**
- Produces these models:
  - `DetailCategory(id: Long, name: String, builtinKey: String?, sortOrder: Int, hidden: Boolean)`
  - `Detail(id: Long, personId: Long, categoryId: Long, text: String, sourceEntryId: Long?, sourceDate: LocalDate?, createdAt: Instant, updatedAt: Instant)`. `sourceDate` is the source entry's `local_date`, and is null when there is no source.
  - `CategoryDetails(category: DetailCategory, details: List<Detail>)`, with the newest detail first.
  - `PersonDate(id, personId, label, month, day, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?)`, and `PersonDateView(date: PersonDate, next: LocalDate?, daysUntil: Int?, turns: Int?)`. `next` is null for a once-date in the past.
  - `Gift(id, personId, text, occasion: String?, status: GiftStatus, boughtOn: LocalDate?, givenOn: LocalDate?)`
  - `PersonMemory(dates: List<PersonDateView>, categories: List<CategoryDetails>, openGifts: List<Gift>, giftHistory: List<Gift>)`:
    - `dates` are sorted by `next` (nulls last);
    - `categories` are the visible ones only, in sort order;
    - `openGifts` are Idea and Bought, newest first;
    - `giftHistory` is Given, by `givenOn` descending with nulls last, then newest first.
- Produces `DateMath` (pure):
  - `fun nextOccurrence(month: Int, day: Int, year: Int?, repeatsYearly: Boolean, today: LocalDate): LocalDate?`. For a yearly Feb 29 in a non-leap year it returns Feb 28.
  - `fun isBirthday(label: String): Boolean`, a case-insensitive trimmed match on "birthday".
  - `fun defaultHeadsUp(label: String): Int`, which is 3 for a birthday and 0 otherwise.
- Produces `PersonMemoryRepository(db, clock)`:
  - `fun memory(personId: Long): Flow<PersonMemory>`
  - `fun categories(): Flow<List<DetailCategory>>` returns all categories, hidden included, in order.
  - `suspend fun addCategory(name: String): DataResult<Long>`, `renameCategory(id, name)`, `setCategoryHidden(id, hidden)`, `moveCategory(id, toIndex: Int)`, `deleteCategory(id)`. Deleting a built-in fails with `AppError.ValidationError.InvalidInput`.
  - `suspend fun detailCount(categoryId: Long): Int`, used by the delete confirmation.
  - `suspend fun addDetail(personId: Long, categoryId: Long, text: String, sourceEntryId: Long? = null): DataResult<Long>`, `editDetail(id, text, categoryId)`, `deleteDetail(id)`
  - `suspend fun addDate(personId, label, month, day, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?): DataResult<Long>`, `editDate(…same plus id)`, `deleteDate(id)`
  - `suspend fun addGift(personId, text, occasion: String?): DataResult<Long>`, `editGift(id, text, occasion)`, `setGiftStatus(id, status: GiftStatus)`, `setGiftDate(id, boughtOn: LocalDate?, givenOn: LocalDate?)`, `deleteGift(id)`
  - `suspend fun givenBefore(personId: Long): List<String>` returns the texts of up to the 3 most recent Given gifts, for the hint.
  - `suspend fun existingTexts(personId: Long): Set<String>` returns the lowercased, trimmed texts of the person's details and gifts, used for suggestion de-duplication.
- Its validation errors are all `AppError.ValidationError.InvalidInput` with a user-facing message:
  - blank text, name or label;
  - month outside 1..12, or a day invalid for the month (Feb 29 is allowed without a year);
  - a once-date without a year;
  - a Feb 29 with a non-leap year;
  - heads-up outside 0..30;
  - a duplicate category name (case-insensitive).

- [ ] **Step 1: Write the failing tests.**
  - `DateMathTest`:
    - `yearlyLaterThisYear`: Mar 14 with today Dec 4 2026 → 2027-03-14.
    - `yearlyToday`: today counts as next.
    - `feb29InNonLeapYearIsFeb28`: Feb 29 with today 2027-01-10 → 2027-02-28.
    - `feb29InLeapYear` → 2028-02-29.
    - `onceInPastIsNull`.
    - `acrossYearEnd`: Jan 1 with today Dec 30 2026 → 2027-01-01.
    - `defaultHeadsUpBirthdayIs3OthersZero`.
  - `PersonMemoryRepositoryTest`:
    - `detailKeepsItsTextWhenSourceEntryEdited`, and `detailSurvivesSourceDeletionWithNullLink`, which asserts that `sourceEntryId` and `sourceDate` become null.
    - `memoryShowsVisibleCategoriesInOrderNewestDetailFirst`, and `hiddenCategoryIsNotInMemory`.
    - `builtInCannotBeDeletedButCanBeRenamedAndHidden`, and `deletingCustomCategoryDeletesItsDetails`.
    - `moveCategoryReorders`.
    - `dateValidation`: one assertion per rule above.
    - `turnsComputedWhenYearKnown`: born 1990-03-14 with today 2026-12-04 → `turns == 37`.
    - `giftStatusStampsToday`: Bought stamps `boughtOn = clock.today()`, and Given stamps `givenOn`. Moving back to Idea clears both.
    - `setGiftDateCanClearToUnknown`.
    - `historyOrderedNewestGivenFirstNullsLast`.
    - `givenBeforeReturnsUpToThree`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:data:jvmTest --tests '*PersonMemoryRepositoryTest' --tests '*DateMathTest'`.
- [ ] **Step 3: Implement** `DateMath`, the DAO queries, and the repository. Every write goes inside `db.writeTransaction` within `dataCall`. `memory()` combines DAO flows and computes `PersonDateView` from `clock.today()` at emission time.
- [ ] **Step 4: Run the tests and see them pass.**
- [ ] **Step 5: Commit**: `feat(data): person memory repository (details, categories, dates, gifts)`

---

### Task 4: RelationshipRepository (labels and links)

**Files:**
- Create: `core/data/.../repository/RelationshipRepository.kt`
- Modify: `db/dao/RelationshipDao.kt`, `model/MemoryModels.kt`, `di/DataKoinModule.kt`, `db/dao/PeopleDao.kt` + `PeopleRepository.kt` (label filter)
- Test: `core/data/src/jvmTest/.../repository/RelationshipRepositoryTest.kt`

**Interfaces:**
- Produces these models:
  - `RelationshipLabel(id, name, builtinKey: String?, sortOrder: Int)`
  - `PersonLinkView(linkId: Long, otherId: Long, otherName: String, otherIs: String)`. `otherIs` is what the other person is to this person.
  - `Relationships(labels: List<RelationshipLabel>, links: List<PersonLinkView>)`
- Produces `RelationshipRepository(db)`:
  - `fun relationships(personId: Long): Flow<Relationships>`, and `fun labels(): Flow<List<RelationshipLabel>>`
  - `suspend fun addLabel(name): DataResult<Long>`, `renameLabel(id, name)`, `deleteLabel(id)`. Deleting a built-in is an error. Deleting a custom label removes its assignments.
  - `suspend fun setPersonLabels(personId: Long, labelIds: Set<Long>): DataResult<Unit>`
  - `suspend fun link(personId: Long, otherId: Long, otherIs: String, personIsToOther: String): DataResult<Long>`. It normalises to `person_a < person_b`, swapping the labels when needed. Linking a person to themselves, or linking a pair that is already linked, is an error.
  - `suspend fun editLink(linkId, viewerId: Long, otherIs: String, viewerIsToOther: String)`, `unlink(linkId)`
  - `val LINK_SUGGESTIONS = listOf("mom" to "child", "dad" to "child", "partner" to "partner", "sibling" to "sibling", "friend" to "friend", "child" to "parent")`. These are the suggested pairs.
- Modifies `PeopleRepository.people(labelId: Long? = null)`, which filters to people holding that label.

- [ ] **Step 1: Write the failing tests:**
  - `linkShowsOnBothPagesWithEachSidesLabel`: Sam–Jo "mom"/"child". Sam's page shows `PersonLinkView(otherName = "Jo", otherIs = "mom")`, and Jo's page shows `otherIs = "child"`.
  - `linkNormalisesOrder`: linking from the higher id gives the same row.
  - `selfLinkRejected` and `duplicatePairRejected`.
  - `deletingPersonRemovesTheirLinks`.
  - `builtInLabelCannotBeDeleted`, and `deletingCustomLabelUnassigns`.
  - `peopleFilterByLabel`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:data:jvmTest --tests '*RelationshipRepositoryTest'`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests and see them pass.** Run `PeopleRepositoryTest` too.
- [ ] **Step 5: Commit**: `feat(data): relationship labels and person links`

---

### Task 5: Reminders core (stay in touch, snoozes, today's plan, digest rules)

**Files:**
- Create: `core/data/.../reminders/ReminderPlanner.kt`, `DigestRules.kt`, `DigestText.kt`; `repository/ReminderRepository.kt`; `settings/ReminderSettings.kt`, `settings/SuggestionSettings.kt`; `core/data/src/jvmMain/.../testing/InMemorySettings.kt`
- Modify: `db/dao/ReminderDao.kt`, `db/dao/JournalDao.kt` (`suspend fun countOnDate(localDate: String): Int`), `di/DataKoinModule.kt`
- Test: `core/data/src/jvmTest/.../reminders/ReminderPlannerTest.kt`, `DigestRulesTest.kt`, `DigestTextTest.kt`, `repository/ReminderRepositoryTest.kt`

**Interfaces:**
- **Item keys.** `fun dateKey(dateId: Long) = "date:$dateId"` and `fun touchKey(personId: Long) = "touch:$personId"`.
- **`TodayItem`** is a sealed class with a `key: String`:
  - `DateItem(dateId, personId, personName, label, on: LocalDate, daysUntil: Int, turns: Int?, giftIdeas: List<String>)`. `giftIdeas` holds the open Idea texts, and is filled only for birthdays.
  - `TouchItem(personId, personName, everyWeeks: Int, lastWith: LocalDate?, dueOn: LocalDate, opener: String?)`. `opener` is the text of the person's most recently created detail, if any.
- **`TodayPlan(items: List<TodayItem>, notify: List<TodayItem>, snoozed: List<Pair<TodayItem, LocalDate>>)`.**
  - `items` are the current, unsnoozed items: dates first by `daysUntil`, then touches by `dueOn`.
  - `notify` is the subset the digest sends today.
  - `snoozed` pairs each snoozed item with its `until` date.
- **Inputs:** `DateInput(dateId, personId, personName, label, month, day, year, repeatsYearly, headsUpDays, giftIdeas)` and `TouchInput(personId, personName, everyWeeks, enabledOn: LocalDate, lastWith: LocalDate?, opener: String?)`.
- **`fun planToday(today: LocalDate, dates: List<DateInput>, touches: List<TouchInput>, snoozes: Map<String, LocalDate>): TodayPlan`** (pure). Its rules:
  - **Date window.** A date is in `items` when `headsUpDays != null`, `next != null` and `next - headsUpDays <= today <= next`. Every in-window date is also in `notify`.
  - **Touch due date.** `dueOn = (lastWith ?: enabledOn) + everyWeeks * 7 days`. A touch is in `items` when `today >= dueOn`.
  - **Touch notify.** A due touch is in `notify` when `(today - dueOn).days % 7 == 0`, or when a snooze for it ends today (`snoozes[key] == today`).
  - **Snoozes.** An item is snoozed when `snoozes[key] > today`. A snoozed item goes only to `snoozed`.
- **`DigestRules`** (pure):
  - `fun nextRun(now: Instant, zone: TimeZone, minuteOfDay: Int, lastRunOn: LocalDate?): Duration`:
    - `Duration.ZERO` if today's slot has passed and `lastRunOn != today`;
    - otherwise the time until the next slot strictly after `now` (today's if it is still ahead, else tomorrow's).
    - It builds the slot with `LocalDateTime(date, LocalTime(minuteOfDay / 60, minuteOfDay % 60)).toInstant(zone)`.
  - `sealed interface DigestDecision { data object Send; data class Skip(val reason: String) }`
  - `fun decideDigest(today: LocalDate, lastSentOn: LocalDate?, pausedUntil: LocalDate?, notifyCount: Int, permitted: Boolean): DigestDecision`. It skips when, checked in this order: already sent today; paused (`pausedUntil != null && today < pausedUntil`); nothing to send; not permitted.
  - `fun decideCheckInReminder(today, lastSentOn, entriesToday: Int, permitted): DigestDecision`. It skips when a reminder was already sent today, when any entry exists today, or when not permitted.
- **`DigestText.build(notify: List<TodayItem>): DigestNotification(title: String, lines: List<String>)`.** This is the default copy, within the copy rules, and the builder may refine it:
  - one item → its line is the title;
  - more than one → title `"${n} reminders"`;
  - date line: `"🎂 Sam's birthday in 3 days · turns 37 · ideas: cookbook"`, or `"… today"` for the day itself;
  - touch line: `"Sam · every 3 weeks · last with Nov 28 · Started a new job"`.
- **`ReminderRepository(db, clock)`:**
  - `fun today(): Flow<TodayPlan>`, and `suspend fun planNow(): TodayPlan`
  - `fun stayInTouch(personId): Flow<StayInTouchView?>`, where `StayInTouchView(everyWeeks, lastWith: LocalDate?, dueOn: LocalDate, due: Boolean)`
  - `suspend fun setStayInTouch(personId, everyWeeks: Int?): DataResult<Unit>`. Passing null turns it off. Values outside 1..52 are invalid. `enabled_at` is set to now only when the setting is switched on, not when it is edited.
  - `suspend fun snooze(key: String, days: Int): DataResult<Unit>` sets `until = today + days`. It is a no-op when the key's item no longer exists.
  - `suspend fun unsnooze(key)`
  - `suspend fun sweepSnoozes(): Int` deletes snoozes whose `until < today` or whose item no longer exists, and returns the count deleted.
  - `suspend fun entriesToday(): Int`
  - `lastWith` comes from `MAX(entries.local_date)` over `entry_contacts`, the same expression as `PeopleDao.summaries`.
- **Settings interfaces** (`core/data/.../settings`):
  - `interface ReminderSettings`:
    - `val digestEnabled: Flow<Boolean>`, `val digestMinute: Flow<Int>`, `val pausedUntil: Flow<LocalDate?>`, `val checkInEnabled: Flow<Boolean>`, `val checkInMinute: Flow<Int>`
    - `suspend fun setDigestEnabled(Boolean)`, `setDigestMinute(Int)`, `pauseDigest(until: LocalDate?)`, `setCheckInEnabled(Boolean)`, `setCheckInMinute(Int)`
  - `interface SuggestionSettings { val enabled: Flow<Boolean>; suspend fun setEnabled(Boolean) }`
  - `InMemoryReminderSettings` and `InMemorySuggestionSettings` (jvmMain `testing`) use the Global Constraints defaults.

- [ ] **Step 1: Write the failing tests.** Each `ReminderPlannerTest` case uses a fixed `today`:
  - `birthdayHeadsUpWindowDailyThroughTheDay`: Mar 14 with heads-up 3 → present on Mar 11, 12, 13 and 14; absent on Mar 10 and Mar 15.
  - `headsUpOffNeverAppears`.
  - `feb29BirthdayNotifiesOnFeb28NonLeap`.
  - `windowAcrossYearEnd`: Jan 1 with heads-up 3, today Dec 30 → present with `daysUntil == 2`.
  - `birthdayCarriesOpenIdeasOnly`.
  - `touchDueAfterNWeeksFromLastWith`, and `touchWithoutContactCountsFromEnabledOn`.
  - `touchNotifiesOnDueDayThenWeekly`: in notify on days 0, 7 and 14; in items but not notify on days 1–6.
  - `snoozedItemOnlyInSnoozed`.
  - `snoozeEndingTodayNotifiesTouchOffCadence`.
  - `emptyDayHasEmptyNotify`.
- [ ] **Step 2: Write the remaining failing tests.**
  - `DigestRulesTest`:
    - `nextRunLaterToday`, and `nextRunTomorrowWhenSentToday`.
    - `nextRunZeroWhenSlotPassedAndNotSent`, which pins Review Focus 1.
    - `nextRunAcrossDstSpringForward`: zone `America/New_York`, slot 02:30 on 2027-03-14 resolves to a valid instant, and the result is positive.
    - `nextRunAfterZoneChangeUsesNewZone`.
    - `decideDigest` tests, one per skip reason in order, plus `sendsWhenAllClear`.
    - `decideCheckInReminderSkipsWhenAnyEntryToday`.
  - `ReminderRepositoryTest`:
    - `mentionDoesNotResetTouch`: an entry that only mentions Sam leaves `lastWith` unchanged.
    - `withResetsTouchByEntryDate`: a backdated check-in with Sam on Nov 28 makes `lastWith == Nov 28`.
    - `snoozeOfDeletedItemIsNoOp`.
    - `sweepDropsOrphanAndPastSnoozes`.
    - `stayInTouchRange`.
    - `enabledAtKeptOnEdit`.
  - `DigestTextTest`: one item, many items, and the birthday line with turns and ideas.
- [ ] **Step 3: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:data:jvmTest --tests 'com.lattice.core.data.reminders.*' --tests '*ReminderRepositoryTest'`.
- [ ] **Step 4: Implement.**
- [ ] **Step 5: Run the tests and see them pass.** Then run the whole `:core:data:jvmTest` and `:core:data:compileCommonMainKotlinMetadata`.
- [ ] **Step 6: Commit**: `feat(data): reminders: today's plan, stay in touch, snoozes, digest rules`

---

### Task 6: Person page: dates, details and gifts

**Files:**
- Create: `features/people/.../page/PersonContent.kt` (stateless page), `page/DateDialog.kt`, `page/DetailDialog.kt`, `page/GiftDialog.kt`, `page/Sections.kt`
- Modify: `PersonScreen.kt` (now a thin Koin wrapper around `PersonContent`), `PersonViewModel.kt`, `Formatting.kt`, `features/people/build.gradle.kts`, `gradle/libs.versions.toml`
- Test: `features/people/src/jvmTest/.../PersonViewModelTest.kt` (extend), `page/PersonContentTest.kt` (new, UI)

**Interfaces:**
- Consumes `PeopleRepository.page`, `PersonMemoryRepository` (Task 3), `RelationshipRepository.relationships` (Task 4) and `ReminderRepository.stayInTouch` (Task 5).
- Produces the **UI test harness** for every feature module, set up here and copied by Tasks 7, 8, 10, 11 and 14:
  - In `libs.versions.toml`, add `compose-mp-ui-test = { group = "org.jetbrains.compose.ui", name = "ui-test", version.ref = "composeMultiplatform" }`.
  - In each feature's `jvmTest.dependencies`, add `implementation(libs.compose.mp.ui.test)` and `implementation(compose.desktop.currentOs)`.
  - Tests are `@OptIn(ExperimentalTestApi::class) @Test fun x() = runComposeUiTest { setContent { LatticeTheme { … } } … }`.
- Produces `PersonUiState(page: PersonPage?, memory: PersonMemory?, relationships: Relationships?, stayInTouch: StayInTouchView?, loaded: Boolean)`.
- Produces the `PersonViewModel` actions, which each report failure through `message`:
  - `addDetail(categoryId, text)`, `editDetail(id, text, categoryId)`, `deleteDetail(id)`
  - `addDate(...)`, `editDate(...)`, `deleteDate(id)`
  - `addGift(text, occasion)`, `editGift(...)`, `setGiftStatus(id, status)`, `setGiftDate(id, bought, given)`, `deleteGift(id)`
  - `suspend fun givenBefore(): List<String>`
- Produces `@Composable fun PersonContent(state: PersonUiState, actions: PersonActions, onOpenEntry: (Long) -> Unit, onOpenPerson: (Long) -> Unit, …)`. `PersonActions` is an interface that the ViewModel adapts to.
- Section order follows the spec sketch: Dates → visible categories in order → Gifts (open, then history) → Relationships → Stay in touch → With/Mentioned tabs.
- Each section has its own "+ Add". An empty section is a single "+ Add …" row.
- A detail with a `sourceEntryId` shows "from your entry · {sourceDate} ›", which calls `onOpenEntry`. Without a source, no link is shown.
- The date dialog's label field offers Birthday and Anniversary chips. Its heads-up field is prefilled with `defaultHeadsUp(label)` until the owner edits it. Its kind is Yearly or Once.
- The gift dialog's occasion chips are Birthday, Anniversary, Christmas, Just because, or free text. When `givenBefore()` is non-empty, the dialog shows the hint "You've given {name}: a, b, c".
- Gift rows show the status with a single step-forward action (Idea → Bought → Given). The full status and both dates can be edited from the row's dialog.
- Every delete goes through an `AlertDialog`.

- [ ] **Step 1: Set up the harness and write the failing tests.**
  - VM tests run against `RepoFixture`-style real repositories on `inMemoryLatticeDatabase()` with a `FixedAppClock`:
    - `stateCombinesPageMemoryRelationshipsAndTouch`.
    - `addDetailAppearsInItsCategory`.
    - `invalidDateShowsMessage`.
  - UI tests on `PersonContent` with a hand-built state and a recording `PersonActions`:
    - `sectionsInSpecOrder`: assert the vertical order of the section headers.
    - `emptySectionShowsOnlyAddRow`.
    - `detailWithSourceShowsLinkAndOpensEntry`, and `detailWithoutSourceShowsNoLink`.
    - `giftStepsIdeaBoughtGiven`.
    - `deleteDetailAsksFirst`: tapping delete shows a dialog, Cancel calls nothing, and Confirm calls `deleteDetail`.
    - `giftHintShownWhenGivenBefore`.
    - `birthdayHeadsUpPrefillsThree`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :features:people:jvmTest`.
- [ ] **Step 3: Implement.** Formatting: "Mar 14 (in 99 days)", "today", and "turns 37".
- [ ] **Step 4: Run the tests and see them pass.** Also run `:features:people:compileCommonMainKotlinMetadata`.
- [ ] **Step 5: Commit**: `feat(people): person page memory: dates, details, gifts`

---

### Task 7: Relationships, stay in touch, category and label management, and the list filter

**Files:**
- Create: `features/people/.../page/RelationshipDialogs.kt`, `page/StayInTouchDialog.kt`, `CategoriesScreen.kt`, `LabelsScreen.kt`
- Modify: `page/PersonContent.kt`, `PersonViewModel.kt`, `PeopleListScreen.kt`, `PeopleListViewModel.kt`, `PeopleNavigation.kt`, `di/PeopleKoinModule.kt`
- Test: `features/people/src/jvmTest/.../page/RelationshipsContentTest.kt`, `CategoriesContentTest.kt`, `LabelsContentTest.kt`, `PeopleListViewModelTest.kt` (extend)

**Interfaces:**
- Produces the destinations `CategoriesDestination` and `LabelsDestination` (`@Serializable object`), registered in `peopleGraph`. `peopleGraph(onOpenEntry: (Long) -> Unit, navController: NavController)` keeps its signature.
- Produces the `PersonViewModel` actions `setLabels(Set<Long>)`, `link(otherId, otherIs, personIsToOther)`, `editLink(...)`, `unlink(linkId)` and `setStayInTouch(weeks: Int?)`.
- Produces `PeopleListViewModel.setLabelFilter(labelId: Long?)`. The list shows filter chips: All plus each label.
- Produces `CategoriesViewModel` (add, rename, hide/show, move up/down, delete) and `LabelsViewModel` (add, rename, delete). Deleting a custom category with details confirms with "Delete "{name}" and its {n} details?". Built-ins show no delete.
- The header under the name shows the labels and the links ("Jo (mom) ›"), and tapping a link calls `onOpenPerson`. The Relationships section holds "+ Add label" (a multi-select of labels, with "Manage labels" opening `LabelsDestination`) and "+ Add link" (a person picker, then the two labels with `LINK_SUGGESTIONS` chips).
- The stay-in-touch row reads "Stay in touch: every 3 weeks · last with Nov 28" or "Stay in touch: off". Its dialog offers Off or every N weeks (1–52). "Off" is the "Stop for Sam" control.
- The detail and categories sections show a "Manage categories" entry that opens `CategoriesDestination`.

- [ ] **Step 1: Write the failing tests:**
  - `linkRowsShowOtherIsAndOpenPerson`.
  - `addLinkOffersSuggestionsAndFreeText`.
  - `stayInTouchOffAndEveryN`.
  - `categoriesBuiltInHasNoDelete`.
  - `deletingCategoryWithDetailsConfirmsWithCount`.
  - `labelFilterNarrowsList`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :features:people:jvmTest`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests and see them pass.**
- [ ] **Step 5: Commit**: `feat(people): relationships, stay in touch, category and label management`

---

### Task 8: The Today list

**Files:**
- Create: `features/people/.../today/TodayScreen.kt` (with `TodayContent`), `today/TodayViewModel.kt`
- Modify: `PeopleNavigation.kt` (`TodayDestination`), `PeopleListScreen.kt` (a top-bar "Today" action with a count badge when `items` is non-empty), `di/PeopleKoinModule.kt`
- Test: `features/people/src/jvmTest/.../today/TodayViewModelTest.kt`, `today/TodayContentTest.kt`

**Interfaces:**
- Consumes `ReminderRepository.today()`, `snooze` and `unsnooze` (Task 5).
- Produces `@Serializable object TodayDestination`, and `TodayViewModel(reminders)` with `state: StateFlow<TodayPlan?>`, `snooze(key, days: Int)` and `unsnooze(key)`.
- Each row shows its line and opens its person. Each row has "Tomorrow" and "1 week" snooze actions. A "Snoozed" section at the bottom lists snoozed items with "until {date}" and an Unsnooze action.
- With no items, the screen shows "Nothing today."

- [ ] **Step 1: Write the failing tests:**
  - `rowOpensPerson`.
  - `snoozeMovesRowToSnoozedSection`, run against a real repository with a fixed clock.
  - `unsnoozeRestores`.
  - `deletedPersonDisappearsFromToday`.
  - `emptyShowsNothingToday`.
- [ ] **Step 2: Run them and see them fail**, then implement, then run them and see them pass. Run `./gradlew --max-workers=2 :features:people:jvmTest`.
- [ ] **Step 3: Commit**: `feat(people): Today list with snoozes`

---

### Task 9: `core/ai` module (copied Nano types, the suggester contract, prompt and grounding)

**Files:**
- Create: `core/ai/build.gradle.kts` (copy the `features/people` structure without Compose: KMP with 4 targets, the `test` lifecycle task, `kotlinx-coroutines-core` and `kotlinx-serialization-json`), plus these files under `core/ai/src/commonMain/kotlin/com/lattice/core/ai/`:
  - copied from `closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/`: `NanoInitializer.kt`, `NanoInitResult.kt`, `OnDeviceAiException.kt`, `UnavailableNanoInitializer.kt`, `NanoAvailability.kt`;
  - Lattice's own: `DetailSuggester.kt`, `Sentences.kt`, `DetailPrompt.kt`, `Grounding.kt`, `UnavailableDetailSuggester.kt`.
- Modify: `settings.gradle.kts` (`include(":core:ai")`), CLAUDE.md (the Modules list and the verification command), `.github/workflows/ios-compile.yml` if it lists modules
- Test: `core/ai/src/commonTest/kotlin/com/lattice/core/ai/SentencesTest.kt`, `GroundingTest.kt`, `DetailPromptTest.kt`, `UnavailableNanoInitializerTest.kt` (copied)

**Interfaces:**
- **The copies** change only these things:
  - the package becomes `com.lattice.core.ai`;
  - each file gets the copy header from the Global Constraints;
  - hangr-only KDoc references are dropped;
  - the `OnDeviceAiException.Reason` messages are replaced verbatim:
    - NOT_AVAILABLE "Suggestions aren't available right now. Check Settings → Suggestions."
    - BUSY "Suggestions are busy. Try again in a moment."
    - QUOTA_EXCEEDED "Suggestions have hit today's limit. Try again later."
    - BACKGROUND_BLOCKED "Suggestions only work while Lattice is open on screen."
    - REQUEST_TOO_LARGE "This entry is too long for suggestions. You can still save details by long-pressing a sentence."
    - NEEDS_UPDATE "Suggestions need a system update (AICore / Play services)."
    - FAILED "Couldn't find details this time. Try again."
- **`DetailSuggester`:** `interface DetailSuggester { suspend fun suggest(request: SuggestionRequest): List<RawSuggestion> }`. It throws `OnDeviceAiException`.
  - `data class SuggestionRequest(val sentences: List<String>, val personName: String, val categories: List<String>)`. `categories` holds the visible category names plus `GIFT_IDEA = "Gift idea"`.
  - `data class RawSuggestion(val sentenceIndex: Int, val text: String?, val category: String)`
  - `UnavailableDetailSuggester` throws `OnDeviceAiException(NOT_AVAILABLE)`.
- **`fun splitSentences(text: String): List<String>`** splits on newlines, and on `.`, `!` or `?` followed by whitespace. It trims, drops blanks, and keeps the punctuation.
- **`DetailPrompt`:**
  - `fun build(request: SuggestionRequest): String` numbers the sentences from `0`. It says to return only facts about `personName`, to copy wording from one sentence (shortening is allowed, adding words is not), to pick a category from the list, and to return at most 3.
  - `fun parsePlain(text: String): List<RawSuggestion>` is the plain-text fallback. It parses lines of the form `index | category | text`, ignores malformed lines, and treats an empty text as null.
- **`fun ground(request: SuggestionRequest, raw: List<RawSuggestion>, existing: Set<String>, max: Int = 3): List<GroundedSuggestion>`**, where `data class GroundedSuggestion(val sentenceIndex: Int, val text: String, val category: String)`. It keeps a suggestion only if:
  - its index is in range;
  - its category is in `request.categories` (exact, case-insensitive);
  - `text ?: sentence` is non-blank;
  - every word of `text` appears in the sentence (case-insensitive, words are `[\p{L}\p{N}']+`);
  - its lowercased, trimmed text is not in `existing` and not a duplicate of an earlier kept one.
  - It then takes the first `max`.
- **Request caps:** `const val MAX_SENTENCES = 40` and `const val MAX_PEOPLE = 3`.

- [ ] **Step 1: Write the failing tests:**
  - `SentencesTest`: punctuation, newlines, an abbreviation-free simple case, and blanks dropped.
  - `GroundingTest`:
    - `dropsInventedWords`;
    - `dropsBadIndex`;
    - `dropsUnknownCategory`;
    - `nullTextUsesWholeSentence`;
    - `shortenedTextKept`;
    - `dropsExistingAndDuplicates`;
    - `capsAtThree`.
  - `DetailPromptTest`: `buildNumbersSentencesAndListsCategories`, `parsePlainReadsPipeLines`, `parsePlainIgnoresJunk`.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :core:ai:jvmTest`.
- [ ] **Step 3: Implement.** Copy the files and write Lattice's own.
- [ ] **Step 4: Run the tests and see them pass.** Run `./gradlew --max-workers=2 :core:ai:jvmTest :core:ai:compileCommonMainKotlinMetadata`.
- [ ] **Step 5: Commit**: `feat(ai): core/ai module with hangr's Nano types, prompt and grounding`

---

### Task 10: Entry read view and the manual "Save to…"

**Files:**
- Create: `features/journal/.../entry/read/EntryScreen.kt` (with `EntryContent`), `entry/read/EntryViewModel.kt`, `entry/read/SaveToSheet.kt`
- Modify: `JournalNavigation.kt`, `entry/EntryEditorScreen.kt` + `EntryEditorViewModel.kt` (report the saved id), `timeline/TimelineScreen.kt` (no change to its API), `di/JournalKoinModule.kt`, `shared/.../App.kt`, `features/journal/build.gradle.kts` (UI test harness)
- Test: `features/journal/src/jvmTest/.../entry/read/EntryViewModelTest.kt`, `entry/read/EntryContentTest.kt`, `NavOptionsTest.kt` (extend)

**Interfaces:**
- Consumes `JournalRepository.item`, `PeopleRepository.people()`, `PersonMemoryRepository.categories()`, `addDetail` and `addGift`.
- Consumes `splitSentences` from Task 9.
- Produces `@Serializable data class EntryDestination(val id: Long, val suggest: Boolean = false)`, plus `fun NavGraphBuilder.entryScreen(onEdit: (Long) -> Unit, onOpenPerson: (Long) -> Unit, onBack: () -> Unit)`.
- Changes `entryEditorScreen(onDone: () -> Unit)` to `entryEditorScreen(onSaved: (id: Long, wasNew: Boolean) -> Unit, onDone: () -> Unit)`. App routes these as follows:
  - A new entry → `navigate(EntryDestination(id, suggest = true)) { popUpTo<EntryEditorDestination> { inclusive = true } }`.
  - An edit → `popBackStack()`, which returns to the read view it came from. That read view then runs suggestions once, because the editor sets the `"suggest"` key on the previous back stack entry's `savedStateHandle`.
  - Delete, and Back without saving → `onDone`.
- Routing: the timeline's `onOpen`, `peopleGraph`'s `onOpenEntry`, and the person page's "from your entry" link now open `EntryDestination(id)`, not the editor.
- `EntryContent` shows:
  - the time, mood, trackers, "with" and mentioned people (tappable to their pages);
  - the text, rendered as **sentences**;
  - ✎, which opens the editor.
- **Ruling (owner to check): "select text" is long-press on a sentence.**
  - Long-pressing a sentence selects it and offers "Save to…". The sheet shows the sentence in an **editable** field (so it can be trimmed), then a person (the entry's people first, then everyone), then a category (visible categories, plus "Gift idea").
  - Why: free selection inside Compose's text toolbar differs on every platform and can't be driven in headless tests. Sentence selection matches Nano's grounding unit.
  - Cost if wrong: replace the sentence list with `SelectionContainer` and a custom text toolbar later. The data path stays the same.
- "Save to…" writes `addDetail(personId, categoryId, text, sourceEntryId = entry.id)`, or `addGift(personId, text, occasion = null)`. A snackbar confirms "Saved to {name} · {category}".

- [ ] **Step 1: Write the failing tests:**
  - `readViewShowsSentencesAndPeople`.
  - `editButtonOpensEditor`.
  - `longPressSentenceOffersSaveTo`.
  - `saveToWritesDetailWithSourceEntry`: asserts that the repository detail has `sourceEntryId == entry.id`.
  - `saveToGiftIdea`.
  - `editedTextIsSaved`.
  - `newEntrySaveNavigatesToReadViewWithSuggest`: a nav test that drives `NavController` with the App-style routing lambdas.
- [ ] **Step 2: Run them and see them fail**, then implement, then run them and see them pass. Run `./gradlew --max-workers=2 :features:journal:jvmTest :features:journal:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata`.
- [ ] **Step 3: Commit**: `feat(journal): entry read view with Save to…`

---

### Task 11: Settings: reminders and suggestions

**Files:**
- Create: `features/settings/.../RemindersScreen.kt` (with `RemindersContent`), `RemindersViewModel.kt`, `SuggestionsScreen.kt` (with `SuggestionsContent`), `SuggestionsViewModel.kt`, `NotificationAccess.kt`
- Modify: `SettingsScreen.kt` (new rows: Reminders, Suggestions, Detail categories, Relationship labels), `SettingsNavigation.kt`, `di/SettingsKoinModule.kt`, `features/settings/build.gradle.kts` (depend on `:core:ai`; UI test harness), `shared/.../App.kt`
- Test: `features/settings/src/jvmTest/.../RemindersViewModelTest.kt`, `SuggestionsViewModelTest.kt`, `RemindersContentTest.kt`, `SuggestionsContentTest.kt`

**Interfaces:**
- Consumes `ReminderSettings`, `SuggestionSettings` (Task 5), `NanoInitializer` and `NanoInitResult` (Task 9), and `AppClock`.
- Produces `interface NotificationAccess { fun isGranted(): Boolean; fun request(onResult: (Boolean) -> Unit); fun openSystemSettings() }`, and the parameter `App(notifications: NotificationAccess? = null)`, which is passed into `settingsGraph`. When it is null (desktop or tests), access counts as granted.
- `settingsGraph` gains `onCategories: () -> Unit` and `onLabels: () -> Unit`. App wires them to `CategoriesDestination` and `LabelsDestination`.
- **Reminders page:**
  - **Daily digest:** an on/off switch and a time (material3 `TimePicker` in a dialog).
  - **Pause the digest:** "1 day", "1 week" and "Resume". It shows "Paused until {date}" using `AppClock.today()`.
  - **Check-in reminder:** an on/off switch and a time.
  - Turning either switch on calls `notifications.request` when access is not granted. Either way the setting stays on, and when access is refused, a row "Notifications are off for Lattice" with "Open settings" is shown.
- **Suggestions page:**
  - A switch, "Suggest details from entries (Gemini Nano, on this phone)".
  - Turning it on stores `enabled = true` and collects `NanoInitializer.initNanoFlow()`.
  - `NanoStatus` is a UI sealed class: Checking, Downloading(pct), Ready, NotSupported, or Failed(reason). It is shown as "Checking…", "Downloading {pct}%", "Ready", "Not available on this phone" or "Couldn't set up: {reason}".
  - Opening the page while it is enabled re-checks.
  - Turning it off stores `false` and starts no flow.

- [ ] **Step 1: Write the failing tests.** They use `InMemory…Settings`, a fake `NanoInitializer` emitting a scripted flow, and a fake `NotificationAccess`:
  - `pauseOneWeekSetsTodayPlus7`.
  - `resumeClearsPause`.
  - `enablingDigestRequestsPermissionWhenMissing`.
  - `deniedPermissionShowsOpenSettingsRow`.
  - `enablingSuggestionsRunsInitAndShowsDownloadingThenReady`.
  - `notSupportedShown`.
  - `failedShowsReason`.
  - `disablingStartsNoInit`.
- [ ] **Step 2: Run them and see them fail**, then implement, then run them and see them pass. Run `./gradlew --max-workers=2 :features:settings:jvmTest :features:settings:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata`.
- [ ] **Step 3: Commit**: `feat(settings): reminders and suggestions settings`

---

### Task 12: Android reminders: DataStore, scheduling, workers, notifications, receivers

**Files:**
- Create in `app/src/main/kotlin/com/lattice/reminders/`:
  - `ReminderStore.kt`: DataStore `reminders`. It implements `ReminderSettings` and `SuggestionSettings`, and stores the bookkeeping `lastDigestOn` and `lastCheckInReminderOn`.
  - `ReminderScheduler.kt`
  - `DigestWorker.kt` and `CheckInReminderWorker.kt`
  - `ReminderNotifications.kt`: the channels and the builders.
  - `SnoozeReceiver.kt` and `TimeChangeReceiver.kt`
  - `AndroidNotificationAccess.kt`
- Modify: `AndroidManifest.xml`, `di/AppKoinModule.kt`, `LatticeApp.kt`, `MainActivity.kt`, `shared/.../AppShortcut.kt` + `App.kt` (`AppShortcut.TODAY` → `navigate(TodayDestination)`)
- Test: `app/src/test/kotlin/com/lattice/reminders/SnoozeIntentTest.kt` (pure parts only); `app/src/test/.../di/AppKoinGraphTest.kt` (extend)

**Interfaces:**
- Consumes `DigestRules`, `DigestText`, `ReminderRepository` and `planNow` (Task 5), and `JournalRepository` through `ReminderRepository.entriesToday()`.
- **Scheduling.** `ReminderScheduler(context, settings: ReminderStore, clock: AppClock)` provides `suspend fun reschedule()`. For each enabled reminder, it enqueues unique one-time work with `ExistingWorkPolicy.REPLACE` and `initialDelay = nextRun(clock.now(), clock.timeZone(), minute, lastRunOn)`:
  - `"lattice-digest"` → `DigestWorker`;
  - `"lattice-checkin-reminder"` → `CheckInReminderWorker`.
  - A disabled reminder's work is cancelled.
- **When it runs.** `reschedule()` is called:
  - from `LatticeApp.onCreate`;
  - after every `ReminderStore` setter;
  - from `TimeChangeReceiver` (`ACTION_TIMEZONE_CHANGED`, `ACTION_TIME_CHANGED`, `ACTION_BOOT_COMPLETED`);
  - at the end of each worker.
- **`DigestWorker.doWork()`:**
  - It stops if the digest is disabled.
  - Otherwise: `sweepSnoozes()`, then `plan = planNow()`, then `decideDigest(today, lastDigestOn, pausedUntil, plan.notify.size, permitted)`.
  - On `Send`, it posts and records `lastDigestOn = today`.
  - On `Skip`, it records `lastDigestOn = today` unless the reason is "paused" (a paused day must not count as sent).
  - Either way, it then calls `reschedule()` and returns `success`.
  - `permitted` is `NotificationManagerCompat.areNotificationsEnabled()`, plus `POST_NOTIFICATIONS` granted on API 33+.
- **`CheckInReminderWorker`** is the same shape, using `decideCheckInReminder` and `entriesToday()`. Its tap intent is the existing `ACTION_CHECK_IN`.
- **Notifications.**
  - Channels: `reminders` "Reminders" and `check_in` "Check-in reminder", both default importance. Ids: digest `1001`, check-in `1002`.
  - The digest body uses `InboxStyle` with `DigestText` lines. Tapping it opens `MainActivity` with action `com.lattice.action.OPEN_TODAY` (`PendingIntent.FLAG_IMMUTABLE`).
- **Ruling: notification actions.**
  - With one notify item, the actions are "Tomorrow" and "1 week" for that item.
  - With more items, there is one action, "Snooze all until tomorrow". Per-item snoozing for several items happens in the Today list.
  - Why: Android allows three actions, and per-item buttons for several items don't fit.
- **Snooze actions** are explicit broadcasts to `SnoozeReceiver` (`exported="false"`) carrying `keys: Array<String>` and `days: Int`. The receiver uses `goAsync()` and calls `ReminderRepository.snooze` for each key, ignoring unknown keys. It then cancels notification 1001.
  - `fun snoozeIntentExtras(keys: List<String>, days: Int): Bundle` and its parser are pure, and are unit tested.
- **Manifest.**
  - Add `<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>`.
  - Register the receivers: `TimeChangeReceiver` exported, with intent filters for the three actions; `SnoozeReceiver` not exported. `RECEIVE_BOOT_COMPLETED` already comes from WorkManager's manifest, but declare it explicitly anyway.
- **Koin.** Bind `ReminderStore` as `ReminderSettings` and `SuggestionSettings`, plus `ReminderScheduler`, `workerOf(::DigestWorker)`, `workerOf(::CheckInReminderWorker)`, and `AndroidNotificationAccess`. The last uses an `ActivityResultLauncher` registered in `MainActivity.onCreate`, the same pattern as `DocumentIo`, and is passed as `App(notifications = …)`.
- **Debug hook.** In debug builds, `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez digest_now true` enqueues a `DigestWorker` immediately, the same pattern as `backup_now`.

- [ ] **Step 1: Write the failing tests.**
  - `SnoozeIntentTest`: `roundTripsKeysAndDays`, and `missingExtrasParseToNothing`.
  - `AppKoinGraphTest`: extend it so the new definitions resolve.
- [ ] **Step 2: Run them and see them fail.** Run `./gradlew --max-workers=2 :app:testDebugUnitTest`.
- [ ] **Step 3: Implement.** No direct clock reads: every "today" comes from the injected `AppClock`.
- [ ] **Step 4: Run the tests and see them pass.** Then run `./gradlew --max-workers=2 lint assembleDebug`. Lint must not report `MissingPermission`, so check access explicitly before `notify`.
- [ ] **Step 5: Commit** with CLAUDE.md's new "Reminders" paragraph: the workers, unique names, debug hook, channels and the at-most-once rule. Message: `feat(app): daily digest and check-in reminder via WorkManager`

---

### Task 13: ML Kit Nano in `app`, with no network permission

**Files:**
- Create in `app/src/main/kotlin/com/lattice/ai/`:
  - `GenAiErrors.kt`, copied from `closet/app-android/platform/gms/src/main/kotlin/com/closet/platform/gms/GenAiErrors.kt`;
  - `MlKitNanoInitializer.kt`, adapted from `NanoProvider.initNanoFlow()` in `closet/.../platform/gms/recommendations/NanoProvider.kt`;
  - `NanoDetailReply.kt` (`@Generable`);
  - `MlKitDetailSuggester.kt`.
- Modify:
  - `app/build.gradle.kts`: apply `alias(libs.plugins.ksp)`, add `implementation(libs.mlkit.genai.prompt)` and `ksp(libs.mlkit.genai.schema.compiler)`, and depend on `:core:ai`.
  - `gradle/libs.versions.toml`: `mlkitGenaiPrompt = "1.0.0-beta5"`, `mlkitGenaiSchema = "1.0.0-alpha2"`, and the two library aliases (copy closet's entries).
  - `AndroidManifest.xml`, `di/AppKoinModule.kt`, `.github/workflows/ci.yml`.
- Test: `app/src/test/kotlin/com/lattice/ai/GenAiErrorsTest.kt` (copied from closet's `platform/gms/src/test/.../GenAiErrorsTest.kt`)

**Interfaces:**
- Consumes `NanoInitializer`, `NanoInitResult`, `OnDeviceAiException`, `DetailSuggester`, `DetailPrompt` and `GIFT_IDEA` (Task 9).
- **`MlKitNanoInitializer : NanoInitializer`** follows hangr's sequence: `checkStatus` → UNAVAILABLE ⇒ `NotSupported`, AVAILABLE ⇒ `Success`, DOWNLOADABLE/DOWNLOADING ⇒ `Downloading(pct ≤ 99)` … `Success`. A thrown status check ⇒ `Failed("Couldn't reach on-device AI. Try again later.")`. It logs with Kermit, never Timber, and never logs entry text.
- **`MlKitDetailSuggester : DetailSuggester`:**
  - It uses `Generation.getClient()` with `temperature = 0.2f`, `topK = 40` and `maxOutputTokens = 512`.
  - It first tries `generateTypedContentRequest(request, NanoDetailReply::class)` with hangr's `typedResponseOrNull` and `shouldFallBackToPlainText`. If that falls back, it makes a plain request and calls `DetailPrompt.parsePlain`.
  - It maps `GenAiException` with `mapGenAiErrorCode` to `OnDeviceAiException`.
  - Schema: `NanoDetailReply(items: List<NanoDetailItem>)` with `NanoDetailItem(sentenceIndex: Int, category: String, text: String)`. **If the schema compiler rejects a nested list of objects,** use the parallel lists `sentenceIndices: List<Int>`, `categories: List<String>`, `texts: List<String>` and zip them. Either is acceptable.
  - The class stays public, because the generated provider requires it.
- **Manifest (required, from the spec's no-network rule):** `genai-prompt` depends on `com.google.android.datatransport:transport-backend-cct`, which declares `INTERNET` and `ACCESS_NETWORK_STATE` (verified in the AAR manifests on 2026-12-04). Add these to the app manifest:
  ```xml
  <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
  <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
  ```
  - Inference and the model download run in AICore, a system app, so the app itself needs no network.
  - With the permission removed, ML Kit's telemetry cannot leave the device.
  - The phone smoke test confirms that Nano still works.
- **CI:** add a step to the `build` matrix job after `assembleDebug`. It fails if the debug APK requests either permission, and also if the check cannot run (missing APK or aapt2, or output that is not this app's). The step uses `shell: bash`; the subshell keeps `set -e` out of an interactive shell when run locally:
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
  The same check goes into CLAUDE.md's Verification section.
- **Koin:** `single<NanoInitializer> { MlKitNanoInitializer(...) }` and `single<DetailSuggester> { MlKitDetailSuggester(...) }` in `appModule`.

- [ ] **Step 1: Copy `GenAiErrorsTest`** and adapt its package. Run `./gradlew --max-workers=2 :app:testDebugUnitTest --tests '*GenAiErrorsTest'`, and see it fail.
- [ ] **Step 2: Implement** the four files, the build changes, the manifest removals, the Koin bindings and the CI step.
- [ ] **Step 3: Verify.**
  - Run `./gradlew --max-workers=2 :app:testDebugUnitTest lint assembleDebug`.
  - Then run the aapt2 command above locally. Expected: no output, and exit 0.
  - Also run, in a subshell that sets `AAPT2` itself (the check's subshell does not leave it set): `( AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)aapt2; "$AAPT2" dump badging app/build/outputs/apk/debug/app-debug.apk | grep uses-permission )`. Expected: `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, WorkManager's `WAKE_LOCK` and `FOREGROUND_SERVICE`, and the AICore `BIND_SERVICE` permission; no `INTERNET` and no `ACCESS_NETWORK_STATE`.
- [ ] **Step 4: Commit**: `feat(app): Gemini Nano detail suggestions via ML Kit, network permissions stripped`

---

### Task 14: The suggestion card in the read view

**Files:**
- Create: `features/journal/.../entry/read/SuggestionCard.kt`
- Modify: `entry/read/EntryViewModel.kt`, `entry/read/EntryScreen.kt`, `features/journal/build.gradle.kts` (depend on `:core:ai`), `di/JournalKoinModule.kt`
- Test: `features/journal/src/jvmTest/.../entry/read/SuggestionsTest.kt` (VM), `entry/read/SuggestionCardTest.kt` (UI)

**Interfaces:**
- Consumes `DetailSuggester`, `ground`, `DetailPrompt` caps and `splitSentences` (Task 9), `SuggestionSettings` (Task 5), and `PersonMemoryRepository.existingTexts`, `addDetail`, `addGift` and `categories` (Task 3).
- **`SuggestionCardState`:**
  - `Hidden`;
  - `Loading`;
  - `Ready(perPerson: List<PersonSuggestions>)`, where `PersonSuggestions(person: PersonRef, items: List<GroundedSuggestion>)`;
  - `Failed(message: String)`, whose message is `OnDeviceAiException.reason.userMessage`, or `Reason.FAILED`'s message for any other exception.
- **`EntryViewModel` adds:**
  - `findDetails()`: shown as a "Find details" action only while `SuggestionSettings.enabled` is true.
  - `saveSuggestion(personId, suggestion, text: String, category: String)`, `dismissSuggestion(personId, suggestion)`, `dismissCard()`.
  - The suggest flag: `EntryDestination.suggest` or the `"suggest"` saved-state key from Task 10 triggers `findDetails()` once when it is enabled.
- **Behaviour:**
  - People are the entry's "with" people first, then the mentioned ones, distinct, up to `MAX_PEOPLE`. Sentences are capped at `MAX_SENTENCES`.
  - There is one `suggest` call per person, run sequentially. Each person's result goes through `ground(…, existing = existingTexts(personId))`.
  - When every person comes back empty, the state is `Hidden`: there is no empty card.
  - Saving creates `addDetail(..., sourceEntryId = entry.id)`, or `addGift` for `GIFT_IDEA`, and removes that row from the card.
  - A failure never touches the saved entry.
- **Card UI:**
  - The header reads "Details for {name}?".
  - Each row has the text, a category chip (tap to change), Save, an edit (an inline text field, then Save) and ×.
  - The card has a dismiss ×.
  - `Failed` shows its message in the card, with a "Try again" button that calls `findDetails()`.
- **Ruling (owner to check):** a new check-in still returns to the timeline after saving. Its suggestions are one tap away: open it, then tap "Find details". Auto-suggestions follow only saves from the editor (new entries, and edits of any entry). Cost if wrong: route the check-in's `onDone` to `EntryDestination(id, suggest = true)` when the note is non-blank and someone is with or mentioned.

- [ ] **Step 1: Write the failing tests.** They use a scripted fake `DetailSuggester` and real repositories:
  - `suggestOnSaveRunsOnceWhenEnabled`, and `noSuggestionsWhenDisabled`.
  - `capsPeopleAndSentences`, which pins Review Focus 5: an entry with 5 mentioned people and 60 sentences → 3 calls, each with 40 sentences.
  - `inventedSuggestionDropped`.
  - `existingDetailNotSuggestedAgain`.
  - `saveWritesDetailWithSourceAndRemovesRow`.
  - `editThenSaveWritesEditedText`.
  - `changeCategoryToGiftIdeaWritesGift`.
  - `failureShowsReasonAndKeepsEntry`: the fake throws `REQUEST_TOO_LARGE`, and the test asserts the card message and that the entry still exists.
  - `allEmptyHidesCard`.
  - UI: `cardRowsSaveEditDismiss`, and `failedCardShowsTryAgain`.
- [ ] **Step 2: Run them and see them fail**, then implement, then run them and see them pass. Run `./gradlew --max-workers=2 :features:journal:jvmTest :features:journal:compileCommonMainKotlinMetadata`.
- [ ] **Step 3: Commit**: `feat(journal): Nano detail suggestions on the entry read view`

---

### Task 15: Documentation, full verification and the smoke-test checklist

**Files:**
- Modify: `CLAUDE.md` (the Modules list with `core/ai` and the new destinations; Room v2; backup format 2; Reminders; Nano and the permission rule; the verification command with the core/ai tasks and the aapt2 check)
- Create: `docs/superpowers/smoke/2026-12-04-phase-2-smoke.md`

**Interfaces:**
- **Smoke checklist.** It is one batched session on the owner's phone, debug app only. The owner runs each step and ticks it.
  1. **Migration on an encrypted v1 database.**
     - Install the **current main** debug APK and add one person with a check-in "with" them.
     - Install the Phase 2 debug APK over it.
     - The data must still be there, and the person page must show the new empty sections.
     - Then run `./gradlew :core:data:connectedAndroidDeviceTest`.
  2. **Recovery screen (from PR #10).**
     - Run `adb shell run-as com.lattice.debug mv no_backup/db.key no_backup/db.key.bak` and launch: the recovery screen appears.
     - Try again: the screen still appears.
     - Restore the key with `mv … db.key.bak db.key`, and the app opens normally.
  3. **Digest.**
     - Enable the digest, accept the permission, and add a date for today with heads-up 0.
     - Run `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez digest_now true`: one notification arrives.
     - Run it again: no second notification arrives the same day.
     - "Tomorrow" snoozes the item, and the Today list shows it under Snoozed.
  4. **Permission denied.** Deny the permission on a fresh install: the setting shows "Open settings", and no crash happens.
  5. **Nano.**
     - Enable Suggestions: the status goes Checking → (Downloading %) → Ready.
     - Write "Lunch with @sam. She started a new job at the bakery and loves spicy food." and save. The card suggests details for Sam, and saving one shows it on Sam's page with "from your entry".
  6. **Nano failure messages.** Lock the screen during a suggestion run: the card shows the "only work while Lattice is open" message, and the entry is saved.
  7. **No network permission.** Settings → Apps → Lattice debug → Permissions shows no network-related permission.

- [ ] **Step 1: Update CLAUDE.md** and write the checklist.
- [ ] **Step 2: Run the full verification command from CLAUDE.md**, now including `:core:ai:jvmTest :core:ai:compileCommonMainKotlinMetadata`, then the aapt2 permission check. Then run `./gradlew --stop`. Expected: `BUILD SUCCESSFUL`, and no permission output.
- [ ] **Step 3: Run the iOS compile check locally**: `./gradlew --max-workers=2 iosCompileCheck -Pkotlin.native.enableKlibsCrossCompilation=true`. Expected: success. If the host cannot build iOS, note that CI's `ios-compile.yml` covers it.
- [ ] **Step 4: Commit**: `docs: Phase 2 CLAUDE.md and smoke-test checklist`
