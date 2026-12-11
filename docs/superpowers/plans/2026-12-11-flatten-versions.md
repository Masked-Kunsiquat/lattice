# Flatten Schema and Backup Versions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restart the Room schema at version 1 with no migrations, and the backup format at 1, read only from the export zip.

**Architecture:** Delete history rather than add anything. The Room entities don't change; only the declared version, the migrations and the exported schema files do. The backup document doesn't change either; only its version number and the decode and import paths that accepted older shapes do. Everything else (crash-safe import, `replaceAll` restoring built-ins, `importApplied`) stays as it is.

**Tech Stack:** Kotlin Multiplatform, Room KMP (schema export to `core/data/schemas/`), kotlinx.serialization, Android host tests.

**Spec:** `docs/superpowers/specs/2026-12-11-flatten-versions-design.md`

## Global Constraints

- Database `version = 1`. No `fallbackToDestructiveMigration*` of any kind.
- `BACKUP_FORMAT_VERSION = 1`. Only format 1 is read. A higher number gives the existing "This export was made by a newer version of Lattice (format N). Update Lattice to import it."; 0, negative or missing gives "This Lattice export has no valid format version."
- Import accepts only a zip. Every document list, `photos` included, is required.
- Seeding on a new database is unchanged: 12 trackers; built-in categories `notes`, `likes`, `dislikes`; built-in labels `family`, `friend`, `work`.
- The photo file format (version byte `01`) is unchanged.
- Gradle: `--max-workers=1`, one invocation at a time, lint never in the same invocation as assembleDebug, and `./gradlew --stop` afterwards.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Claude-Session: https://claude.ai/code/session_01VDLXTtbr4tNrcuRwLSgfCA`. Don't commit `.idea/`, `.superpowers/` or `tools/`.

## Review Focus

1. A non-zip file picked for import (an old `.json`, a `.txt`, random bytes) must be refused with a plain message, and must leave no staging folder behind. The test is in Task 2.
2. A zip whose `backup.json` says format 2 or 3 must be refused, with nothing staged left behind and nothing changed. Exports write `backup.json` last, so its photos are processed before the refusal. Test in Task 2.
3. A zip export with no photos must still import and replace the rows, and must clear existing photos. This used to be covered by the v2 JSON tests, which Task 2 rewrites as zips.
4. A new install must still seed every tracker, category and label. Test in Task 1.
5. The Room schema export must produce exactly one `1.json`, with no stale `2.json` or `3.json` left beside it. Checked by the file listing in Task 1.

---

