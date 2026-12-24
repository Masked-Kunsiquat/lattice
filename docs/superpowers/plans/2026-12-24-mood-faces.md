# Drawn Mood Faces Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every mood face in the app is drawn by one shared composable in one of four styles, chosen in Settings, with Shapes as the default.

**Architecture:** `MoodFaceStyle` (core/data) is the stored choice; `AppearanceSettings` reads and writes it, implemented in `app` by its own DataStore. core/ui draws a face through `MoodFace`, which asks the current style's `MoodFaceArt`; `LatticeTheme` provides the style as `LocalMoodFaceStyle`. Screens only ever call `MoodFace` or `MoodFaces`.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Canvas), DataStore Preferences, Koin, `runComposeUiTest`.

**Spec:** `docs/superpowers/specs/2026-12-24-mood-faces-design.md`. **Mockup:** `docs/superpowers/mockups/mood-faces.html`: its script holds the shapes, mouths, eyes and colours to port (`SHAPE`, `burst`, `scallop`, `M`, `eyes`, `mouth`, `blush`, `EDGE_D`, `EDGE_L`, `INK`, `LINE_D`, `LINE_L`), all in a 100 × 100 square.

## Global Constraints

- Default style: `SHAPES`. Order everywhere: Shapes, Round, Line, Emoji.
- A face's body is the exact `LocalMoodColors.current.of(face)`; `MoodColors` does not change.
- Contrast, in both Lattice schemes: features at least 3:1 on the body; the edge (Line: the outline and features) at least 3:1 on the background and on `surfaceVariant`.
- `MoodFace` is decorative: no semantics of its own. The caller names the mood in words.
- Touch targets (56 dp), spoken names and test tags in `MoodFaces` stay as they are.
- Text in `composeResources`; spacing from `Spacing`; no literal colours outside core/ui's `theme/`.
- The choice is not exported and is not in the database. No schema or backup format change.
- Start from a `main` that has #183 merged.

## Review Focus

1. A stored style name this version doesn't know (a downgrade), or an unreadable settings file: the app opens with Shapes, never crashes. (Task 1)
2. Font scale 2 on a 360 dp phone: all five faces fit the picker row in every style; faces are sized in dp, Emoji included. (Task 3)
3. Changing the style leaves a check-in's selected face selected: the style only redraws. (Task 3)
4. A face at 18 dp in the week strip still shows eyes and a mouth in every style. (Task 2)
5. A failed save: the page keeps the old style selected and says so. (Task 5)

---

### Task 1: The stored choice

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/mood/MoodFaceStyle.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/settings/AppearanceSettings.kt`
- Create: `app/src/main/kotlin/com/lattice/appearance/AppearanceStore.kt`
- Modify: `app/src/main/kotlin/com/lattice/di/AppKoinModule.kt` (bind `AppearanceSettings`)
- Test: `app/src/test/kotlin/com/lattice/appearance/AppearanceStoreTest.kt` (set up as the `ReminderStore` tests are)

**Interfaces (produces):**

```kotlin
enum class MoodFaceStyle { SHAPES, ROUND, LINE, EMOJI;
    companion object {
        val DEFAULT = SHAPES
        /** The style stored as [name]; [DEFAULT] for null or a name this version doesn't know. */
        fun ofName(name: String?): MoodFaceStyle
    }
}
interface AppearanceSettings {
    val moodFaces: Flow<MoodFaceStyle>
    suspend fun setMoodFaces(style: MoodFaceStyle)
}
class AppearanceStore internal constructor(private val store: DataStore<Preferences>) : AppearanceSettings
```

DataStore name `appearance`, key `mood_faces`, stored as the enum name. A read that throws `IOException` counts as empty preferences.

- [ ] **Step 1: Write the failing tests:** `theDefaultIsShapes`, `aChoiceIsReadBackByANewStore` (LINE), `anUnknownNameIsShapes` (`"SPARKLE"` written straight to the store), `anUnreadableFileIsShapes` (a `DataStore` fake whose `data` throws `IOException`).
- [ ] **Step 2: Run them:** `:app:testDebugUnitTest --tests "*AppearanceStoreTest*"`. Expected: they don't compile.
- [ ] **Step 3: Implement the three files and the Koin binding.**
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(app): store the mood face style (#132)`

