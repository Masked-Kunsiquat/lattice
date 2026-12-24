# Tracker board redesign (#169) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild Settings → Tracker board as two grouped cards ("On the check-in" with drag to reorder and the "N more" divider, "Not on the check-in"), ⊖/⊕ to move a tracker between them, an archived fold, and an editor bottom sheet with kind explanations and a live "Shows as" tile.

**Architecture:** core/ui gains the shared tracker tile wording and `TRACKERS_SHOWN` (moved from the check-in), an optional `onClick` on `TrackerTile`, a `CardGroupItem` that gives lazy items a card's look, and an in-house drag-reorder helper for a `LazyColumn` section. features/settings keeps `TrackerBoardViewModel` (plus `setOnBoard`, and `edit` putting a tracker that goes on the board at its end), replaces the row/dialog with `TrackerBoardContent` and `TrackerSheet`.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3, `ModalBottomSheet`, `LazyColumn`), Room KMP (in-memory DB in tests), JVM Compose UI tests (`runComposeUiTest` from `androidx.compose.ui.test.v2`).

**Spec:** `docs/superpowers/specs/2026-12-22-tracker-board-redesign-design.md` (read it whole, including its inventory table). Mockup: `docs/superpowers/mockups/tracker-board-redesign.html`.

**#37 (emoji picker) is not in this plan:** the issue lists it as "tack on right after" and the spec's non-goals say "No emoji picker". It stays a separate PR.

## Global Constraints

- Build from core/ui: `SubPageScaffold`, `FoldButton`, `TrackerTile`, `Spacing`, `LatticeIcons`; a piece a second screen needs moves to core/ui. No literal colours; `Spacing` instead of literal dp where one fits.
- Screen text in compose resources (settings' or core/ui's `strings.xml`); counts use `<plurals>`; no `%%`.
- New icons only via `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable do_not_disturb_on add_circle drag_indicator`, then `LatticeIcons` and `LatticeIconsTest` (file count 26 → 29). `MoveUp`/`MoveDown` stay (categories uses them).
- No change to tracker data or rules, no delete, no new dependency, no emoji picker.
- Anti-goal: a drag never saves a half-finished order or one save per row: one `reorder` on release.
- Keep the tag `on-board-switch`.
- Tests use invented data only; never log names; a caught exception logs only its type.

## Decisions this plan makes (beyond the spec)

