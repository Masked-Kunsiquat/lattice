# Person Photos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Each person can have one encrypted, backed-up photo, cropped to a round face when picked and shown wherever their initials show.

**Architecture:** A `person_photos` table names one stored photo per person; `PersonPhotoRepository` is its only writer and shares the journal's photo lock and clean-up. The one "which files are in use" query covers both tables. In the UI, `PersonFace` replaces `InitialsFace` and reads one app-wide map, and the crop is a state of the person page, not a route.

**Tech Stack:** Kotlin Multiplatform, Room KMP, kotlinx.serialization, Compose Multiplatform, Coil, Koin.

**Spec:** `docs/superpowers/specs/2026-12-24-person-photos-design.md`

**Two PRs:** PR 1 is Tasks 1 to 4 (data, clean-up, backups). PR 2 is Tasks 5 to 8 (crop screen and faces), and closes #128.

## Global Constraints

- One photo per person. Only a square of at most 1024 × 1024 px is kept, plus the 256 px thumbnail; JPEG quality 85, no metadata.
- Schema version 3 through `MIGRATION_2_3`, its SQL copied from the generated `3.json`. `1.json` and `2.json` are never edited.
- `BACKUP_FORMAT_VERSION = 2`. Version 1 files import; anything newer than 2 is refused as today.
- Every write of a photo row, and every lookup-and-delete of photo files, runs under `journalPhotoLock`. Files are deleted only after the transaction commits.
- Never log a file name, a key, photo bytes or a person's name.
- Decode at most 24 megapixels for a crop.
- Zoom 1× (the photo just covers the window) to 5×. The photo always fills the window.
- Destructive actions go through `ConfirmDialog`. Text in `composeResources`. No new dependency.
- `versionCode` is raised by the release that ships this, not by these PRs.

## Review Focus

1. Restoring a version 1 backup that has entry photos while people have photos: the confirmation says those will be removed. (Task 4)
2. The person is deleted while their photo is being saved: an error, no row, and the new file is deleted. (Task 2)
3. A sideways or mirrored camera photo: the crop matches what the circle showed. (Task 3)
4. A photo picked while Android recreates the activity still reaches the crop screen of the same person. (Task 7)
5. A person's photo file that can't be opened: initials, never an error text inside a 40 dp face. (Task 5)

---

## PR 1: storage, clean-up and backups

### Task 1: The table, and one answer to "which files are in use?"

**Files:**
- Modify: `core/data/src/commonMain/.../db/entities/PhotoEntities.kt`, `db/dao/PhotoDao.kt`, `db/LatticeDatabase.kt`, `db/Migrations.kt`
- Create: `core/data/schemas/com.lattice.core.data.db.LatticeDatabase/3.json` (generated)
- Test: `core/data/src/jvmTest/.../db/MigrationTest.kt`, `FreshInstallSchemaTest.kt` (version 3), `core/data/src/androidDeviceTest/.../db/EncryptedDatabaseTest.kt`

**Interfaces (produces):**

```kotlin
/** One photo per person; the row goes with the person, its file by the clean-up. */
@Entity(tableName = "person_photos", /* FK people.id CASCADE; unique index on file_name */)
data class PersonPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "file_name") val fileName: String,
    val width: Int,
    val height: Int,
)
// PhotoDao
suspend fun allFileNames(): List<String>          // entry_photos UNION ALL person_photos
suspend fun count(): Int                          // both tables
suspend fun personPhotoCount(): Int
fun personPhotos(): Flow<List<PersonPhotoEntity>>
suspend fun personPhoto(personId: Long): PersonPhotoEntity?
suspend fun putPersonPhoto(row: PersonPhotoEntity)   // @Upsert
suspend fun deletePersonPhoto(personId: Long): Int
```