### Task 2: One face, four styles

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/face/MoodFace.kt`, `MoodFaceArt.kt`, `ShapesFace.kt`, `RoundFace.kt`, `LineFace.kt`, `EmojiFace.kt`, `FaceFeatures.kt` (the eyes, mouths and blush Shapes and Round share)
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/theme/MoodFaceColors.kt` (edge, ink, line and blush, dark and light, as `LocalMoodFaceColors`)
- Modify: `core/ui/.../theme/Theme.kt`: `LatticeTheme(…, moodFaces: MoodFaceStyle = MoodFaceStyle.DEFAULT, …)` provides `LocalMoodFaceStyle` and `LocalMoodFaceColors`
- Test: `core/ui/src/jvmTest/.../components/face/MoodFaceTest.kt`, `core/ui/src/jvmTest/.../theme/MoodFaceColorsTest.kt`

**Interfaces (produces):**

```kotlin
/** [face] in the current style, [size] square. Decorative: name the mood in words beside it. [progress] opens the mouth, 0 flat to 1 finished. */
@Composable fun MoodFace(face: Face, size: Dp, modifier: Modifier = Modifier, progress: Float = 1f, style: MoodFaceStyle = LocalMoodFaceStyle.current)

/** One style: adding one is a new implementation, its `MoodFaceStyle` entry and its name. */
internal interface MoodFaceArt {
    /** Whether the face shows its mood's colour itself; if not, callers may ring it. */
    val carriesColour: Boolean
    @Composable fun Draw(face: Face, size: Dp, progress: Float)
}
internal val MoodFaceStyle.art: MoodFaceArt   // an exhaustive `when`
val MoodFaceStyle.carriesColour: Boolean
```

- Drawn styles use a `Canvas` with paths scaled from 100 × 100. A mouth is a list of numbers with the same structure flat and finished, interpolated by `progress`.
- Below 24 dp: no blush.
- Emoji sizes its text in dp (`with(density) { … .toSp() }` divided by the font scale), so it never outgrows its box.

- [ ] **Step 1: Write the failing colour tests:** `featuresStandOutOnTheFace`, `edgesStandOutOnTheBackgroundAndTheVariantSurface`, `lineFacesStandOut`: at least 3.0 for each face in both schemes, using `MoodColorsTest`'s contrast maths moved into a shared test helper.
- [ ] **Step 2: Write the failing drawing tests** (`captureToImage`):
  - `everyStyleDrawsEveryFace`: 18, 40 and 64 dp, each style and face. At least 20 pixels differ from the background; for drawn styles at 18 dp, at least 4 pixels in the feature colour above the middle and 4 below.
  - `facesOfAStyleDiffer`: no two moods of a style give the same image.
  - `theMouthOpensWithProgress`: GREAT at 0 and 1 differ below the middle and match above it.
  - `emojiKeepsItsBoxWithLargeText`: at font scale 2 the bounds are still `size`.
- [ ] **Step 3: Run both classes.** Expected: they don't compile.
- [ ] **Step 4: Implement.** Port the mockup's paths and colours; if a colour misses 3:1, change the colour, not the test.
- [ ] **Step 5: Run them again.** Expected: PASS.
- [ ] **Step 6: Commit:** `feat(ui): one mood face in four styles (#132)`

### Task 3: The picker row and the save moment

**Files:**
- Modify: `core/ui/.../components/MoodFaces.kt`, `core/ui/.../components/SaveMoment.kt`
- Test: `MoodFacesTest.kt`, `SaveMomentTest.kt`

**Interfaces:** consumes `MoodFace`, `carriesColour`. `MoodFaces`' signature does not change.

- Drawn styles: a 44 dp face, no disc when unselected and no `colored` ring; selected keeps the `primaryContainer` disc and `primary` ring. Emoji: exactly today's look.
- Save moment: a 64 dp face. The mouth runs 0 to 1 while the face grows in and ends no later than the grow-in; `reducedMotion()` starts at 1.

