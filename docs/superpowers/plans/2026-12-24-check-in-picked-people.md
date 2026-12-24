# Check-in: picked people stay on the chips (#160) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Someone picked through the check-in's "Someone else" search (or seeded from Today) stays on the people chips for that check-in after being unmarked, so marking them again is one tap instead of a second search.

**Architecture:** `CheckInViewModel`'s private `Form` gains `picked: Set<Long>` (insertion-ordered), filled by a new `pickPerson(id)` (the search's pick) and by an applied `seedWith`. The state's `people` keeps the 3 recent people and adds, beyond them, everyone selected **or picked**. `picked` is mirrored in the `checkin_draft` JSON with a default, so a draft written before this change still restores.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, kotlinx.serialization, JVM tests (`runComposeUiTest` from `androidx.compose.ui.test.v2`).

**Spec:** issue #160 (no separate design doc: the issue's fix idea, decided here). Context: CLAUDE.md's `CheckInDestination` paragraph (features/journal).

## Global Constraints

- Chips beyond the recent 3 keep `PeopleDao` order (as selected people do today), never pick order.
- Archived people never show as chips (unchanged: `available` filters them), picked or not.
- `picked` is not content: it never makes a form non-empty (`Form.isEmpty()` ignores it) and never counts as an extra for the discard prompt (`hasExtras()` unchanged).
- `SavedForm.picked` has the default `emptyList()`: a draft JSON without the field must decode. Don't add `ignoreUnknownKeys` or change other fields.
- Edits go through `edit { }`, so a pick during a save or a settle is ignored, as every other edit is.
- Tests use invented names only. No logging of people, ids or draft text.
- Gradle: `--max-workers=2`, one invocation per call, `./gradlew --stop` after each. Commits are signed (1Password): retry once on "failed to fill whole buffer"; never `--no-verify` or `--no-gpg-sign`, never change git config.

## Review Focus

1. **A draft from before this change** (no `picked` key) restores its face, people and note exactly as before → `aDraftWithoutPickedRestores` (Task 1).
2. **A picked person archived later** leaves the chips (and the save) like any archived person → `aPickedPersonArchivedLaterLeavesTheChips` (Task 1).
3. **Picking someone already marked** keeps them marked with their contact mode (the search pick must not toggle) → `pickingSomeoneMarkedKeepsTheirMode` (Task 1).
4. **A picked, unmarked chip is not an extra:** with only a face and such a chip, Close leaves without asking → `aPickedButUnmarkedChipIsNotAnExtra` (Task 2).
5. **Someone picked who is already among the recent 3** shows once, not twice → `aPickedRecentPersonShowsOnce` (Task 1).

---

### Task 1: The view model keeps picked people

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInViewModel.kt` (`Form`, `SavedForm`, `toSavedForm`, `readSavedForm`, `state`'s `people`, `seedWith`, new `pickPerson`)
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInUiState.kt` (the `people` KDoc only)
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/checkin/CheckInViewModelTest.kt`

**Interfaces:**
- Produces: `fun pickPerson(personId: Long)` on `CheckInViewModel`: marks the person "with" if not marked (mode `null`), keeps an existing mark and mode as they are, and adds the id to `picked`.
- `CheckInUiState.people`: "The 3 most recent non-archived people, plus anyone selected or picked beyond them, in repository order."

- [ ] **Step 1: Write the failing tests** in `CheckInViewModelTest` (use the existing `checkIn(handle)`, `ok(...)`, `await`, `until` and `awaitSaved` helpers; people created with `people.create(name, handle)`):

```kotlin
@Test fun aPersonPickedThroughSearchStaysOnTheChipsWhenUnmarked() {
    // Ari, Bea, Cora are the recent three; Dana is beyond them.
    val dana = /* the 4th of "Ari", "Bea", "Cora", "Dana" */
    vm.pickPerson(dana)
    until { s -> s.people.any { it.id == dana && it.selected } }
    vm.toggleWith(dana)
    val st = until { s -> s.people.any { it.id == dana && !it.selected } }
    assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), st.people.map { it.name })
}

@Test fun pickingSomeoneMarkedKeepsTheirMode() {
    // Dana as above; toggleWith(dana), setMode(dana, ContactMode.<any non-null>), then pickPerson(dana):
    // Dana is still selected with that mode.
}

@Test fun aPickedRecentPersonShowsOnce() {
    // pickPerson(ari) then toggleWith(ari): people names == ["Ari", "Bea", "Cora"].
}

@Test fun thePickedPeopleComeBackWithARestoredDraft() {
    // handle = SavedStateHandle(); first = checkIn(handle); selectFace(GOOD); pickPerson(dana); toggleWith(dana);
    // awaitSaved(handle, "checkin_draft") { it?.contains("picked") == true };
    // second = checkIn(handle): Dana is in people, not selected.
}

@Test fun aDraftWithoutPickedRestores() {
    // A draft as written before #160:
    val handle = SavedStateHandle(mapOf("checkin_draft" to """{"face":"GOOD","with":[{"personId":$dana,"mode":null}],"note":"kept"}"""))
    // checkIn(handle): face == Face.GOOD, note == "kept", Dana selected.
}

