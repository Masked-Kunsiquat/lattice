# Daylio Import Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Import a Daylio `.daylio` backup into Lattice: every entry becomes a check-in at its original time, with its mood, its activities mapped on a review screen, its note and its photos. Other attachments can be saved to a folder the owner picks.

**Architecture:**
- **Parsing and import** live in `core/data/.../daylio`, in common code. One small `ZipWalker` (java.util.zip) runs on Android and the JVM.
- **The import itself:** photos go through `PhotoStore.add`, then one write transaction writes the rows, reusing `JournalRepository`'s text-row rebuild.
- **The UI** is a new destination in `features/settings`, reached from the Data screen. The pickers live in `app`.
- **Two PRs:** Tasks 1–5 (data), then Tasks 6–8 (UI and wiring).

**Tech Stack:** Kotlin Multiplatform, Room KMP, kotlinx.serialization, kotlinx-datetime, Koin, Compose Multiplatform, Android SAF.

**Spec:** `docs/superpowers/specs/2026-12-12-daylio-import-design.md`

## Global Constraints

- **No personal data in the repo:**
  - no Daylio activity names, note text or photos of the owner's in code, tests, fixtures, logs, commits, PRs or issues;
  - fixtures are invented and built in test code;
  - never open the owner's backup, nor `.superpowers/daylio/*` beyond its count-only `import-checks` section.
- **Logs:** counts and exception types only. Never names, text, file names, paths or photo bytes.
- **Clock:** "now" comes from `AppClock` only; CI's `clock-reads` job enforces it.
- **Results:** repositories and the importer return `DataResult<T>` and rethrow `CancellationException`.
- **No contact:** the import writes no `entry_contacts` row.
- **Transactions:** rows are written in ONE write transaction (`db.writeTransaction`), under `JournalRepository`'s process-wide photo lock. A failure writes nothing.
- **Caps:** the zip is capped at 2 GB and the JSON at 64 MB, both checked while streaming. A photo member over 50 MB is never read whole; it's refused and counted.
- **Destructive or large actions:** the import starts only after an AlertDialog.
- **Copy (exact):**
  - "This file isn't a Daylio backup."
  - "This Daylio backup is damaged or incomplete."
  - "This Daylio backup is already in your journal."
  - "Add N entries and M photos from Daylio?" (+ "; K other attachments can be saved to a folder afterwards" when K > 0), with the buttons "Import" and "Cancel"
  - "Save K other attachments…" and "Skip"
  - "Imported N entries." + " M photos couldn't be included." when M > 0
  - No copy says "causes" or "makes you".
- **Format facts (confirmed):**
  - `month` is 0-based;
  - local date = `datetime + timeZoneOffset`;
  - an asset's member is the one whose last path segment equals its `checksum` (paths may start with `/`);
  - `tags.state != 0` means archived;
  - `customMoods.mood_group_id` 1→GREAT, 2→GOOD, 3→MEH, 4→BAD, 5→AWFUL;
  - the JSON member is plain or base64 JSON.
- **New trackers:**
  - emoji `NEW_TRACKER_EMOJI` (🏷️), kind TOGGLE, `onBoard = false`, `archived` = the Daylio activity's archived state;
  - tag = `tokenName(name)`, plus `_2`, `_3` on a clash with any existing or new tag;
  - label = the Daylio name, or `"<name> (Daylio)"` on a clash with a count or value tracker's label or tag.
- **Sleep hours:** "1-4 hours"→2.5, "4-6"→5, "6-8"→7, "8-9"→8.5, "9-10"→9.5, "N+ hours"→N. The pattern is `^(\d+)\s*-\s*(\d+)\s*hours?$` (midpoint) or `^(\d+)\+\s*hours?$` (N), ignoring case and surrounding spaces.
- **Size:** each PR stays under ~100 changed files.
- **Gradle:** `--max-workers=1`, one invocation at a time, lint never in the same invocation as `assembleDebug`, and `./gradlew --stop` afterwards.

## Review Focus

1. **A cancelled import.** If the owner leaves while photos are being stored, nothing is written (the orphaned files are swept after 24 h). Once the transaction starts, it finishes. Test: `cancelDuringPhotosWritesNothing` (Task 4).
2. **The Sleep tracker missing, archived, or not of kind VALUE.** Sleep-hour rows then default to a new tracker instead of failing, and "Sleep hours" isn't offered. Test: `sleepRowsWithoutSleepTrackerBecomeNewTrackers` (Task 2).
3. **A photo member over 50 MB, or one that doesn't decode.** It's counted as left out, its entry still comes in, and memory stays bounded. Test: `oversizedPhotoIsLeftOutNotRead` (Task 4).
4. **An entry with no note, no activities and no photo, or a note that is only HTML and whitespace.** It becomes a check-in with an empty note. Test: `emptyDaylioEntryImportsWithEmptyNote` (Task 4).
5. **Running the import twice, including after a Lattice export and import.** The second run is refused before anything is stored. Test: `secondRunIsRefusedBeforePhotos` (Task 4).

