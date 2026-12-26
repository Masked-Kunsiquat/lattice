---
paths:
  - "**/photos/**"
  - "core/data/**/repository/*Photo*"
  - "features/people/**/photo/**"
  - "app/**/data/**"
  - "features/journal/**/entry/**"
  - "features/journal/**/form/**"
  - "features/journal/**/timeline/composer/**"
  - "features/journal/**/saving/**"
---

# Photos

## Files and key
- `filesDir/photos/<file_name>.img` (full) and `.thumb` (256 px). `file_name` is a random UUID with no extension, named by `entry_photos` and `person_photos` rows.
- Every file is AES-256-GCM over the whole file: `[1 byte version = 1][12-byte IV][ciphertext+tag]`, AAD = the file's own name (`PhotoCipher`, `PhotoFiles`).
- The key is 32 random bytes wrapped by the Keystore AES-GCM alias `lattice_photo_wrap`, in `noBackupFilesDir/photo.key` (`PhotoKeyStore`). Never log it, a file name or photo bytes.
- `BitmapPhotoProcessor` applies EXIF orientation, limits the longest edge to 2048 px (never enlarges), re-encodes JPEG at quality 85 without metadata and makes the thumbnail. It refuses a source over 50 MB or one that does not decode, and takes its sample size from a bounds-only pass.

## Which files are in use
- `PhotoDao.allFileNames` (both tables) is the one answer. Deleting, the sweep, import and start-up recovery all ask it, so none of them can delete a person's photo.
- `JournalRepository` deletes files only after the transaction commits, and only if no row names them by then: one process-wide lock covers each photo-row write and each lookup-and-delete. A draft with `photos = null` keeps the entry's photos; only a list replaces them.
- `PhotoFiles.sweep` deletes files no row names that are older than 24 h, deciding per photo (a younger `.img` or `.thumb` keeps both). `keepRowFiles` decides the same way and also moves a file whose sibling is already back in `photos/`.
- `PhotoMaintenance` (once per process, from `LatticeApp.onCreate`, off the main thread) runs `PhotoSwap.recover()` and then the sweep. Export, both import steps, and `AndroidPhotoStore.read` and `exists` wait for it (`awaitReady`); a failure is logged by exception type and releases them. Swaps: `backup-format.md`.

## A person's photo (#128)
- At most one, a square of at most 1024 px. `PhotoStore.preview` gives the upright photo to crop on; `addSquare` (`processSquare`) crops it by `SquareCrop` fractions, decodes at most 24 megapixels and strips metadata.
- `PersonPhotoRepository` is the only writer of `person_photos`. `set` stores the file, then in one transaction under the photo lock checks the person and switches the row (the new file is deleted if that fails); the old file goes after the commit. `PeopleRepository.delete` reads the name in its own locked transaction and deletes the file after.
- A replaced photo gets a new file name, so nothing has to bust a cache.

## Showing them
- Coil (`core/ui/.../photos`: `PhotoImage`, `createPhotoImageLoader`) decrypts into memory only: no disk cache, a memory cache of at most 15% of app memory, no gif, video or network modules.
- A failed load is retried 3 times (1, 2, 4 s apart) before "This photo can't be opened". With a `fallback` (a person's initials) it draws that instead of the words, and under the photo until it has loaded; entry photos pass none.

## Picking them
- `PhotoPickerIo` has two launchers, for `pick()` and `pickOne()`. Both deliver to the process-wide `PickedPhotoInbox` (a Koin single in `appModule`), which holds a result that arrives while the activity is recreated until the screen that asked is back (`rememberPhotoPicks`), and never hands it to another. Which screen asked is in the activity's saved state too, for a process killed behind the picker.
- One `PhotoStaging` (`photos/`) per form queues picks until the draft is complete (loaded, its staged photos restored, no interrupted save still being checked) and stores them in order; the form only holds the result (`PhotoForm`). Save waits for both, and no photo is added or removed during a save.

## Unsaved writing survives a background kill
- **Drafts:** the entry form mirrors its content into its `SavedStateHandle` on every change (`form_draft`, `FormDraft`; JSON, enums by name). It is not saved when the JSON is over `DRAFT_TEXT_CAP` (100,000 characters, more than a Bundle could carry). A restored form wins over the database, and a save clears it.
- A restore keeps a staged photo whose file exists (`PhotoStore.exists`, never a decrypt check) and never drops the entry's own saved photos.
- **Save markers** (`form_saving`, `composer_saving`) all come from one `SaveSettler` (`saving/`), which keeps the `SaveMarker`, takes it back after a failed save and looks for the save after a restore; the form and the composer only show what it reports (`Settling`). A marker is kept from the start of a save until the form closes or the save fails: the first save's start time and the submitted text's hash, valence and time, so they hold even when the draft was over the cap.
- A form restored with a marker, with or without a draft, is locked while `JournalRepository.findSaved` checks whether that save landed. If it did, the form closes as saved instead of offering a second save that would add a duplicate. If the check fails, it stays locked, and Save (enabled whatever the form holds) checks again.
- Form edits are ignored while a save runs.
- **The composer** does the same with `composer_draft` and `composer_saving`. It keeps the box until the unknown-handle prompts are answered: restored after a save that landed, it asks again and then clears; after one that never landed, it keeps the text unlocked.