- [ ] **Step 1: Write the failing tests:** `aDrawnStyleHasNoDiscOrColouredRing`, `emojiKeepsItsDiscAndColouredRing` (today's ring test, with the Emoji style), `allFiveFitAt360dpWithLargeText` (each style, font scale 2: five nodes, none overlapping, all inside 360 dp), `changingTheStyleKeepsTheSelection`, and in the save moment `theFaceEndsFinished` and `reducedMotionShowsTheFinishedFaceAtOnce`.
- [ ] **Step 2: Run `:core:ui:jvmTest --tests "*MoodFacesTest*" --tests "*SaveMomentTest*"`.** Expected: the new tests FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(ui): the picker row and the save moment draw the chosen faces (#132)`

### Task 4: Every other place a face shows

**Files:**
- Modify: `features/journal/.../timeline/WeekStrip.kt`, `.../entry/read/EntryScreen.kt`, `.../search/SearchChips.kt`, journal `strings.xml`
- Modify: `features/people/.../page/TimelineRow.kt`
- Modify: `core/ui/.../components/MoodFaces.kt` (`Face.emoji()` moves into `EmojiFace.kt` as `private`)
- Test: the existing tests of those screens, plus `core/ui/src/jvmTest/.../components/face/NoLooseMoodEmojiTest.kt`

- **Week strip:** an 18 dp face inside the rings; the day's spoken text is unchanged.
- **Entry header:** a drawn face fills `HEADER_FACE` with no ring; Emoji keeps its ring.
- **Search chip:** `FilterChip` gains `mood: MoodRange? = null`. Its `label` becomes words ("Good", or "Bad to Good" from the new string `chip_mood_range` = `%1$s to %2$s`), used for "Remove …"; the visible chip shows the faces, with "to" (`chip_mood_to`) between two.
- **A person's row:** an 18 dp face with the mood's name as its content description, set by the row.

- [ ] **Step 1: Write the failing tests:** `aMoodChipReadsAsWords` ("Remove Good" and "Remove Bad to Good"), `aPersonsRowNamesTheMood`, `noMoodEmojiOutsideTheEmojiStyle` (scans every module's `commonMain` and `androidMain` Kotlin and `strings.xml` for the five mood emoji, as characters or `\u` escapes, allowing only `EmojiFace.kt`; model it on `LatticeIconsTest.noControlIsAGlyph`).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run `:core:ui:jvmTest :features:journal:jvmTest :features:people:jvmTest`.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat: every screen shows the chosen mood faces (#132)`

### Task 5: The setting

**Files:**
- Create: `features/settings/.../faces/MoodFacesScreen.kt`, `MoodFacesViewModel.kt`
- Modify: `SettingsNavigation.kt` (`MoodFacesDestination`), `SettingsScreen.kt`, `home/SettingsHomeViewModel.kt`, `di/` module, settings `strings.xml`
- Modify: `shared/.../App.kt`, `app/.../MainActivity.kt`, `CLAUDE.md`
- Test: `features/settings/src/jvmTest/.../faces/MoodFacesContentTest.kt`, `MoodFacesViewModelTest.kt`, the settings home tests

**Interfaces:**

```kotlin
class MoodFacesViewModel(private val settings: AppearanceSettings) : ViewModel() {
    val state: StateFlow<MoodFacesUiState>
    fun choose(style: MoodFaceStyle)
    fun messageShown()
}
data class MoodFacesUiState(val selected: MoodFaceStyle? = null, val message: UiText? = null)   // null until read
fun App(…, initialMoodFaces: MoodFaceStyle = MoodFaceStyle.DEFAULT)
```

- **Row:** "Mood faces" (`settings_mood_faces`), third under "Your journal", tag `settings-row-faces`, subtitle the style's name. Hidden where `AppearanceSettings` isn't bound. Its state is a seeded part of `SettingsHomeViewModel`, like the others.
- **Page:** `SubPageScaffold("Mood faces")`, one card, a radio row per `MoodFaceStyle.entries`: the name, then the five faces at 40 dp in that row's own style. Tag `mood-faces-<name lowercase>`. A failed save shows `settings_save_failed` in the snackbar.
- **Names:** Shapes, Round, Line, Emoji.
- **App:** collects `AppearanceSettings.moodFaces` starting from `initialMoodFaces` and passes it to `LatticeTheme`. `MainActivity` reads the first value in the same `Dispatchers.IO` block that opens the database.
- **CLAUDE.md:** the core/ui line (`MoodFace`, how to add a style, the emoji rule), the settings line, and "Trackers and mood faces stay emoji" in the UI section, which is no longer true for faces.

- [ ] **Step 1: Write the failing tests:** `theStoredStyleIsSelected`, `choosingSavesAtOnce`, `aFailedSaveKeepsTheOldStyleAndSaysSo`, `eachRowShowsItsOwnStyle` (the four rows' images differ), `aRowReadsAsItsNameAndState`, and for the home `theFacesRowNamesTheStyle` and `theFacesRowHidesWhereUnbound`.
- [ ] **Step 2: Run `:features:settings:jvmTest`.** Expected: they don't compile.
- [ ] **Step 3: Implement, then update CLAUDE.md.**
- [ ] **Step 4: Run the full verification command from CLAUDE.md**, `lint` included, and the no-network APK check. Expected: exit 0 for each.
- [ ] **Step 5: Commit:** `feat(settings): choose the mood faces (#132)`

## After the build (the controller)

- Break-it checks on the five Review Focus tests.
- S10: each style in light and dark, the week strip, a save moment, the switch taking effect at once and surviving a restart with no flick, font scale 2.
- One PR closing #132.