---

## PR 1: data layer (`feat/daylio-import`)

### Task 1: Daylio document and codec

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioDocument.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioCodec.kt`
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioCodecTest.kt`
- Test helper: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioFixtures.kt`. It builds invented documents (`fixtureDocument(...)`), their JSON, and zips (`fixtureZip(doc, base64 = true, members = ...)`).

**Interfaces:**
- **Produces the document model:** `@Serializable` classes with Daylio's field names via `@SerialName`; unknown keys are ignored.
  - `DaylioDocument(dayEntries, customMoods, tags, tagGroups, assets)`
  - `DaylioEntry(id: Long, datetime: Long, timeZoneOffset: Long, year: Int, month: Int, day: Int, hour: Int, minute: Int, mood: Long, tags: List<Long>, note: String? = null, noteTitle: String? = null, assets: List<Long> = emptyList())`
  - `DaylioMood(id: Long, moodGroupId: Int)`
  - `DaylioTag(id: Long, name: String, groupId: Long, order: Int, state: Int)`
  - `DaylioTagGroup(id: Long, name: String, order: Int)`
  - `DaylioAssetRow(id: Long, checksum: String, type: Int)`
- **Produces derived values:**
  - `val DaylioEntry.localDate: LocalDate`, from `datetime + timeZoneOffset` in UTC;
  - `val DaylioTag.archived: Boolean get() = state != 0`;
  - `fun DaylioMood.face(): Face` (1→GREAT … 5→AWFUL; anything else throws `DaylioFormatException`).
- **Produces the codec:**
  - `class DaylioFormatException(message: String) : Exception(message)`, whose message is user copy;
  - `object DaylioCodec { fun decode(bytes: ByteArray): DaylioDocument }`.

- [ ] **Step 1: Write the failing tests** in `DaylioCodecTest`:
  - `decodesPlainAndBase64Json`: both give the same `DaylioDocument`.
  - `localDateUsesTheEntrysOwnOffset`: `datetime` for 2022-03-15 03:30 UTC with offset −5 h gives `localDate == LocalDate(2022, 3, 14)`, and `month + 1 == 3` holds for the fixture's fields.
  - `moodGroupsMapToFaces`: groups 1..5 give GREAT, GOOD, MEH, BAD, AWFUL; group 6 throws with "This Daylio backup is damaged or incomplete."
  - `refusesBrokenReferences`: an entry naming an unknown mood, tag or asset id throws with the damaged message.
  - `refusesMissingRequiredField`: no `dayEntries` throws with the damaged message.
  - `refusesNonJson`: random bytes throw with "This file isn't a Daylio backup."
  - `stateZeroIsActive`: state 0 is not archived, and state 1 is archived.
- [ ] **Step 2: Run them to see them fail.** Run `./gradlew :core:data:jvmTest --tests "com.lattice.core.data.daylio.*" --max-workers=1`. Expected: compile failure on the missing types.
- [ ] **Step 3: Implement.** Use `Json { ignoreUnknownKeys = true }`. Try UTF-8 JSON first; if the bytes don't start with `{` after whitespace, base64-decode and try again. Validate references after decoding.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(daylio): document model and codec`.

### Task 2: Text, names and default mapping

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioText.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioMapping.kt`
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioTextTest.kt`, `DaylioMappingTest.kt`

**Interfaces:**
- Consumes: the Task 1 model, `TrackerEntity`, `TrackerKind`, and `isTokenName` (`repository/RepositorySupport.kt`).
- **Produces the text helpers** (`DaylioText.kt`):
  - `fun daylioNoteToPlain(html: String): String`
  - `fun tokenName(name: String): String`: lowercase; runs of characters other than letters, digits or `_` become `_`; leading and trailing `_` are trimmed; empty becomes `"activity"`.
  - `fun sleepHours(name: String): Double?`
  - `fun importedNote(title: String?, note: String?, tokens: List<String>): String`: the title line, then the plain note, then a line of space-separated tokens. Empty parts are dropped, and the parts are joined with `\n`.
- **Produces the mapping types** (`DaylioMapping.kt`):
  - `sealed interface ActivityChoice` with `ExistingTracker(val trackerId: Long)`, `NewTracker`, `SleepHours(val hours: Double)`, `Place`, `Context` and `Skip` (the last four are data objects).
  - `data class ActivityRow(val tagId: Long, val name: String, val groupId: Long, val uses: Int, val archived: Boolean, val choice: ActivityChoice, val clashLabel: String?)`
  - `fun defaultRows(doc: DaylioDocument, trackers: List<TrackerEntity>): List<ActivityRow>`. Groups come in Daylio order, then tags by `order`. Tags with 0 uses are left out. The rules apply in this order:
    1. Sleep hours, when `sleepHours(name) != null` and an unarchived VALUE tracker tagged `sleep` exists.
    2. An existing TOGGLE tracker, unarchived or archived, whose label or tag equals the name or `tokenName(name)`, ignoring case.
    3. NewTracker, with `clashLabel` set to the label of a COUNT or VALUE tracker of that name.
  - `fun newTrackerTags(rows: List<ActivityRow>, existingTags: Set<String>): Map<Long, String>`: tagId to a unique tag.

- [ ] **Step 1: Write the failing tests.**
  - **`DaylioTextTest`:**
    - `brAndBlockEndsBecomeNewlines`: `"a<br>b<br/>c</p><p>d"` gives `"a\nb\nc\nd"`.
    - `tagsDroppedEntitiesDecoded`: `"<b>x</b> &amp; &lt;y&gt; &#39;z&#39;"` gives `"x & <y> 'z'"`.
    - `onlyMarkupIsEmpty`: `"<p> </p><br>"` gives `""`.
    - `tokenNames`: `"Fast Food"`→`"fast_food"`, `"movies & tv"`→`"movies_tv"`, `"didn't eat much"`→`"didn_t_eat_much"`, `"!!!"`→`"activity"`. Every result passes `isTokenName`.
    - `sleepHoursRanges`: `"1-4 hours"`→2.5, `"6-8 hours"`→7.0, `"8-9 hours"`→8.5, `"10+ hours"`→10.0, `"nap"`→null.
    - `importedNoteLayout`: `importedNote("T", "<b>n</b>", listOf("+road_trip", "~park"))` gives `"T\nn\n+road_trip ~park"`; `importedNote(null, null, emptyList())` gives `""`.
  - **`DaylioMappingTest`** (invented names only):
    - `existingToggleMatchedByName`
    - `countTrackerNameGetsDaylioLabelAndClash`: `clashLabel == "Coffee"`.
    - `sleepRangeMapsToSleepHours`
    - `sleepRowsWithoutSleepTrackerBecomeNewTrackers` (Review Focus 2): no sleep tracker, an archived one, and a TOGGLE one.
    - `unusedTagsHidden`
    - `archivedFlagCarried`
    - `newTagsUniqueAgainstExistingAndEachOther`: `"fast food"` and `"fast-food"` give `fast_food` and `fast_food_2`, and with `fast_food` already existing they give `fast_food_2` and `fast_food_3`.
- [ ] **Step 2: Run them to see them fail.** Same filter as Task 1. Expected: FAIL (unresolved).
- [ ] **Step 3: Implement.** For the entity decoder, cover named entities `amp lt gt quot apos nbsp` and numeric `&#N;` and `&#xN;`.
- [ ] **Step 4: Run them to see them pass.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(daylio): note text, token names and default mapping`.

### Task 3: Zip reading

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioReader.kt`
- Create: `core/data/src/androidMain/kotlin/com/lattice/core/data/daylio/JavaZipWalker.kt` and `core/data/src/jvmMain/kotlin/com/lattice/core/data/daylio/JavaZipWalker.kt`. They're identical, about 30 lines each: core/data has no shared JVM source set, so say so in a KDoc line in each.
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioReaderTest.kt`

**Interfaces:**
- Consumes: `BackupSource` (`backup/BackupTransfer.kt`) and the Task 1 codec.
- **Produces the walker:**
  - `fun interface ZipWalker { suspend fun walk(source: BackupSource, visit: suspend (path: String, member: BackupSource) -> Unit) }`;
  - `class JavaZipWalker : ZipWalker`. It throws `DaylioFormatException("This file isn't a Daylio backup.")` when the data isn't a zip, and enforces the 2 GB total.
- **Produces the asset model:**
  - `enum class AssetKind { IMAGE, OTHER }`
  - `data class DaylioAsset(val id: Long, val path: String, val kind: AssetKind, val extension: String)`. The extension is `jpg`, `png` or `heic` for images, and `mp4`, `m4a`, `mov`, `3gp` or `bin` for others.
  - `data class DaylioBackup(val document: DaylioDocument, val assets: Map<Long, DaylioAsset>)`
- **Produces the reader:**
  - `typealias OpenFile = suspend (suspend (BackupSource) -> Unit) -> Unit` (it matches `DocumentActions.openDocument`'s reader);
  - `suspend fun readDaylio(open: OpenFile, zip: ZipWalker): DaylioBackup`.
  - It makes one pass:
    - the member whose name ends in `.daylio`, or the only member that decodes, is the JSON, capped at 64 MB;
    - every other member records its last path segment and its first 16 bytes;
    - each asset row is matched by checksum, and a missing match throws the damaged message;
    - the kind comes from the 16 bytes: JPEG `FF D8 FF`, PNG signature, or `ftyp` with brand `heic|heix|mif1|msf1|avif` are IMAGE, everything else OTHER; `ftyp` brand `M4A ` gives `m4a`, `qt  ` gives `mov`, `3gp*` gives `3gp`, any other `ftyp` gives `mp4`.

- [ ] **Step 1: Write the failing tests:**
  - `readsAssetsByChecksumWithLeadingSlash`: the member `/assets/photos/2022/4/<checksum>` is found.
  - `sniffsKinds`: JPEG and PNG give IMAGE; `ftyp heic` gives IMAGE `heic`; `ftyp M4A ` gives OTHER `m4a`; `ftyp isom` gives OTHER `mp4`; unknown gives OTHER `bin`.
  - `missingAssetMemberIsDamaged`
  - `notAZipIsRefused`
  - `jsonOverCapIsDamaged`: inject a small cap through an `internal` parameter with the default 64 MB.
- [ ] **Step 2: Run them to see them fail.** Expected: FAIL.
- [ ] **Step 3: Implement** `readDaylio` and both `JavaZipWalker` copies.
- [ ] **Step 4: Run them to see them pass.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(daylio): zip reading and asset sniffing`.

### Task 4: Importer

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioImporter.kt`
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/repository/JournalRepository.kt`. Make `rebuildTextRows` `internal`. Move `photoLock` to an `internal` top-level `val journalPhotoLock` in the same file and keep using it. Add the new function below.
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/di/DataKoinModule.kt` (`singleOf(::DaylioImporter)`) and `core/data/src/androidMain/.../di/AndroidDataKoinModule.kt` (`single<ZipWalker> { JavaZipWalker() }`).
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/dao/JournalDao.kt`. Add `@Query("SELECT COUNT(*) FROM entries WHERE occurred_at IN (:ms)") suspend fun countAt(ms: List<Long>): Int`, chunked by 500 at the call site.
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioImporterTest.kt`. It uses `inMemoryLatticeDatabase()`, a fake `PhotoStore` that can refuse or throw, and `FixedAppClock`.

**Interfaces:**
- Consumes: Tasks 1–3.
- **Produces, in `JournalRepository`:** `internal suspend fun insertImportedCheckIn(occurredAtMs: Long, localDate: LocalDate, mood: Mood, note: String, taps: List<TrackerTap>, photos: List<PhotoRef>, nowMs: Long): Long`. Call it inside `writeTransaction`. It inserts a CHECKIN with those values, the TAP events, `rebuildTextRows(note)` and the photo rows.
- **Produces the result types:**
  - `data class DaylioSummary(val entries: Int, val photos: Int, val others: Int)`
  - `data class DaylioImportReport(val entries: Int, val photosLeftOut: Int)`
- **Produces `class DaylioImporter(db: LatticeDatabase, journal: JournalRepository, trackers: TrackerRepository, photoStore: PhotoStore, clock: AppClock)`:**
  - `suspend fun summarize(backup: DaylioBackup): DataResult<DaylioSummary>`. It returns `AppError.ValidationError.InvalidInput("This Daylio backup is already in your journal.")` when any entry exists at any Daylio `datetime`.
  - `suspend fun import(backup: DaylioBackup, rows: List<ActivityRow>, open: OpenFile, zip: ZipWalker, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): DataResult<DaylioImportReport>`. It:
    1. checks for duplicates again;
    2. makes one zip pass that `PhotoStore.add`s each IMAGE asset member, reading at most 50 MB + 1 byte and treating more as refused;
    3. inside `withContext(NonCancellable)` → `journalPhotoLock.withLock` → `db.writeTransaction`: inserts the new trackers (`newTrackerTags`), then each entry in `datetime` order via `insertImportedCheckIn`. Taps come from ExistingTracker, NewTracker and SleepHours; tokens from Place (`~name`) and Context (`+name`) using `tokenName`; Skip writes nothing.
  - Photos keep the entry's `assets` order and leave out the refused ones.

- [ ] **Step 1: Write the failing tests:**
  - `importsCheckInsAtOriginalTimeAndDate`: an entry across midnight in a −5 h offset, imported with the clock in UTC, keeps the Daylio local date. A March DST-change entry is correct too.
  - `mapsMoodTapsSleepAndCountOne`: a toggle tap has value null, sleep has the hours, a chosen count tracker has 1.0, and new trackers are off-board with the archived flag carried.
  - `placesAndContextsComeFromTheTokenLine`: the `entry_contexts` rows hold the tokens, and the note ends with the token line.
  - `noContactsWritten`: `entry_contacts` is empty.
  - `refusedPhotoCountedEntryStays`
  - `oversizedPhotoIsLeftOutNotRead` (Review Focus 3): the fake records the largest byte array it was handed, which is ≤ 50 MB + 1; use an internal cap parameter in the test.
  - `failureMidTransactionWritesNothing`: a fake `JournalRepository` hook (or a tracker tag forced to clash at insert) throws, and afterwards the entry count and tracker count are unchanged.
  - `cancelDuringPhotosWritesNothing` (Review Focus 1): cancel inside the fake's `add`; no entries.
  - `emptyDaylioEntryImportsWithEmptyNote` (Review Focus 4)
  - `secondRunIsRefusedBeforePhotos` (Review Focus 5): run it twice; the second returns the duplicate error and the fake saw no `add`.
- [ ] **Step 2: Run them to see them fail.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the filter, then the whole `:core:data:jvmTest` (the `JournalRepository` change must keep every existing test green). Expected: PASS.
- [ ] **Step 5: Commit** `feat(daylio): importer in one transaction`.

### Task 5: Other attachments, docs, PR 1

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioAttachments.kt`
- Modify: `CLAUDE.md`. Add a `## Daylio import` section with the flow, the format facts, the one-transaction rule and the attachments step. Add `daylio/` to the core/data line under Modules.
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioAttachmentsTest.kt`

**Interfaces:**
- **Produces:**
  - `fun attachmentFileName(date: LocalDate, n: Int, extension: String): String`, which gives `daylio-2022-05-03-1.m4a`;
  - `typealias CreateFile = suspend (name: String, mimeType: String, write: suspend (BackupSink) -> Unit) -> Unit`;
  - `suspend fun saveOtherAttachments(backup: DaylioBackup, open: OpenFile, zip: ZipWalker, create: CreateFile): DataResult<Int>`.
- **Numbering:** `n` counts from 1 per local date of the entry that holds the asset, in `datetime` order. MIME types: `video/mp4`, `audio/mp4`, `video/quicktime`, `video/3gpp`, `application/octet-stream`.

- [ ] **Step 1: Write the failing tests:**
  - `namesFromEntryDateAndContent`
  - `onlyOtherAssetsAreSaved`
  - `streamsWithoutWholeByteArray`: a 10 MB member with a sink that records its largest single write, which stays ≤ 64 KB.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Run the CLAUDE.md verification block,** then the network-permission check. Expected: every task successful, and no permission output.
- [ ] **Step 6: Commit** `feat(daylio): save other attachments; docs`. Push and open PR 1 (data layer).

## PR 2: screen and wiring (`feat/daylio-import-ui`, stacked on PR 1)

### Task 6: ViewModel

**Files:**
- Create: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/daylio/DaylioImportViewModel.kt`
- Modify: `features/settings/.../di/SettingsKoinModule.kt`: `viewModel { DaylioImportViewModel(get(), get(), getOrNull()) }`
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/daylio/DaylioImportViewModelTest.kt`

**Interfaces:**
- Consumes: `DaylioImporter`, `TrackerRepository`, `ZipWalker?`, `readDaylio`, `defaultRows`, `saveOtherAttachments`.
- **Produces the state:** `sealed interface DaylioImportState` with:
  - `Idle`
  - `Reading`
  - `Mapping(summary: DaylioSummary, rows: List<ActivityRow>, groups: List<DaylioTagGroup>, sleepAvailable: Boolean, existingTrackers: List<TrackerEntity>)`
  - `Importing(done: Int, total: Int)`
  - `Attachments(report: DaylioImportReport, count: Int)`
  - `Done(report: DaylioImportReport)`
  - `Failed(message: String)`
- **Produces the class:** `class DaylioImportViewModel(importer: DaylioImporter, trackers: TrackerRepository, zip: ZipWalker?)`, with:
  - `val available: Boolean = zip != null`
  - `val state: StateFlow<DaylioImportState>`
  - `fun onFilePicked(open: OpenFile)`
  - `fun setChoice(tagId: Long, choice: ActivityChoice)`
  - `fun setGroup(groupId: Long, choice: ActivityChoice)`
  - `fun startImport()`
  - `fun saveAttachments(create: CreateFile)`
  - `fun skipAttachments()`
- **Lifetime:** the import runs in the ViewModel scope, and the importer finishes its transaction NonCancellable.

- [ ] **Step 1: Write the failing tests:**
  - `pickReadsThenMaps`
  - `formatErrorShowsMessage`
  - `duplicateShowsMessage`
  - `setGroupChangesEveryRowInGroup`
  - `sleepHoursOnlyForMatchingRowsWhenAvailable`: `setChoice(SleepHours)` on a non-hour row is ignored.
  - `importWithOthersGoesToAttachmentsElseDone`
  - `skipAttachmentsGoesToDone`
- [ ] **Steps 2–4:** run each and watch it fail, implement, then run and watch it pass (`./gradlew :features:settings:jvmTest --max-workers=1`).
- [ ] **Step 5: Commit** `feat(settings): Daylio import view model`.

### Task 7: Screen, Data button, navigation

**Files:**
- Create: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/daylio/DaylioImportScreen.kt`. It holds the `DaylioImportDestination` route and the screen.
- Modify: `DataScreen.kt`. Add an "Import from Daylio" button under the backup import, shown when `available` and documents ≠ null.
- Modify: `SettingsNavigation.kt`. Add the route; `onImportCompleted` is reused for the restart.
- Modify: `DocumentActions.kt`. Add `val createInFolder: (onPicked: (create: CreateFile) -> Unit) -> Unit = {}`.

**Screen:**
- the summary line;
- groups in order, each with "Set all to…";
- rows showing name, uses and a choice dropdown:
  - the existing trackers (toggle and count, unarchived first),
  - "New tracker",
  - "Sleep hours (N h)", only when it applies,
  - "Place", "Context", "Skip";
- a clash note under the row: "Same name as your <label> tracker";
- the Import button, which opens the confirm AlertDialog with the exact copy;
- progress while importing;
- the attachments dialog, then the finish dialog. The finish dialog can't be dismissed, and its "Restart" calls `onImportCompleted`.

- [ ] **Step 1:** Implement. A Compose JVM UI test isn't required. The ViewModel tests cover the logic.
- [ ] **Step 2:** `./gradlew :features:settings:jvmTest :features:settings:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata --max-workers=1`. Expected: PASS.
- [ ] **Step 3: Commit** `feat(settings): Daylio import screen`.

### Task 8: Android pickers, smoke test, PR 2

**Files:**
- Modify: `app/src/main/kotlin/com/lattice/data/DocumentIo.kt`. Add `createInFolder`: `OpenDocumentTree`, then `DocumentsContract.createDocument(tree, mime, name)` per file, written on `Dispatchers.IO`. Take no persistable permission.
- Modify: `app/src/test/kotlin/com/lattice/di/AppKoinGraphTest.kt`, if the new bindings need declaring.
- Create: `tools/make_fake_daylio.py`. It writes an invented `.daylio` with 30 entries across 2 time zones, invented activities in 3 groups (one archived), HTML notes, 5 small generated JPEGs, and 1 `ftyp M4A ` attachment.
- Modify: `CLAUDE.md` (smoke-test instructions for the fake file).

- [ ] **Step 1:** Implement, then run the full CLAUDE.md verification block and the network-permission check. Expected: green and empty.
- [ ] **Step 2: Smoke test on the S10** (R58M41QQW2E, debug build, the invented file only). Push it to `/sdcard/Download/`, then:
  - import it;
  - check the mapping defaults;
  - set one group to Place;
  - import;
  - save the attachment to a folder;
  - check that it restarted;
  - check the timeline dates and photos;
  - check that a second import is refused.

  Remove the pushed file afterwards.
- [ ] **Step 3: Commit** `feat(app): Daylio pickers; fake backup tool`. Push and open PR 2.