### Task 1: Database version 1

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/LatticeDatabase.kt`: `version = 1`, remove `.addMigrations(...)`, update the KDoc on line 42.
- Delete: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/Migrations.kt`. Move `seedPeopleMemory(connection: SQLiteConnection)` and the constants it uses, unchanged, into `LatticeDatabase.kt` beside the tracker seeding.
- Delete: `core/data/schemas/com.lattice.core.data.db.LatticeDatabase/1.json`, `2.json`, `3.json`. The build exports a fresh `1.json`, which is committed.
- Delete: `core/data/src/jvmTest/kotlin/com/lattice/core/data/db/MigrationTest.kt`.
- Modify: `core/data/src/androidDeviceTest/kotlin/com/lattice/core/data/db/EncryptedDatabaseTest.kt`: delete `migratesEncryptedV1ToV2`, `v1Schema` and `createEncryptedV1`.
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/db/FreshInstallSchemaTest.kt`.

**Interfaces:**
- Produces: `seedPeopleMemory(connection: SQLiteConnection)` now lives in `LatticeDatabase.kt`, with the same signature and visibility as now.

- [ ] **Step 1: Write the test.** `seedsBuiltInCategoriesAndLabels` in `FreshInstallSchemaTest` asserts:
  - `SELECT builtin_key FROM detail_categories ORDER BY sort_order` returns `["notes", "likes", "dislikes"]`;
  - `SELECT builtin_key FROM relationship_labels ORDER BY sort_order` returns `["family", "friend", "work"]`.

  Also add `databaseIsVersionOne`, asserting `PRAGMA user_version` is `1`.
- [ ] **Step 2: Run it.** `./gradlew --max-workers=1 :core:data:jvmTest --tests '*FreshInstallSchemaTest*'`. Expected: `databaseIsVersionOne` FAILS (the version is 3); the seed test passes already (it guards the move).
- [ ] **Step 3: Implement.** Make the edits and deletions listed above.
- [ ] **Step 4: Regenerate the schema.** Run `./gradlew --max-workers=1 :core:data:jvmTest`. Expected: PASS. `ls core/data/schemas/com.lattice.core.data.db.LatticeDatabase/` shows only `1.json`, and that file's `"version": 1` sits with the `entry_photos` table among its entities.
- [ ] **Step 5: Check for leftovers.** `grep -rn "MIGRATION_\|Migrations.kt\|2.json\|3.json" --include=*.kt --include=*.md core app CLAUDE.md` should return only CLAUDE.md lines; Task 2 rewrites those.
- [ ] **Step 6: Commit.** `chore(data): restart the database schema at version 1`.

### Task 2: Backup format 1, zip only

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/backup/BackupDocument.kt:40`: `BACKUP_FORMAT_VERSION = 1`. Update any KDoc that names format 2 or 3.
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/backup/BackupCodec.kt`:
  - delete `decodeStandalone`, the `standalone` parameter, `upgradeV1`, `upgradeV2`, `V2_KEYS` and `STANDALONE_V3`;
  - `decode` refuses any version other than `BACKUP_FORMAT_VERSION`, using the two messages in Global Constraints;
  - update the KDoc.
- Modify: `core/data/src/androidMain/kotlin/com/lattice/core/data/backup/ZipBackupTransfer.kt`:
  - delete `prepareJson`;
  - when the first two bytes aren't `PK`, `prepareImport` throws `BackupFormatException(NOT_A_BACKUP)` with `NOT_A_BACKUP = "This file isn't a Lattice backup. Choose a Lattice export (.zip)."`;
  - update the class KDoc (line 44 on).
- Modify: `app/src/main/kotlin/com/lattice/data/DocumentIo.kt:17,64-66`: drop `JSON_MIME` and `"text/plain"`; open with `arrayOf(ZIP_MIME, "application/octet-stream")`; update the comment.
- Merge and delete: `core/data/src/jvmTest/.../backup/BackupRepositoryV2Test.kt` and `BackupRepositoryV3Test.kt`, into a new `BackupRepositoryTest.kt`:
  - **keep:** `roundTripsEveryTable` (renamed from `roundTripsEveryV2Table`), `aCustomCategoryNamedLikeABuiltInStaysCustom`, `aFileMissingABuiltInGetsItBack` (renamed), `importClearsSnoozes`, `rejectsBrokenReferences` (renamed), `aFileMustHaveEveryKey` (renamed; now `photos` is required too), `roundTripsPhotos` (renamed from `v3RoundTripsPhotos`), `photoForMissingEntryIsRefused`, `badFileNameIsRefused`, `duplicateFileNameIsRefused`, `badNumbersAreRefused`, `replaceAllReplacesPhotos`, `aBadPhotoRowChangesNothing`;
  - **drop:** `exportsFormat3`, `importsV1FileWithEmptyNewTables`, `upgradedV1DocumentReEncodesAndDecodes`, `v1FileContainingANewTableIsRejected`, `v2FileImportsWithNoPhotos`, `v2FileWithPhotosIsRefused`.
- Modify: `core/data/src/jvmTest/.../backup/BackupCodecTest.kt`: fixtures say `"formatVersion": 1`; `rejectsFutureVersionWithoutTouchingData` uses format 2.
- Modify: `core/data/src/androidHostTest/.../backup/ZipBackupTransferTest.kt`:
  - replace `v2Json()` with `noPhotosZip(doc: BackupDocument = document(emptyList())): ByteArray`, which is `zip("backup.json" to json(doc))`. Use it at the former `v2Json()` call sites (about lines 341, 477, 639 and 653);
  - rename `v2JsonImportRemovesPhotos` to `anExportWithoutPhotosRemovesPhotos`. It should still assert `renewCalls == 1`, or whatever a zip import does today: check `prepareZip`, which renews the key. Update that one assertion and its comment to match the zip path.
- Modify: `app/src/test/kotlin/com/lattice/backup/BackupRetentionTest.kt`, only if its `.json` names refer to backup format. The retention of older `.json` backup files stays; it's file housekeeping, not the format.
- Modify: `CLAUDE.md`, Room and Export/import sections:
  - Room: `version 1`, one committed `1.json`, "every schema change needs a migration from 1 and a new committed schema version";
  - no `MIGRATION_*` and no `MigrationTest`;
  - seeding runs in `onCreate` only;
  - Export/import: `formatVersion = 1`, zip only;
  - drop the format 1/2 JSON sentences, the format 3 standalone refusal and the "older JSON" picker types.

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `BackupCodec.decode(bytes: ByteArray): BackupDocument` (the only decode); `ZipBackupTransfer.NOT_A_BACKUP`.

- [ ] **Step 1: Write the failing tests.**
  - `ZipBackupTransferTest.aFileThatIsNotAZipIsRefused`: for each of `json(document(emptyList()))`, `"hello".encodeToByteArray()` and `byteArrayOf()`, the result is `DataResult.Error` holding a `BackupFormatException` whose message is `NOT_A_BACKUP`. Also `assertNoStaging()` and `renewCalls == 0`.
  - `ZipBackupTransferTest.aZipOfAnOlderFormatIsRefusedAndLeavesNothing`: a zip of a `backup.json` whose `formatVersion` is rewritten to `3`, with `photos/$A.jpg` placed before it, is refused. Assert `assertNoStaging()`.
  - `BackupCodecTest.onlyFormatOneIsRead`:
    - `formatVersion` 0 gives "no valid format version";
    - 2 gives a message containing "newer version";
    - a format 1 document with `photos` removed gives "incomplete or damaged".
- [ ] **Step 2: Run them.** `./gradlew --max-workers=1 :core:data:testAndroidHostTest :core:data:jvmTest`. Expected: the new tests FAIL. JSON is still accepted, and 2 and 3 aren't "newer".
- [ ] **Step 3: Implement** the codec, transfer and DocumentIo changes above.
- [ ] **Step 4: Fold the old tests** into `BackupRepositoryTest`, rewrite the fixtures, and update CLAUDE.md as listed.
- [ ] **Step 5: Run the full verification** from CLAUDE.md:
  - the `test ... :shared:compileCommonMainKotlinMetadata` list;
  - then `lint` alone;
  - then `assembleDebug` alone;
  - then the no-network-permission check;
  - then `./gradlew --stop`.

  Expected: all pass, and the permission check prints nothing and exits 0.
- [ ] **Step 6: Check for leftovers.** `grep -rniE "format (1|2|3)|v1|v2|v3|decodeStandalone|standalone|JSON_MIME" --include=*.kt core app` should return nothing that refers to backup formats.
- [ ] **Step 7: Commit.** `chore(backup): restart the backup format at 1, zip only`.

After both tasks: run one whole-branch review on opus, never Fable. Then push and open the PR. Its body must say that both debug installs must be uninstalled after the merge.
