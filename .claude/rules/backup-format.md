---
paths:
  - "core/data/**/backup/**"
  - "core/data/**/db/**"
  - "core/data/**/photos/**"
  - "features/settings/**/Data*.kt"
  - "app/**/data/**"
---

# Export and import

`core/data/.../backup`. Changing any entity means changing its row DTO and, if the meaning changes, bumping `BACKUP_FORMAT_VERSION`.

## The document
- `BackupRepository.snapshot()` reads every table in one read transaction. `BackupCodec` writes it as `BackupDocument` JSON: `app = "lattice"`, `formatVersion = 2`, values exactly as the DB stores them (epoch-ms instants, ISO `localDate`, lowercase enums, ids preserved). Snoozes are not exported.
- `BackupCodec.decode` throws only `BackupFormatException`: a `BackupProblem` code, with `detail` for a damaged file and `version` for a newer one, never copy.
- It refuses non-JSON, another app, any format but 1 or 2 (a higher one asks for an update), missing or unknown fields (every list is required, `photos` and `personPhotos` included) and broken references.
- A format 1 file is read as having no `personPhotos`, with every other check unchanged, and is refused as damaged if it has that field.
- Tracker tags and handles are trimmed and lowercased, as the repositories store them. One the token parser could not have written (`isTokenName`, allowing only the `i\u0307` that lowercasing `İ` makes) or a repeat is refused, so a bad file fails before the "Replace everything?" confirm, never by the unique index after it.
- `personPhotos` rows need an existing person, one per person, the entry photos' name pattern and sizes, and no file name used twice across `photos` and `personPhotos`.
- `replaceAll` deletes and re-inserts everything in ONE write transaction with foreign keys on, so a bad file changes nothing. In it, `sqlite_sequence` is reset after the deletes, missing built-in categories and labels are restored by `builtin_key` after the inserts, and snoozes are cleared.

## The zip and its limits
- Everything streams through `BackupTransfer` (`BackupSink`, `BackupSource`; Android: `ZipBackupTransfer`), never a whole-file `ByteArray`.
- `photos/<file_name>.jpg` entries come first (each full image of an entry's or a person's photo, decrypted, stored), then `backup.json`. A photo that cannot be read is left out with its row and counted (`ExportReport.photosLeftOut`).
- **Caps, checked while streaming:** the zip 2 GB, `backup.json` 64 MB, each image 50 MB, and all unpacked bytes together the zip cap. Every image entry is read with its cap, listed or not: over it the import is refused, never left for `nextEntry` to inflate uncapped. Ids over `MAX_BACKUP_ID` (2^53) are refused.
- Any other entry path, or a row naming a missing image, refuses the import. Images no row lists are ignored.
- An export past the import's caps fails with `BackupTooLargeException`.

## Import, step 1: `prepareImport` changes nothing the app uses
- It accepts only a zip (`PK`) and checks the document. Each listed image is processed again by `PhotoProcessor` (metadata stripped, thumbnails rebuilt) and encrypted into a `photos-import-<millis>` staging folder under a fresh random name, to which its row is rewritten.
- **The photo key** is replaced only if `photo.key` is missing or its Keystore alias is gone, and never while this process holds a working key. That key is written back instead, and only when its file is definitely lost (missing, corrupt, alias gone or failing its GCM check), never after a possibly transient Keystore failure. A key that does not unlock is retried and then refused, with nothing renamed or deleted.
- `discard` deletes a staging folder that was never committed: the confirmation's Cancel, a new pick, `DataViewModel.onCleared`.
- **The confirmation** warns when the file lacks a kind of photo the journal has now: `ImportPreview.photoLoss` (`ALL`, `PEOPLE` for every format 1 file with photos, `ENTRIES`), with `photosRemoved` null when they could not be counted.