- `TRACKERS_SHOWN`, `trackerTileLabel`, `trackerTileDetail` and `formatTrackerValue` live in core/ui `components/TrackerTileText.kt`; journal's `formatValue` delegates to `formatTrackerValue`.
- `TrackerTile(onClick = null)`: no click and no `Role.Button`; `selected` is still reported (the preview shows a tapped tile).
- The field is "Name" (was "Label"), so its error becomes "Enter a name." (was "Enter a label.").
- The preview's sample: toggle "Added today", count 2 → "2 today", value 7.5 → label "7.5 {unit}" (or "7.5"), detail "Today"; a blank name previews as "Name".
- `setOnBoard(id, true)` first `reorder(boardIds - id + id)`, then sets `onBoard`, so the tracker never shows at its old slot. `edit` does the same when on-board goes from off to on.
- The drag handle is decorative for TalkBack (the row's Move up / Move down actions replace it).
- Reduced motion: no lift shadow and no `animateItem` placement animation; rows still reorder.
- Auto-scroll: 12 dp a frame inside a 48 dp edge band, only while the dragged row would stay in the viewport.

## Review Focus

1. **A drag that crosses the "N more" divider** (a non-reorderable lazy item between rows 7 and 8) still swaps rows 7 and 8, and the divider stays after the 7th → `aDragAcrossTheDividerSwapsRows` (Task 5).
2. **⊕ on a tracker whose old board order is in the middle** lands at the end of the board, not back in its old slot → `putOnLandsAtTheEndEvenFromAnEarlierSlot` (Task 3).
3. **A drag that ends where it started** saves nothing, and one that moves saves once with board ids only → `aDragSavesOnceOnRelease`, `aDragThatEndsWhereItStartedSavesNothing` (Task 2).
4. **Large text:** a board row's ⊖ and drag handle keep a nonzero width inside the row at font scale 2 in a 360 dp box → `rowControlsKeepTheirWidthWithLargeText` (Task 5).
5. **Undo after archiving an off-board tracker** puts it back in "Not on the check-in", not on the board → `undoPutsAnArchivedTrackerBackInItsCard` (Task 5).

---

### Task 1: Shared tile wording, `TRACKERS_SHOWN`, optional `onClick`

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/TrackerTileText.kt`
- Modify: `core/ui/.../components/TrackerTile.kt`, core/ui `strings.xml` (add `tracker_added`, `tracker_count_today`, `tracker_value_today` as journal has them)
- Modify: `features/journal/.../checkin/CheckInScreen.kt` (use the shared pieces; drop its private copies), journal `strings.xml` (remove the three strings)
- Test: `core/ui/src/jvmTest/.../components/TrackerTileTextTest.kt`, `TrackerTileTest.kt`

**Interfaces (Produces):**
```kotlin
const val TRACKERS_SHOWN = 7
fun formatTrackerValue(v: Double): String               // 7.0 → "7", 7.5 → "7.5"
fun trackerTileLabel(label: String, kind: TrackerKind, unit: String?, value: Double?): String
@Composable fun trackerTileDetail(kind: TrackerKind, active: Boolean, count: Int, value: Double?): String?
fun TrackerTile(emoji, label, detail = null, selected, onClick: (() -> Unit)?, modifier, onLongClick = null)
```

- [ ] **Step 1: Tests.** `TrackerTileTextTest`: `aValueTileShowsItsValue` (`trackerTileLabel("Sleep", VALUE, "h", 7.5) == "7.5 h"`, no unit → "7.5", no value → "Sleep", COUNT → "Coffee"); `theDetailPerKind` (in compose: toggle active → "Added today", inactive → null; count 2 → "2 today", 0 → null; value 7.5 → "Today", null → null). `TrackerTileTest.aTileWithoutClickIsNotAButton` (`onClick = null`: no click action, no `Role` property).
- [ ] **Step 2:** `:core:ui:jvmTest --tests "*TrackerTile*"` → compile failure.
- [ ] **Step 3: Implement**; switch the check-in to them (`TrackerTile(..., onClick = {...})` unchanged in behaviour).
- [ ] **Step 4:** `:core:ui:jvmTest :features:journal:jvmTest --tests "*CheckIn*"` → pass.
- [ ] **Step 5: Commit** `feat(ui): the tracker tile's wording and TRACKERS_SHOWN move to core/ui (#169)`.

### Task 2: Grouped-card items, the drag-reorder helper and the icons

**Files:**
- Create: `core/ui/.../components/CardGroup.kt`, `core/ui/.../components/Reorder.kt`
- Add icons `do_not_disturb_on`, `add_circle`, `drag_indicator`; modify `icons/LatticeIcons.kt` (`TakeOff`, `PutOn`, `DragHandle`)
- Test: `core/ui/src/jvmTest/.../components/ReorderTest.kt`, `CardGroupTest.kt`, `icons/LatticeIconsTest.kt`

**Interfaces (Produces):**
```kotlin
enum class CardGroupPosition { First, Middle, Last, Single }
/** One lazy item drawn as part of a card: SectionCard's colour (surfaceContainerLow), border (outlineVariant, 1 dp) and
 *  corner (shapes.medium); only First/Last/Single round their ends, and only their ends carry the top/bottom border. */
@Composable fun CardGroupItem(position: CardGroupPosition, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)

@Stable class ReorderState {
    val draggedKey: Any?
    /** Translation of the dragged item from its laid-out slot (keeps it under the finger). */
    val draggedOffset: Float
    fun start(key: Any); fun dragBy(dy: Float); fun stop()
}
@Composable fun rememberReorderState(
    listState: LazyListState,
    canMove: (key: Any) -> Boolean,      // which items it may swap with
    onMove: (from: Any, to: Any) -> Unit, // live swap in the screen's local order
    onDrop: (moved: Boolean) -> Unit,     // once on stop
): ReorderState
fun Modifier.reorderHandle(state: ReorderState, key: Any): Modifier   // detectDragGestures → start/dragBy/stop
@Composable fun Modifier.reorderItem(state: ReorderState, key: Any): Modifier // translationY, zIndex, lift shadow unless reducedMotion()
```
Algorithm: the state keeps the dragged item's viewport top (`visualTop`); `draggedOffset = visualTop - layoutInfo offset of the dragged key`. After each `dragBy` (and each auto-scroll step) the dragged centre is tested against visible items with `canMove(key)`; the one whose span holds it is swapped through `onMove`, and no further swap is tried until the layout shows the dragged key at that item's index. `stop()` calls `onDrop(moved)` once, `moved` = any swap happened.

- [ ] **Step 1: Tests.** `ReorderTest` (a `LazyColumn` of 10 keyed 50 dp rows with a local `mutableStateListOf`, handles tagged): `aDragMovesTheRowLive` (`performTouchInput` on handle 0: down, move by 2.2 rows, the list is `[1,2,0,…]` before `up`); `aDragSavesOnceOnRelease` (onDrop called once with `true` after up, never before); `aDragThatEndsWhereItStartedSavesNothing` (down, move 0.2 rows, up → onDrop(false), order unchanged); `itNeverSwapsWithAnItemItMayNotMoveTo` (`canMove` false for key 3: dragging 2 down past 3 leaves 3 in place); `aHeldDragNearTheBottomScrolls` (20 rows in a 300 dp box, hold a drag in the bottom band for 1 s of frames → first visible index > 0). `CardGroupTest.itDrawsItsContent` (content text shows for each position). `LatticeIconsTest`: three icons, count 29.
- [ ] **Step 2:** `:core:ui:jvmTest --tests "*Reorder*" --tests "*CardGroup*" --tests "*LatticeIconsTest*"` → compile failure.
- [ ] **Step 3: Implement** (fetch the icons first).
- [ ] **Step 4:** `:core:ui:jvmTest` → pass.
- [ ] **Step 5: Commit** `feat(ui): grouped card items and a drag-reorder helper for lazy lists (#169)`.

### Task 3: View model: `setOnBoard`, on-board edits land at the end

**Files:** Modify `features/settings/.../TrackerBoardViewModel.kt`; Test `TrackerBoardViewModelTest.kt`.

**Interfaces (Produces):**
```kotlin
data class TrackerBoardUiState(val board: List<TrackerEntity>, val offBoard: List<TrackerEntity>, val archived: List<TrackerEntity>, val loaded: Boolean)
fun setOnBoard(id: Long, onBoard: Boolean)
```
`active` is replaced by `board` (`onBoard && !archived`) and `offBoard` (`!onBoard && !archived`), each in board order; `moveUp`/`moveDown` move within `board` only. `edit`, when the tracker was off the board and `onBoard` is true, reorders it after the board first.

- [ ] **Step 1: Tests:** `theCardsSplitByOnBoard`; `takeOffKeepsItsOrder` (⊖ on board[1] → in `offBoard`, `boardOrder` unchanged); `putOnLandsAtTheEndEvenFromAnEarlierSlot` (take off board[0], reorder nothing, put it back → last of `board`); `theSwitchTurnedOnLandsAtTheEnd` (`edit(..., onBoard = true)` for an off-board tracker → last of board); `restoreReturnsToItsCardAndPlace` (archive an off-board tracker, restore → same index in `offBoard`; archive board[2], restore → index 2 in `board`); retarget `moveUpAndDownSwapNeighbours`, `reorderUpdatesBoard`, `archiveMovesTrackerOffTheBoard` to `board`.
- [ ] **Step 2:** `:features:settings:jvmTest --tests "*TrackerBoardViewModelTest*"` → fail.
- [ ] **Step 3: Implement.** Make `TrackerBoardEditor.kt` compile against `board + offBoard` until Task 5 replaces it.
- [ ] **Step 4:** same command → pass.
- [ ] **Step 5: Commit** `feat(settings): take a tracker off the board or put it on at the end (#169)`.

### Task 4: The editor sheet

**Files:** Create `features/settings/.../trackers/TrackerSheet.kt`; strings; Test `features/settings/src/jvmTest/.../trackers/TrackerSheetContentTest.kt`.

**Interfaces (Produces):**
```kotlin
@Composable internal fun TrackerSheet(initial: TrackerEntity?, error: TrackerError?, onChange: () -> Unit, onSave: (TrackerDraft) -> Unit,
    onArchive: () -> Unit, onRestore: () -> Unit, onDismiss: () -> Unit)        // ModalBottomSheet around the content
@Composable internal fun TrackerSheetContent(same parameters but onDismiss → onCancel)
```
Layout (spec §7): title "Add tracker"/"Edit tracker"; the emoji box (`tracker-emoji`, 64 dp, `take(16)`, default ⭐) beside "Name" (`tracker-name`); Tag with "#" prefix (`tracker-tag`), enabled only when adding, with `tracker_tag_new_note` "What you type in an entry: #%1$s. It can't change later." (the typed tag, or "tag" while blank) or `tracker_tag_fixed_note` "Can't change: your entries use #%1$s."; Kind as `SingleChoiceSegmentedButtonRow` (Toggle, Count, Value) and its note (`tracker_kind_toggle_note` "Did it or not, once a day.", `tracker_kind_count_note` "How many times: each tap adds one.", `tracker_kind_value_note` "A number you type, like hours of sleep."); Unit (`tracker-unit`) only for Count and Value, cleared on switching to Toggle; the `on-board-switch` row "On the check-in"; "Shows as" and a half-width `TrackerTile(onClick = null, selected = true)` tagged `tracker-preview`; errors beside their fields; actions: Cancel (adding), Archive (editing unarchived), Restore (editing archived), Save. Form state `rememberSaveable`; scrolls; `imePadding()`.

- [ ] **Step 1: Tests:** `theTagIsEditableOnlyWhenAdding` (+ both notes); `eachKindExplainsItself`; `theUnitHidesForToggleAndClears` (type "cups" on Count, switch to Toggle then Count → unit empty; Toggle → no `tracker-unit`); `thePreviewFollowsTheKind` (toggle "Added today"; count "2 today"; value with unit "h" → "⭐ 7.5 h" and "Today"); `cancelArchiveOrRestore` (adding → Cancel; editing → Archive, no Restore; archived → Restore, no Archive; each calls its callback); `saveSendsTheDraft`; `errorsShowBesideTheirFields` (TagTaken → "That tag is already used by another tracker."; BlankLabel → "Enter a name."); `theSheetOpensAndCloses` (the `ModalBottomSheet` wrapper shows "Edit tracker").
- [ ] **Step 2:** `--tests "*TrackerSheetContentTest*"` → compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** pass.
- [ ] **Step 5: Commit** `feat(settings): the tracker editor as a sheet with a live preview (#169)`.

### Task 5: The board screen

**Files:** Rewrite `features/settings/.../TrackerBoardEditor.kt` (route: `TrackerBoardEditor(onBack, viewModel)`; `TrackerBoardContent(state, error, actions, …)`); `TrackerBoardActions` interface; strings (remove `tracker_on_board`, `tracker_off_board`, `tracker_edit`, `tracker_move_up/down` if unused, rename `tracker_board_hint`); delete `TrackerRowTest.kt`; CLAUDE.md (core/ui list, settings line). Test `features/settings/src/jvmTest/.../TrackerBoardContentTest.kt`.

**Interfaces:**
```kotlin
interface TrackerBoardActions { fun reorder(ids: List<Long>); fun moveUp(id: Long); fun moveDown(id: Long); fun setOnBoard(id: Long, onBoard: Boolean)
    fun archive(id: Long, archived: Boolean); fun add(draft: TrackerDraft, onDone: () -> Unit); fun edit(id: Long, d: TrackerDraft, onDone: () -> Unit); fun clearError() }
```
`TrackerBoardViewModel` implements it (its `edit(id, draft, onDone)` overload calls the existing one).
Layout: one `LazyColumn` (`tracker-board-list`): board card = header item ("On the check-in" heading; hint `tracker_board_hint` 'Drag to reorder. The first %1$d show at once; the rest under "N more".' with `TRACKERS_SHOWN`), row items keyed `board-<id>`, a divider item after the 7th (`tracker-more-divider`, plural `tracker_more_divider` 'under "%1$d more"'), or `tracker_board_empty` "Nothing yet: put trackers on from below." when empty, then an end cap. Then "Not on the check-in" (only with rows), then `FoldButton` "Archived (N)" and its rows. Rows (`tracker-row-<id>`): emoji in a 40 dp tile, name over "#tag · kind (unit)" (text column `weight(1f)`), one clickable (opens the sheet), and: board → ⊖ (`TakeOff`, "Take %1$s off the check-in") then the handle (`tracker-handle-<id>`); off → ⊕ ("Put %1$s on the check-in"); archived → "Restore". Board rows carry custom actions "Move up" (not first) and "Move down" (not last). While dragging, the screen shows a local order and calls `reorder(localBoardIds)` once on a moved drop. Archive from the sheet closes it and shows a snackbar "%1$s archived" with "Undo" (→ `archive(id, false)`). "Couldn't save" line stays above the cards.

- [ ] **Step 1: Tests:** `theCardsHoldTheirTrackers`; `theDividerShowsOnlyPastSeven` (7 → none; 9 → 'under "2 more"' after the 7th row); `takeOffAndPutOn` (⊖/⊕ by content description call `setOnBoard`); `moveActionsExceptAtTheEnds` (first row has only Move down, last only Move up, middle both; invoking calls `moveUp`/`moveDown`); `aDragSavesTheBoardOrderOnce` (drag handle of row 0 down 1.6 rows → one `reorder` with ids [b1,b0,b2,…]); `aDragAcrossTheDividerSwapsRows` (9 board rows, drag row 7 (index 6) down past the divider by 2 rows → reorder has b7 at index 6 and b6 at 7; divider still after 7 rows); `aTapOnARowOpensTheSheet`; `archiveShowsUndo` and `undoPutsAnArchivedTrackerBackInItsCard` (off-board tracker: Archive in the sheet → snackbar "Painting archived"; Undo → `archive(id, false)`); `restoreFromTheFold`; `rowControlsKeepTheirWidthWithLargeText` (fontScale 2, 360 dp: ⊖ and handle widths > 0, right edges within the row); `addOpensAnEmptySheet` (FAB clears the error first).
- [ ] **Step 2:** `--tests "*TrackerBoardContentTest*"` → fail.
- [ ] **Step 3: Implement**; update CLAUDE.md.
- [ ] **Step 4:** `:features:settings:jvmTest :core:ui:jvmTest :features:journal:jvmTest` plus the three `compileCommonMainKotlinMetadata` and `:shared:compileCommonMainKotlinMetadata` → pass.
- [ ] **Step 5: Commit** `feat(settings): the tracker board as two cards with drag, ⊖ and ⊕ (#169)`.