- [ ] **Step 1: Write the failing tests.** `versionTwoBecomesThree`: a version 2 database with an entry, a person and an entry photo migrates and validates, all rows intact, `person_photos` empty. `aVersionOneJournalReachesThree`: through `getDatabaseBuilder`. `namesInUseCoverBothTables`: one entry photo and one person photo; `allFileNames()` holds both, `count()` is 2, `personPhotoCount()` is 1.
- [ ] **Step 2: Run** `:core:data:jvmTest --tests "*MigrationTest*" --tests "*FreshInstallSchemaTest*"`. Expected: they don't compile.
- [ ] **Step 3: Implement.** Bump the version to 3, build once to generate `3.json`, copy its SQL into `MIGRATION_2_3`, register it. Extend `EncryptedDatabaseTest`'s version 1 case to expect version 3.
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(data): a photo row per person, and one list of files in use (#128)`

### Task 2: Setting and removing a person's photo

**Files:**
- Create: `core/data/src/commonMain/.../repository/PersonPhotoRepository.kt`, `.../photos/SquareCrop.kt`
- Modify: `.../photos/PhotoStore.kt`, `.../repository/JournalRepository.kt` (`deleteFilesQuietly` becomes `internal`), `.../repository/PeopleRepository.kt` (`delete`), `.../di/` module, `core/data/src/jvmMain/.../testing/InMemoryPhotoStore.kt`
- Test: `core/data/src/jvmTest/.../repository/PersonPhotoRepositoryTest.kt`, the people repository's tests

**Interfaces (produces):**

```kotlin
/** A square of the upright photo: [left] and [top] as fractions of its width and height, [side] as a fraction of its shorter edge. */
@Serializable data class SquareCrop(val left: Float, val top: Float, val side: Float)
/** The upright photo to crop on, as JPEG bytes, at most 2048 px on its longest edge. */
class PhotoPreview(val bytes: ByteArray, val width: Int, val height: Int)

// PhotoStore
suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview>
/** As add, but keeps only [crop], at most 1024 px square. */
suspend fun addSquare(bytes: ByteArray, crop: SquareCrop): DataResult<StoredPhoto>

class PersonPhotoRepository(db: LatticeDatabase, journal: JournalRepository, photoStore: PhotoStore) {
    /** Every person's photo by person id, live. */
    val photos: Flow<Map<Long, PhotoRef>>
    suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview>
    suspend fun set(personId: Long, bytes: ByteArray, crop: SquareCrop): DataResult<Unit>
    suspend fun remove(personId: Long): DataResult<Unit>
    suspend fun count(): DataResult<Int>
}
```

- `set`: store the new file, then in one transaction under the lock check the person exists, read the old name and upsert; after the commit, delete the old file through `journal.deleteFilesQuietly`. If the transaction fails, delete the new file the same way.
- `PeopleRepository.delete` reads the photo's name in the same locked transaction as the delete, then calls `journal.deleteFilesQuietly`.

- [ ] **Step 1: Write the failing tests:** `setShowsInPhotos`, `replacingDeletesOnlyTheOldFile`, `removingDeletesTheFile`, `deletingAPersonDeletesTheirFile`, `settingForAMissingPersonKeepsNoFile` (error, no row, the new name in `store.deleted`), `deletingAnEntryLeavesPeoplesPhotos`, `aRefusedPhotoChangesNothing` (`store.fail = true`; the old photo stays), `renamingAPersonKeepsTheirPhoto`.
- [ ] **Step 2: Run** `:core:data:jvmTest --tests "*PersonPhotoRepositoryTest*"`. Expected: they don't compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run `:core:data:jvmTest`.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(data): set, replace and remove a person's photo (#128)`

### Task 3: Cropping on Android

**Files:**
- Modify: `core/data/src/androidMain/.../photos/AndroidPhotoStore.kt`, `BitmapPhotoProcessor.kt`
- Test: `core/data/src/androidHostTest/.../photos/AndroidPhotoStoreTest.kt`, `core/data/src/androidDeviceTest/.../BitmapPhotoProcessorTest.kt`

**Interfaces:**

```kotlin
fun interface PhotoProcessor {
    fun process(source: ByteArray): ProcessedPhoto?
    /** Null refuses the photo, as [process] does. */
    fun processSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto? = null
    fun preview(source: ByteArray): PhotoPreview? = null
}
```

- `preview` uses the same orientation code as `process`, so the fractions mean the same photo.
- `processSquare` samples so the crop keeps at least 1024 px where the source has them, but never decodes more than 24 megapixels. It draws the oriented crop straight into the target bitmap, so there is never a second full-size bitmap. White under transparency, as `process` does. Never enlarges.
- `AndroidPhotoStore.addSquare` shares `add`'s size cap, readiness and pending-swap checks, encryption and folder lock: one private function, two callers.

- [ ] **Step 1: Write the failing host tests:** `addSquareStoresTheCroppedPhotoEncrypted`, `addSquareRefusesDuringAPendingSwap`, `addSquareRefusesOver50Mb`.
- [ ] **Step 2: Write the failing device tests:** `theCropMatchesInEveryOrientation` (a 400 × 300 image with four coloured quadrants, saved with each EXIF orientation 1 to 8 so the upright view is the same; crop the upright top-left quarter; every result is that quadrant's colour), `aCropIsSquareAndAtMost1024`, `aSmallCropIsNotEnlarged`, `aCropCarriesNoMetadata`, `thePreviewIsUpright`, `theSampleKeepsUnder24Megapixels` (the pure sample function: 4000 × 3000 gives 1; 8000 × 6000 gives 2; 16320 × 12240 gives 4).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `:core:data:testAndroidHostTest`, and compile the device tests with `:core:data:assembleAndroidDeviceTest`. Expected: PASS and exit 0. The controller runs the device tests on the S10.
- [ ] **Step 5: Commit:** `feat(data): crop a photo to a square, upright and without metadata (#128)`

### Task 4: Backups, format 2

**Files:**
- Modify: `core/data/src/commonMain/.../backup/BackupDocument.kt`, `BackupCodec.kt`, `BackupRepository.kt`, `BackupTransfer.kt`, `ImportApplied.kt`, `db/dao/BackupDao.kt`
- Modify: `core/data/src/androidMain/.../backup/ZipBackupTransfer.kt`
- Modify: `features/settings/.../DataViewModel.kt`, settings `strings.xml`, `CLAUDE.md` (Room, Export and import, Photos)
- Test: `BackupCodecTest`, `BackupRepositoryTest`, `ImportAppliedTest`, `ZipBackupTransferTest`, `PhotoMaintenanceTest`, `DataViewModelTest`

**Interfaces (produces):**

```kotlin
const val BACKUP_FORMAT_VERSION = 2
/** `person_photos`: one per person. */
@Serializable data class PersonPhotoRow(val personId: Long, val fileName: String, val width: Int, val height: Int)
// BackupDocument, last: val personPhotos: List<PersonPhotoRow>
class PreparedImport(val document: BackupDocument, val photoCount: Int, val stagingName: String?)  // photoCount covers both lists
// ImportPreview gains: val peoplePhotosRemoved: Int = 0
```

- **Decoding version 1:** a file with a `personPhotos` field is refused as damaged (it was never in that format). Otherwise the field is added empty and `formatVersion` becomes 2 before the normal decode, so every other check is unchanged.
- **Validation:** each row's person exists, no person twice, the name pattern and sizes as entry photos, and no file name used twice across both lists.
- **Zip:** export writes, and import stages and renames, the images of both lists through the same code. A person's photo that can't be read is left out and counted.
- `importApplied` compares `personPhotos` too.
- **Warning:** the file has photos but none of people, and people have some now: plural `data_people_photos_removed`, "This backup has no photos of people: %1$d will be removed." If that count can't be read: `data_people_photos_removed_unknown`, "This backup has no photos of people: any you have will be removed." A file with no photos at all keeps today's one warning, its count now covering both.

- [ ] **Step 1: Write the failing tests.** Codec: `aVersionOneFileImportsWithNoPeoplesPhotos` (use a literal version 1 JSON fixture, not one made by today's encoder), `aVersionOneFileWithPeoplesPhotosIsDamaged`, `versionThreeAsksForAnUpdate`, `aPhotoNameUsedInBothListsIsDamaged`, `twoPhotosForOnePersonAreDamaged`, `aPhotoOfAMissingPersonIsDamaged`. Repository: `peoplesPhotosRoundTrip`. Zip: `peoplesPhotosTravelInTheZip`, `aMissingPersonImageIsRefused`, `anUnreadablePersonPhotoIsLeftOutAndCounted`. Maintenance: `theSweepKeepsPeoplesPhotos` (a file older than 24 h named only by a person). View model: `aBackupWithoutPeoplesPhotosSaysSo`, `aBackupWithPeoplesPhotosDoesNot`.
- [ ] **Step 2: Run the six classes.** Expected: they don't compile.
- [ ] **Step 3: Implement, then update CLAUDE.md.**
- [ ] **Step 4: Run the full verification from CLAUDE.md,** `lint` included. Expected: exit 0.
- [ ] **Step 5: Commit:** `feat(backup): people's photos, format 2 (#128)`

**Controller, before PR 1:** the device tests on the S10; an export and import there; a real version 1 export from before this branch imports; an entry photo and the sweep still behave.

---

## PR 2: the crop screen and the faces

### Task 5: `PersonFace` everywhere

**Files:**
- Create: `core/ui/src/commonMain/.../components/PersonFace.kt`
- Modify: `core/ui/.../photos/PhotoImage.kt` (`fallback: (@Composable () -> Unit)? = null`, drawn instead of the error text, and while loading)
- Modify: `shared/.../App.kt`, `features/people/.../page/Header.kt`, `PeopleListScreen.kt`, `today/TodayScreen.kt` (twice), `features/journal/.../entry/read/EntryScreen.kt`
- Test: `core/ui/src/jvmTest/.../components/PersonFaceTest.kt`

**Interfaces (produces):**

```kotlin
/** Every person's photo by id, provided by App(); empty until read, and if it can't be. */
val LocalPersonPhotos = compositionLocalOf<Map<Long, PhotoRef>> { emptyMap() }
/** The person's photo in a circle, or their initials. Decorative, as InitialsFace is. */
@Composable fun PersonFace(name: String, personId: Long, modifier: Modifier = Modifier, size: Dp = 64.dp)
```

- Sizes up to 64 dp use the thumbnail. `InitialsFace` stays, used only by `PersonFace`.

- [ ] **Step 1: Write the failing tests:** `withoutAPhotoItIsTheInitials`, `withAPhotoItIsThePhoto`, `aPhotoThatFailsIsTheInitials`, `itSaysNothingToAScreenReader`, `removingThePhotoBringsTheInitialsBack`.
- [ ] **Step 2: Run them.** Expected: they don't compile.
- [ ] **Step 3: Implement and replace the five uses.**
- [ ] **Step 4: Run `:core:ui:jvmTest :features:people:jvmTest :features:journal:jvmTest`.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(ui): a person's photo wherever their initials show (#128)`

### Task 6: Shared photo pieces and the crop itself

**Files:**
- Move: `features/journal/.../photos/PhotoPicker.kt` → `core/ui/.../photos/PhotoPicker.kt`; `ZoomablePhoto` and `panLimit` out of `PhotoViewer.kt` → `core/ui/.../photos/ZoomablePhoto.kt` (public where used)
- Modify: `app/.../data/PhotoPickerIo.kt`, the moved names' imports
- Create: `core/ui/.../photos/CropState.kt`, `core/ui/.../photos/CropPhoto.kt`
- Test: `core/ui/src/jvmTest/.../photos/CropStateTest.kt`, `CropPhotoTest.kt`; `panLimit`'s tests move with it

**Interfaces (produces):**

```kotlin
class PhotoPicker(launch: () -> Unit, launchOne: () -> Unit, val results: PickedPhotoInbox) { fun pick(); fun pickOne() }

/** Zoom (1..5) and offset of a photo under a round window; always covers it. Saveable. */
class CropState(photoWidth: Int, photoHeight: Int) {
    fun transform(zoomBy: Float, panBy: Offset, windowPx: Float)
    val crop: SquareCrop
}
@Composable fun CropPhoto(preview: PhotoPreview, state: CropState, modifier: Modifier = Modifier)
```

- `pickOne` is a second launcher (`PickVisualMedia`) delivering to the same inbox.
- The offset is kept as a fraction, not pixels, so a rotation keeps the crop.
- `CropPhoto` has custom accessibility actions: Zoom in, Zoom out, Move left, right, up, down.

- [ ] **Step 1: Write the failing tests.** State: `itStartsAsTheMiddleSquare` (400 × 300: left 0.125, top 0, side 1), `zoomStopsAtFive`, `thePhotoAlwaysCoversTheWindow` (large pans each way end at 0 or 1 − the crop), `panningRightShowsMoreOfTheLeft`, `aSavedStateRestoresTheSameCrop`. Composable: `draggingMovesTheCrop`, `theActionsZoomAndMove`.
- [ ] **Step 2: Run them.** Expected: they don't compile.
- [ ] **Step 3: Move, then implement.**
- [ ] **Step 4: Run `:core:ui:jvmTest :features:journal:jvmTest assembleDebug`.** Expected: exit 0.
- [ ] **Step 5: Commit:** `feat(ui): move and zoom a photo under a round window (#128)`

### Task 7: Picking and cropping on the person's page

**Files:**
- Create: `features/people/.../photo/PersonPhotoViewModel.kt`, `CropScreen.kt`
- Modify: `features/people/.../PersonScreen.kt`, `di/` module, people `strings.xml`
- Test: `features/people/src/jvmTest/.../photo/PersonPhotoViewModelTest.kt`, `CropScreenTest.kt`

**Interfaces (produces):**

```kotlin
class PersonPhotoViewModel(private val photos: PersonPhotoRepository) : ViewModel() {
    val state: StateFlow<PersonPhotoUiState>
    fun open(personId: Long)
    fun onPicked(picks: PickedPhotos)      // the first; reads and previews it
    fun save(crop: SquareCrop)
    fun cancel()
    fun remove()
    fun messageShown()
}
data class PersonPhotoUiState(val stage: Stage = Stage.None, val message: UiText? = null)
sealed interface Stage { None; Reading; data class Cropping(val preview: PhotoPreview, val saving: Boolean = false) }
```

- While `Reading` or `Cropping`, `PersonScreen` shows `CropScreen` in place of the page: `SubPageScaffold("Photo of {name}")`, `CropPhoto`, and `PinnedSaveBar`. Back and system Back cancel, except while saving.
- The view model holds the picked bytes, so a rotation keeps them; after a process death the page simply opens.
- A refused or failed photo closes the crop and shows `refusalText(...)` as the page's message. A failed save keeps the crop open with the error on the save bar.

- [ ] **Step 1: Write the failing tests:** `aPickOpensTheCrop`, `savingStoresItAndCloses`, `cancellingStoresNothing`, `aPhotoThatCannotBeReadSaysSo`, `aFailedSaveKeepsTheCrop`, `aSecondSaveWhileSavingDoesNothing`, `aPickDeliveredBeforeThePageIsBackStillOpensTheCrop` (deliver to the inbox, then compose), `backWhileSavingStays`.
- [ ] **Step 2: Run them.** Expected: they don't compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run `:features:people:jvmTest`.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(people): pick and crop a person's photo (#128)`

### Task 8: Tap, press and hold, and the large view

**Files:**
- Create: `features/people/.../photo/PersonPhotoScreen.kt` (`PersonPhotoDestination(personId: Long)`)
- Modify: `features/people/.../page/Header.kt`, `page/PersonContent.kt`, `PeopleNavigation.kt`, people `strings.xml`, `CLAUDE.md`
- Test: `features/people/src/jvmTest/.../page/PersonPhotoActionsTest.kt`, `photo/PersonPhotoScreenTest.kt`

| | No photo | With a photo |
|---|---|---|
| Tap | `pickOne()` | open the large view |
| Press and hold | `pickOne()` | menu: View photo, Replace photo, Remove photo |
| ⋮ | Add photo | Replace photo, Remove photo |

- The face's click label is "Add photo" or "View photo", its long-click label "Photo options". Its description is "Photo of {name}" when it can be tapped.
- With no picker: no photo means the face does nothing and ⋮ has no Add; with a photo, Replace is hidden and the rest stays.
- Remove: `ConfirmDialog`, "Remove {name}'s photo?", confirm "Remove".
- The large view is `ZoomablePhoto` on black, as the entry viewer; it closes itself if the photo goes.

- [ ] **Step 1: Write the failing tests:** `aTapWithoutAPhotoPicks`, `aTapWithAPhotoOpensIt`, `holdingOffersViewReplaceAndRemove`, `holdingWithoutAPhotoPicks`, `theMenuOffersAddOrReplaceAndRemove`, `removeAsksFirst`, `withoutAPickerNothingOffersOne`, `theFaceNamesItsActions`, `theLargeViewClosesWhenThePhotoGoes`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement, then update CLAUDE.md** (core/ui, the people line, Photos).
- [ ] **Step 4: Run the full verification from CLAUDE.md,** `lint` included, and the no-network APK check. Expected: exit 0.
- [ ] **Step 5: Commit:** `feat(people): view, replace and remove a person's photo (#128)`

**Controller, before PR 2:** break-it checks on the Review Focus tests; on the S10: pick, crop, replace, remove, a rotation while cropping, a sideways camera photo, a restart, an export and import, TalkBack labels, font scale 2.