## Import, step 2: `commitImport`
- It writes the swap marker (`photos-swap`), replaces the rows in one transaction, swaps the staging folder in as `photos/` and removes the marker.
- **Success means the rows were replaced,** so the caller restarts. The photos are in place, or start-up recovery tries again; while it cannot, the swap stays pending, the restart dialog says so, and each start shows `PhotoRecoveryNotice` once.
- After an error from the transaction it decides by the staged names, or for an import without photos by checking that the rows are the file's plus only the built-ins `replaceAll` restores (`importApplied`).
- **If the process dies in between,** `PhotoSwap.recover()` at start-up finishes the swap if the rows hold any staged name (the names are fresh, so only this import's commit can put them there) and otherwise undoes it. It never installs an empty staging folder.
- Before `photos-old` is deleted, every finish moves back the files the rows hold and the ones younger than the sweep's 24 h grace (photos added during the swap).
- The import runs in place. Then `MainActivity.restartAfterImport()` calls `closeAndReset()` and restarts the process: view models and Koin singletons are stale, and recreating the activity is not enough.
- The Data screen holds Back from the confirmed import until the restart (`DataUiState.holdsBack`): leaving mid-commit would cancel it with the rows maybe replaced and no restart (#28).

## While a swap is pending
`PhotoSwap.hasPendingSwap`: a marker, a staging folder with the `committing` sentinel, or a `photos-old` that recovery could not move back or sort. Meanwhile:
- `AndroidPhotoStore.add` refuses. It checks again, and writes, under the process-wide `PhotoFolderLock` that `PhotoSwap.swap` holds while it moves folders. A retried swap keeps what an earlier `photos-old` still needs before deleting it.
- Export takes the commit lock and first tries to finish the swap; it fails if it cannot.
- A commit refuses, deleting its own never-committed staging. `BackupWorker` retries.
- The Data screen says to restart (`PhotoRecoveryStatus`, bound in `AppKoinModule`).

## Encrypted backups (#195, design `2026-12-25-encrypted-backups-design.md`)
`backup/lock` in `javaSharedMain`; the screens use only `BackupEncryption` (commonMain).
- **It fails closed.** `StoredBackupEncryption` keeps the settings in `noBackupFilesDir/backup.locks`: no file means off, a file that can't be read means **on and broken** (`EncryptionState.Unreadable`), never off. An export or a daily backup then fails and says so. A readable file is only ever written with encryption off, or for `ExportForm.PLAIN`, which only the export dialog asks for.
- **A restore** opens the file with the secret given to `prepareImport` (none: `LOCKED`; another's: `WRONG_SECRET`), then runs every check of an ordinary import on what is inside. The size cap is on the inside. A phone with encryption off or broken takes over the backup's locks just before the rows are replaced, under the commit lock (they are put back if that fails), so no export in between is readable.
- **What is typed** lives only in the view models: never in a `SavedStateHandle`, `rememberSaveable`, a log or a `toString`. The pages that show it call `PrivateScreen()`.
- **One key, two locks.** `BackupLock.make` makes an age key and locks its secret half with the password and with the recovery code. `BackupLocks` (the public half and the two locked copies) is all that may be stored: it can only lock.
- **The file** (`LockedBackup`) is a zip of four members in a fixed order: a readable text whose first line is `lattice-encrypted-backup 1`, the two locks, and `backup.zip.age`, an ordinary backup inside. Anything missing, extra, moved or repeated is refused.
- **`LockedBackup.open` returns only for a whole file:** a missing end shows at the end, so it reads to it. Act on the result after `open`, never inside its block.
- **`BackupLock` and `LockedBackup` are the only users of the age library** (`kage`). A new version of it must pass the whole `backup/lock` test package: the published test files, the official age program both ways (`OfficialAgeTest`; CI sets `AGE_HOME`, set it locally to a folder with age 1.3 or newer), and `BackupLockDeviceTest` on a phone.
- A password costs scrypt 2^17: 128 MB and about a second. Never call it on the main thread, nor in the daily backup, which needs only the public half. More than 2^17 in a file is refused.
- Never log or save the password, the code or a `BackupKey`.

## File pickers
`app/.../data/DocumentIo.kt`, passed into `App(documents = ...)`: create is `application/zip`; open accepts zip and `application/octet-stream`. Pending callbacks live in the process-wide `DocumentCallbacks`, so a result survives the activity being recreated, not process death.
