# Photos on entries: design

Date: 2026-12-06. Status: draft for the owner's review.

## Why

The owner wants to see their photos alongside the entries they belong to, when scrolling back through the journal. There is a second reason too: the next project, the Daylio import, brings in 103 photos from 2021 to 2023. "I'd hate if we lost old photos from entries." So photos must be in place before the import, which will reuse what this project builds.

A gallery of all photos may come later. It is not part of this project.

## Goals

- Attach any number of photos to an entry or a check-in (both are rows of `entries`; a check-in's photos go with its note).
- Photos show:
  - **Timeline:** up to 3 small square thumbnails under the entry's text, then "+N" when there are more (the owner chose this, option A).
  - **Read view:** all photos in a grid of 3 columns under the text. Tapping one opens the full-screen viewer.
  - **Full-screen viewer:** swipe between the entry's photos, pinch to zoom, back to leave. There is no share button.
- Photos stay as private as the journal. They are encrypted on the device, and no readable copy is ever written there.
- Export, import and the automatic backup include the photos. A restore brings them all back.
- Photos can be added for any date. The Daylio import will use the same entry point.

## Non-goals

- No gallery of all photos (later).
- No video, and no audio (audio is issue #26).
- No captions, cropping or editing.
- No sharing out of Lattice.
- Backups stay unencrypted, as they are today. Encrypting backups is a separate project.
- iOS: the shared code compiles there (every module targets iOS), but there is no iOS photo store and no picker.

## Anti-goals (a failure even if it works)

- A readable photo anywhere in app storage or cache. That includes an image loader's disk cache, a temp file left after a crash, or a thumbnail cache.
- Any new permission: no storage permission, no media permission, no INTERNET.
- Location or other camera metadata kept inside the stored photo.
- An import that fails halfway and leaves the journal from one backup with the photos from another, or no photos.
- Deleting a photo, or an entry with photos, without the existing confirmation dialog.

## Constraints from the project

- Every rule in CLAUDE.md applies. In particular:
  - time comes from `AppClock` only;
  - repositories return `DataResult` and rethrow `CancellationException`;
  - destructive actions need an `AlertDialog`;
  - nothing logs journal content.
- Room schema changes need a migration and a new committed schema. The database is currently at version 2, so this becomes **version 3**, with `MIGRATION_2_3` and `3.json`.
- Backup format changes need `BACKUP_FORMAT_VERSION` bumped. It is currently 2, so it becomes **3**. Files in formats 1 and 2 must still import.
- Android backup and device transfer already exclude every domain. Photo files sit inside those domains, so they are excluded too.
- PRs stay under about 100 files.

## Approaches considered

- **A. Encrypted files, listed in the database (chosen by the owner).** Each photo is a file in app-private storage, encrypted with a photo key, and that key is wrapped by the Android Keystore the same way the database key is. A table lists each entry's photos. Backups become a zip: the JSON plus the photos. Trade-off: the most code. Files and rows have to be kept consistent, and leftover files have to be swept up.
- **B. Photos stored inside the SQLCipher database.** The encryption comes for free. But Android's cursor window limits large fields; hundreds of photos make the database large and slow; and today's backup snapshot reads every row into memory. Rejected.
- **C. Plain files in private storage.** The simplest. But it relies only on the phone's own storage encryption, which protects data only while the phone is locked. That is weaker than what Lattice promises for the journal. Rejected.

## Design

### Data

A new table `entry_photos`:

| column | type | notes |
|---|---|---|
| `id` | Long PK autoincrement | |
| `entry_id` | Long, FK → `entries.id`, `ON DELETE CASCADE`, indexed | |
| `file_name` | String, unique | random UUID, no extension; names both files (below) |
| `position` | Int | order within the entry, 0-based |
| `width`, `height` | Int | of the stored (shrunk) image; lets the UI lay out before decoding |
| `added_at` | Long epoch ms | from `AppClock` |

- `MIGRATION_2_3` creates the table with SQL copied from `3.json`. `MigrationTest` is extended to cover it.
- A photo's row and its files go together:
  - a row exists only if its files were written first;
  - files without a row are swept up (see Consistency).

### Storage and encryption (Android)

- **Location:** files live in `filesDir/photos/`. Each photo has two files, `<file_name>.img` (the full photo) and `<file_name>.thumb` (a thumbnail about 256 px on the longest edge).
- **Key:**
  - A 32-byte random photo key, separate from the database key.
  - It is wrapped by its own Keystore AES-GCM key, alias `lattice_photo_wrap`, and stored in `noBackupFilesDir/photo.key`. This mirrors `DatabaseKeyStore`.
  - It is created the first time a photo is stored.
- **File format:**
  - Each file is encrypted whole with AES-256-GCM.
  - Layout: a 1-byte version (1), a 12-byte random IV, then the ciphertext and tag.
  - The AAD is the file's own name, so swapped or renamed files fail to decrypt.
  - Photos are shrunk on the way in (below), so whole-file encryption in memory is fine. There is no streaming cipher.
- **Never written in plain form:**
  - Decoding and encrypting happen in memory. Nothing readable touches disk.
  - The image loader keeps a memory cache only, with its disk cache off.
- **Keeping the key out of logs:** the photo key is never logged, like the passphrase.
- **Lost key:**
  - If `photo.key` is missing or cannot be unwrapped while the database opens fine, photos show a placeholder ("This photo can't be opened") and nothing else breaks.
  - The key-lost "Start fresh" flow (`LostDatabaseRecovery`) also renames `photos/`, every import leftover beside it (`photos-import-*`, `photos-old`, `*.discard` folders, then the `photos-swap` marker) and `photo.key` to `.lost-<millis>` (with a counter if that name is taken), in the same never-delete way it treats the database, and before the database files.
- **Shared code:**
  - `PhotoStore` is an interface in `core/data` common code: write a photo from bytes (returning `file_name`, `width`, `height`), read the full image or the thumbnail as bytes, delete by name, and list all names.
  - The Android version lives in `core/data` androidMain.
  - JVM tests use an in-memory or temp-dir fake.
  - iOS has no binding.

### Adding a photo

- **Picker:** Android's photo picker (`PickMultipleVisualMedia`, images only), so Lattice needs no permission. Like `documents`, the picker is passed into `App(...)` from `MainActivity`.
- **Processing each picked image:**
  - decode it, applying its EXIF orientation;
  - shrink it so the longest edge is at most **2048 px** (never enlarge);
  - re-encode it as JPEG at quality **85**, which drops all metadata, location included;
  - make the thumbnail the same way at **256 px** on the longest edge;
  - encrypt both and write them.
- **Daylio:** the import will call the same "store from bytes" path. The owner chose "come in as they are", which means the photos come in, not that they skip processing: they still get oriented, shrunk if larger, and stripped.
- **Editor:**
  - The editor holds a list of draft photos.
  - A newly picked photo is processed and its files are written straight away, as a staged file with no row yet. Its thumbnail shows in the editor.
  - On save, the entry and its `entry_photos` rows are written in one transaction, in the order shown.
  - ✕ on a photo asks first ("Remove this photo?"), then removes it from the draft. The files are deleted after the save commits.
  - Cancelling the edit leaves staged files for the sweep.
- **Check-in:** the photos row sits with the note ("Add a note" area). It works the same way and saves with the check-in. A check-in can have photos with no note text (builder's call, made in review): the "Add photos" button is always shown beside "Add a note".
- **Bounds:** an image is first read for its size only, then decoded with a sample size that keeps it near 2048 px, so a huge image never decodes at full size. A picked or imported file over 50 MB, or one that does not decode, is refused. In the editor that shows a message; in an import it refuses the whole file. (Builder's call, made in review.)
- **Order and limits:** photos stay in the order they were added. There is no reordering in this project, and no limit on the number.

### Consistency

- **Rows are the truth.** Deleting an entry cascades to its rows, and its files are deleted after the commit, and only if no row names them by then (another save may have taken one). A save whose draft has no photo list (`photos = null`) keeps the entry's photos; only a list, empty included, replaces them.
- **Sweep:**
  - runs at app start, in the background, after the database opens;
  - deletes any photo files with no row whose file time is older than **24 hours** (so a draft open right now is not swept);
  - also deletes any leftover import staging folder (see Import).
- A row whose file is missing shows the placeholder. It is never deleted automatically.

### Showing photos

- **Image loading:** Coil 3 (Compose Multiplatform), with a custom fetcher. It reads from `PhotoStore`, decrypts, and hands Coil the bytes, keyed by `file_name` plus the variant (thumbnail or full). The memory cache is on and the disk cache is off.
- **Timeline:** thumbnails, up to 3, then "+N".
- **Read view:** a 3-column grid of thumbnails.
- **Viewer:** the full image, in a `HorizontalPager` with pinch to zoom.
- **Accessibility:** each photo's content description is "Photo N of M".

### Export, import and automatic backup (format 3)

- **Export and automatic backup** write a **zip**:
  - `backup.json`: today's `BackupDocument` with `formatVersion = 3` and a new `photos` list (the rows' fields, `file_name` included);
  - `photos/<file_name>.jpg`: each full image in plain form.
  - Thumbnails are not exported; they are rebuilt on import.
- **Size:** the zip is written as a stream to the SAF output, never built in memory.
- **File names:**
  - export suggests `lattice-backup-<date>.zip`;
  - the automatic backup writes `lattice-backup-<AppClock.today()>.zip`;
  - retention keeps the newest 7 by date and counts `.json` and `.zip` together, so older JSON backups age out normally.
- **Import** accepts the three formats:
  - **format 1 or 2 JSON:** as today. Imported entries get no photos. Import is a full replace, so the existing photos are deliberately removed: the import goes through the same swap with an empty staging folder. The existing import confirmation also states how many photos will be removed when there are any. (Builder's call, made in review.)
  - **format 3 zip:** read as a stream. The import is refused if `backup.json` is missing, if the codec refuses it, if a `photos` row names a file that is not in the zip, or if a zip entry's path is not `backup.json` or `photos/<name>.jpg` (zip-slip). Image files in the zip that no row lists are ignored.
  - **a format 3 JSON on its own** (no zip) is refused, because it would lose photos.
- **Import order, so a bad file changes nothing:**
  1. Decode and check `backup.json`.
  2. Process and encrypt every photo into `filesDir/photos-import-<millis>/`, building the thumbnails along the way. Each photo is staged under a **fresh random file name**, never the backup's, and the imported rows are rewritten to it, so a staged name can only reach the database through this import's transaction. (Review fix.)
  3. Run `replaceAll` (one transaction), which now includes `entry_photos`.
    4. Only if it commits, move the current `photos/` aside, move the staging folder into place, and delete the old folder.
  5. If anything fails before step 4, delete the staging folder and leave everything unchanged.
  6. Before step 2 a zip import makes sure there is a photo key. It replaces the key only when it is definitely gone: `photo.key` is missing, or its Keystore alias does not exist (the old file is then copied to `photo.key.lost-<millis>` before the atomic replace). It never replaces a key this process holds and that works; if that key's file or alias is gone (or the file no longer unwraps to it), the key is wrapped again and written back instead, and the old file is kept as a `photo.key.lost-<millis>` copy (skipped when an identical copy already exists). Every write of `photo.key` goes through `photo.key.tmp` and one atomic rename: `photo.key` is copied, never moved, beforehand, and a complete `.tmp` left by an interrupted write is finished before the key is read or replaced (by the import too) rather than a new key being made, and a `.tmp` that unwraps is never set aside; only a key that fails its GCM check, a corrupt file or a gone alias counts as broken, while a Keystore read failure is rethrown. A key that exists but does not unlock (possibly a transient Keystore failure) is tried three times and then the import stops with "Photos can't be unlocked right now", renaming and deleting nothing; the import never deletes a Keystore alias. The old unreadable files are replaced in step 4. (Review fix.)
- **Interrupted import:** a marker file, `photos-swap`, naming the staging folder is written before step 3 and removed after step 4. At start-up, before the sweep, a marker means an import was interrupted. Recovery is idempotent, so a crash during recovery is fine. (Builder's call, made in review.)
  - **Rows committed:** the `entry_photos` names include at least one name in the staging folder. The staged names are fresh, so this is proof; rows added after the commit (a photo saved while the swap was pending) do not hide it. Recovery finishes the swap:
    - if `photos/` still exists, move it to `photos-old`;
    - move the staging folder to `photos/`;
    - delete `photos-old`;
    - remove the marker.
  - **Not committed:** the rows hold none of the staged names (or the staging folder is empty, which proves nothing, so recovery never installs it; if such an import did commit, the old files are orphans the sweep removes). Recovery first moves `photos-old` back to `photos/` if `photos/` is missing, then deletes the staging folder, and removes the marker.
  - The check is made only while the staging folder exists. If it is gone, recovery moves `photos-old` back to `photos/` if `photos/` is missing (an undo that stopped half-way), and otherwise deletes `photos-old`; then it removes the marker.
  - Without a marker, a staging folder is installed only if the commit wrote its `committing` sentinel, every `.img` has its `.thumb`, and the rows hold one of its names (the marker's rename was lost); any other staging folder is deleted.
  - After the transaction reports an error or throws, the commit asks the rows the same question: if they hold a staged name, the import succeeded even if the folder move failed (the marker stays and start-up recovery finishes it). An import without photos has no staged name, so its rows are compared with the file's instead; equal rows are a success.
  - Before `photos-old` is deleted, every finish moves back into `photos/` the files the rows hold (a photo saved during the pending swap) and the files younger than the sweep's 24 h grace (a photo added in an editor and not saved yet).
  - A staging folder with the `committing` sentinel counts as a pending swap too (its marker was lost and adoption failed): adding photos, export and the automatic backup wait, and the Data screen says "Some photos are still being restored. Restart Lattice to try again." While a marker exists, adding a photo is refused ("This photo can't be added right now.") and the automatic backup waits.
- **A photo that can't be read at export time** (its file is missing, deleted after the snapshot, or can't be decrypted): its row is left out of the zip, so the zip always imports. Export then says "N photos couldn't be included". The automatic backup still succeeds; the Data screen shows the same note from the last run. Nothing about the photo is logged except the count. (Builder's call, made in review.)
- **Size cap:** the 64 MB import cap applies to JSON. A zip gets a separate cap of 2 GB, checked as it streams. An export (manual or automatic) that would pass either cap stops with an error instead of writing a backup that could not be restored. (Review fix.)
- **Export and import commits** take the same lock; an export first finishes a pending swap and fails while one cannot finish, so a backup never silently lacks the photos of a committed import. (Review fix.)
- **Daylio size estimate:** 103 photos at about 300–600 KB each, after shrinking, adds roughly 30–60 MB to each backup. That is acceptable, and the retention of 7 bounds it.

### Copy

- "Photos" (section label)
- "Add photos" (the "+" button's accessible name)
- "Remove this photo?" with "Remove" and "Cancel"
- "This photo can't be opened" (placeholder)
- "Photo N of M" (content description)

## Delivery

Two stacked PRs, each under about 100 files:

1. **Data:**
   - schema v3 and its migration;
   - `PhotoStore` (interface, Android encryption, JVM fake);
   - the `entry_photos` DAO and the repository changes (save with photos, delete);
   - the sweep, recovery renames, and the backup format 3 zip (export, import, automatic backup, retention);
   - CLAUDE.md updates.
2. **UI:**
   - the picker plumbing;
   - the editor and check-in photo rows;
   - timeline thumbnails, the read-view grid and the viewer;
   - Coil.

## Left to the builder

- Package and class names beyond those named here.
- How the editor holds draft photos in a saveable form across rotation (staged `file_name`s are enough).
- The exact sweep scheduling, as long as it runs after the database opens and off the main thread.
- The test split between JVM and instrumented. Encryption and Keystore need a device test, as `EncryptedDatabaseTest` does.