@Test fun anUnmarkedSeedStaysOnTheChips() {
    // seedWith(dana) on a fresh form, then toggleWith(dana): Dana is still in people, not selected.
}

@Test fun aPickedPersonArchivedLaterLeavesTheChips() {
    // selectFace(GOOD); pickPerson(dana); toggleWith(dana); people.setArchived(dana, true):
    // Dana is no longer in people.
}
```

Fill the bodies in the style of the neighbouring tests (`showsThreePeopleInRepositoryOrderAndKeepsSelectedPeopleBeyondThem`, `aRestoredDraftWinsOverTheSeed`); the comments fix what each asserts.

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew --max-workers=2 :features:journal:jvmTest --tests "*CheckInViewModelTest*"` (then `./gradlew --stop`)
Expected: compile failure on `pickPerson`.

- [ ] **Step 3: Implement**
- `Form`: `val picked: Set<Long> = emptySet()` (a `LinkedHashSet` by default through `setOf`/`+`), KDoc "People picked through search or seeded, kept on the chips when unmarked; not content."
- `SavedForm`: `val picked: List<Long> = emptyList()`; `toSavedForm` writes `picked.toList()`, `readSavedForm` reads `d.picked.toSet()`.
- `Form.isEmpty()`: unchanged (it must not look at `picked`).
- `pickPerson(personId)`: `edit { f -> f.copy(with = if (personId in f.with) f.with else f.with + (personId to null), picked = f.picked + personId) }`.
- `seedWith`: when it applies, also `picked = setOf(personId)`.
- `state`: `people = recent + all.drop(RECENT_PEOPLE).filter { it.selected || it.id in f.picked }`.
- `CheckInUiState.people` KDoc as in Interfaces.

- [ ] **Step 4: Run the check-in tests and see them pass**

Run: `./gradlew --max-workers=2 :features:journal:jvmTest --tests "*CheckIn*"`
Expected: all pass, the existing seed and draft tests included (`theSeedIsTakenOnce` still sees no draft once the seed is unmarked: `picked` alone is empty).

- [ ] **Step 5: Commit**

```bash
git add features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInViewModel.kt features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInUiState.kt features/journal/src/jvmTest/kotlin/com/lattice/features/journal/checkin/CheckInViewModelTest.kt
git commit -m "feat(journal): the check-in keeps people picked through search on its chips (#160)"
```

### Task 2: The search pick uses it

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInScreen.kt` (`CheckInContent` gains `onPickPerson`; the `PeopleSearchDialog`'s `onPick`; the screen wires `viewModel::pickPerson`)
- Modify: `CLAUDE.md` (the `CheckInDestination` paragraph)
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/checkin/CheckInContentTest.kt`

**Interfaces:**
- Consumes: `CheckInViewModel.pickPerson(personId: Long)` (Task 1).
- Produces: `CheckInContent(..., onToggleWith: (Long) -> Unit, onPickPerson: (Long) -> Unit, onMode: ...)`: the new parameter right after `onToggleWith`. Every caller passes it (the screen and `CheckInContentTest`'s `show`; grep for others).

- [ ] **Step 1: Write the failing tests** in `CheckInContentTest`:
- Change `searchPickMarksPersonWithoutCreatingOne` to capture `onPickPerson` instead of `onToggleWith` (`show` gains `onPickPerson: (Long) -> Unit = {}`), and assert `onToggleWith` was not called.
- Add `aPickOfSomeoneMarkedStillReachesTheViewModel`: state with `people = listOf(PersonChip(4, "Dana Lee", selected = true, mode = null))` and Dana searchable; pick her in the search: `onPickPerson` gets 4, `onToggleWith` is never called, the dialog closes.
- Add `aPickedButUnmarkedChipIsNotAnExtra`: state `face = Face.GOOD`, `people = listOf(PersonChip(4, "Dana Lee", selected = false, mode = null))`; tap Close: `onClose` is called and no "Discard this check-in?" dialog shows (follow the existing Close tests' tags).

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew --max-workers=2 :features:journal:jvmTest --tests "*CheckInContentTest*"`
Expected: compile failure on `onPickPerson`.

- [ ] **Step 3: Implement**
- `CheckInContent` takes `onPickPerson` and passes it to the search's `onPick`, which becomes `onPickPerson(person.id); showPeopleSearch = false` (drop the "already marked" check: `pickPerson` keeps a mark).
- `CheckInScreen` passes `onPickPerson = viewModel::pickPerson`.
- CLAUDE.md, in the `CheckInDestination` paragraph's "Who were you with?" part: replace "(the first 3 people in `PeopleDao` order plus anyone selected, and "Someone else", …" with "(the first 3 people in `PeopleDao` order plus anyone selected or picked (`pickPerson`: a search pick or the seed stays on the chips when unmarked; `picked` in `checkin_draft`, defaulting to empty for older drafts), and "Someone else", …".

- [ ] **Step 4: Run the journal tests and see them pass**

Run: `./gradlew --max-workers=2 :features:journal:jvmTest`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInScreen.kt features/journal/src/jvmTest/kotlin/com/lattice/features/journal/checkin/CheckInContentTest.kt CLAUDE.md
git commit -m "feat(journal): a check-in search pick stays on the chips (#160)"
```
