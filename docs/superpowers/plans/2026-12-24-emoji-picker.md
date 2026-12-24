# Emoji Picker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tracker's emoji is picked from a grid instead of typed, and the tracker sheet works at large text sizes.

**Architecture:** The sheet takes an optional `EmojiPicker`. Android supplies one that wraps AndroidX's `EmojiPickerView`; elsewhere it is null and the text field stays. Tests pass a fake one.

**Tech Stack:** Compose Multiplatform, `androidx.emoji2:emoji2-emojipicker` 1.7.0, `AndroidView`.

**Spec:** `docs/superpowers/specs/2026-12-24-emoji-picker-design.md`

## Global Constraints

- Start after #132 merges: both change the settings `strings.xml`.
- No network permission in the APK; `:app:checkLicenceTexts` passes.
- The library is a dependency of settings' `androidMain` only.
- No change to `TrackerDraft`, the repository or the database.
- Text in `composeResources`; spacing from `Spacing`.

## Review Focus

1. The app in light mode on a phone in dark mode, and the reverse: the picker follows the app's colours. (Task 2, S10)
2. A rotation with the picker open: the tracker sheet keeps its edits. (Task 1)
3. A tracker whose saved emoji is text ("abc") or empty: the button still shows, and can be tapped. (Task 1)
4. Font scale 2 on a 360 dp phone: nothing in the sheet clips or is cut off. (Task 1)

---

### Task 1: The sheet takes a picker, and grows with the text

**Files:**
- Create: `features/settings/src/commonMain/.../trackers/EmojiPicker.kt`
- Modify: `features/settings/src/commonMain/.../trackers/TrackerSheet.kt`, settings `strings.xml`
- Test: `features/settings/src/jvmTest/.../trackers/TrackerSheetTest.kt` (extend the existing sheet tests if they live elsewhere)

**Interfaces (produces):**

```kotlin
/** Draws an emoji picker that fills its space; [onPick] gets one emoji. */
internal fun interface EmojiPicker { @Composable fun Show(onPick: (String) -> Unit, modifier: Modifier) }
/** The platform's picker, or null where there is none. */
internal expect fun platformEmojiPicker(): EmojiPicker?
// TrackerSheet and TrackerSheetContent gain: emojiPicker: EmojiPicker? = platformEmojiPicker()
```

- With a picker, the emoji is a button (tag `tracker-emoji`), at least 56 × 56 dp and growing with the text, outlined like the field beside it. Its description is "Emoji: 🚶", its click label "Change". A blank emoji shows ⭐ faintly.
- The picker's sheet: `ModalBottomSheet` with `sheetGesturesEnabled = false`, so scrolling the list never drags it; a title row "Choose an emoji" with a Close icon button; then the picker (tag `emoji-picker`). Whether it is open is `rememberSaveable`.
- A pick sets the emoji, calls `onChange()` and closes.
- At large text the kind buttons stack in a column instead of a segmented row, when their labels don't fit on one line each.

- [ ] **Step 1: Write the failing tests:** `aPickSetsTheEmojiAndCloses` (and the preview tile shows it), `closingChangesNothing`, `aPickClearsTheError`, `withoutAPickerTheTextFieldStays`, `aTextEmojiCanStillBeChanged`, `aBlankEmojiCanStillBeChanged`, `theFormSurvivesThePickerBeingRestored` (`StateRestorationTester`), `nothingIsCutOffAtDoubleTextSize` (360 dp, font scale 2: the emoji's bounds hold its text; each kind label is fully inside its button and on one line).
- [ ] **Step 2: Run** `:features:settings:jvmTest --tests "*TrackerSheet*" --tests "*TrackerBoard*"`. Expected: they don't compile.
- [ ] **Step 3: Implement** (`platformEmojiPicker()` returns null on JVM and iOS).
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(settings): the tracker sheet picks an emoji, and grows with the text (#37, #186)`

### Task 2: The Android picker

**Files:**
- Modify: `gradle/libs.versions.toml`, `features/settings/build.gradle.kts` (`androidMain`: `emoji2-emojipicker` and `appcompat`, which it needs at compile time for the theme)
- Create: `features/settings/src/androidMain/.../trackers/EmojiPicker.android.kt`, and the JVM and iOS actuals
- Modify: `CLAUDE.md` (the settings line)

- `EmojiPickerView` in an `AndroidView`, created with a `ContextThemeWrapper` over `Theme_AppCompat_NoActionBar` or `Theme_AppCompat_Light_NoActionBar`. Light or dark comes from the luminance of `MaterialTheme.colorScheme.surface`, not from the system setting, and a change recreates the view (`key`).
- `setOnEmojiPickedListener { onPick(it.emoji) }`, calling the latest `onPick` (`rememberUpdatedState`).

- [ ] **Step 1: Record the debug APK's size on main:** `assembleDebug`, then `ls -l`.
- [ ] **Step 2: Implement.**
- [ ] **Step 3: Run the full verification from CLAUDE.md,** `lint` included, then the no-network APK check. Expected: exit 0. If `checkLicenceTexts` names a missing text, add it under `app/aboutlibraries/licenses/`.
- [ ] **Step 4: Record the size again** and put both numbers in the report.
- [ ] **Step 5: Commit:** `feat(settings): AndroidX's emoji picker on Android (#37)`

**Controller, before the PR:** on the S10: open, scroll to the end, pick, skin tones, Close and Back, light and dark, rotation, font scale 2, TalkBack labels. Then a PR closing #37, with #186's first item ticked.
