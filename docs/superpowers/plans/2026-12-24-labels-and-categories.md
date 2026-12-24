# Labels and categories, one tabbed screen (#170) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace `CategoriesDestination` and `LabelsDestination` with one "Labels & categories" screen (two tabs over a pager), rebuild both lists as grouped cards with a tap-to-edit dialog (Delete inside it), drag-to-reorder and ⊖/⊕ for categories, and join the Settings home's two rows into one.

**Architecture:** core/ui gains three icons, a grouped lazy-item card look (`CardTop`, `CardBottom`, `Modifier.cardPart`) and an in-house drag-reorder helper for a `LazyColumn` section (`ReorderState`, `Modifier.reorderHandle`, `reorderItem`). features/people keeps `LabelsViewModel` and `CategoriesViewModel` unchanged; `LabelsContent` and `CategoriesContent` lose their scaffolds and become the two pages of `LabelsAndCategoriesContent`, which owns the `SubPageScaffold`, the tab row, the `HorizontalPager` and the one snackbar host. Settings' `SettingsContent` collapses `onLabels`/`onCategories` into `onLabelsAndCategories`; `SettingsHomeViewModel` already reads both parts.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform 1.13 (Material 3, foundation pager, lazy lists, `detectDragGestures`), JetBrains navigation-compose 2.10 (type-safe routes; an enum argument travels by name), Koin, JVM Compose UI tests (`androidx.compose.ui.test.v2.runComposeUiTest`).

**Spec:** `docs/superpowers/specs/2026-12-22-labels-and-categories-redesign-design.md` (read it whole, including its inventory table: nothing in it may be dropped). Mockup: `docs/superpowers/mockups/labels-categories-redesign.html`.

## Global Constraints

- Build from core/ui: `SubPageScaffold`, `ConfirmDialog`, `AddButton`, `TagChip`, `Spacing`, `LatticeIcons`, and the new grouped-card and reorder pieces. No literal colours; no literal dp where a `Spacing` value fits.
- Screen text in compose resources (`features/people/.../values/strings.xml`, `features/settings/...`); counts use `<plurals>`; no `%%`.
- Icons only through `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable <name>`, then a `LatticeIcons` getter and `LatticeIconsTest` (file count 26 → 29).
- No change to repositories, ordering rules or delete rules: built-ins can't be deleted; a category's details go with it after the `detailCount` check; labels are not reorderable.
- Keep the tags the inventory lists where the element still exists: `category-hide-{id}`, `category-delete-{id}`, `categories-add`, `label-delete-{id}`, `labels-add`, `name-field`, `name-save`, `confirm-delete`, `confirm-cancel`; rows are `label-{id}` / `category-{id}` (the row is the tap target; `*-rename-*` and `category-up/down-*` go and their tests are retargeted).
- The dialog machinery stays: `DialogSaves`, `CloseOnSave`, the dialog token, the savers that restore an open dialog after rotation.
- Tests use invented data only. Gradle only through the shared lock script, one invocation per call, foreground.

## Decisions this plan makes (beyond the spec)

- **The drag helper is built here,** in core/ui, to the tracker board spec's shape (state holding the dragged key and offset, a handle modifier using `detectDragGestures`, constant-speed auto-scroll). The tracker board PR (#169) is being built at the same time and will add its own; whichever lands second swaps to the first one's helper (reported to the controller).
- **Names:** route `LabelsAndCategoriesDestination(tabName: String = LABELS.name)` with a `constructor(tab: PeopleOrganizeTab)` and a `tab` getter (found while building: navigation has no `NavType` for an enum off Android, so the tab travels by name, as the editor's face does), `enum class PeopleOrganizeTab { LABELS, CATEGORIES }`; icons `LatticeIcons.CircleMinus` (`do_not_disturb_on`), `CirclePlus` (`add_circle`), `DragHandle` (`drag_indicator`).
- **The open tab** lives in `rememberPagerState(initialPage = tab.ordinal)`, which is already saveable; the route's tab is only the start.
- **Move rule across hidden categories:** a shown category dragged down lands right after the shown category it passed last; dragged up, right before it. Hidden categories keep their places relative to everything else. One `move(id, toIndex)` per drag, `toIndex` into the full list without the moved category (what `moveCategory` expects).
- **After a drop** the screen keeps showing the dropped order until the category list next changes (the save arrived) or a message arrives (the save failed), so a row neither flickers back nor stays in an unsaved place.
- **The dialog's Delete** sits in the dismiss slot, left of Cancel (`AlertDialog` end-aligns its buttons; the mockup's far-left Delete would need a custom dialog).
- **The row's tap** is read as "Rename" (`onClickLabel`, the existing `rename` string). The ≡ handle has no content description: TalkBack users get the row's Move up / Move down actions.
- **"None shown."** (from the mockup) in the "On person pages" card when every category is hidden.
- **Settings row:** title "Labels & categories", tag `settings-row-labels`. With both parts read: "{labels} · {N categories}" (`settings_two_parts`); with one part read, that part alone; with neither, the static "Relationship labels and detail categories".
- `MoveUp`/`MoveDown` icons stay (the tracker board PR also edits `LatticeIcons`; removing them is left to whichever PR is last to use them).

## Review Focus

1. **A hidden category sits between shown ones** and a shown one is dragged (or moved by TalkBack) across that gap: the saved `toIndex` is the full-list index, so the person page shows the new order → `dragAcrossAHiddenCategorySavesTheFullIndex` (Task 5) and `ShownMoveTest` (Task 5).
2. **A drag that ends where it started** (down and back, or a tap-hold on the handle) saves nothing → `aDragBackToItsPlaceReportsNothing` (Task 2).
3. **Rotation with the edit dialog open on the Categories tab:** both the tab and the dialog (with its category) come back → `theOpenDialogSurvivesRecreationOnTheCategoriesTab` (Task 3).
4. **A move that fails to save** shows the stored order again once the failure message arrives, not the dropped one → `aFailedMoveShowsTheStoredOrderAgain` (Task 5).
5. **Large text on a narrow phone:** a long category name with "Built-in", ⊖ and ≡ keeps both controls on the row at font scale 2 in a 360 dp box → `rowsKeepTheirControlsWithLargeText` (Task 5).

---

### Task 1: Icons and the grouped-card look (core/ui)

**Files:**
- Add icons: `do_not_disturb_on`, `add_circle`, `drag_indicator` (via `tools/fetch_icons.py`)
- Modify: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/icons/LatticeIcons.kt`
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/GroupedCard.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/icons/LatticeIconsTest.kt`, `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/GroupedCardTest.kt`

**Interfaces:**
- Produces: `LatticeIcons.CircleMinus`, `LatticeIcons.CirclePlus`, `LatticeIcons.DragHandle`.
- Produces: `enum class CardEdge { Top, Middle, Bottom }`; `fun Modifier.cardPart(edge: CardEdge): Modifier` (composed: fills `surfaceContainerLow` and strokes 1 dp `outlineVariant`, as `SectionCard`'s `OutlinedCard`, rounding only the closed edge with `MaterialTheme.shapes.medium`'s corner; drawn as a rounded rect extended past the open edges and clipped to the item, so stacked parts read as one card); `@Composable fun CardTop(title: String?, hint: String? = null, modifier: Modifier = Modifier)` (a `Top` part: `SectionCard`'s title look, `titleSmall` marked `heading()`, then the hint in muted `bodyMedium`; with neither, only `Spacing.tight` of card); `@Composable fun CardBottom(modifier: Modifier = Modifier)` (a `Bottom` part, `Spacing.item` tall).

- [ ] **Step 1: Write the failing tests.** `LatticeIconsTest`: the three getters in its map, file count 29. `GroupedCardTest`: `theTitleIsAHeadingAndTheHintShows` (`CardTop("On person pages", "Drag to reorder.")`: the title node has `SemanticsProperties.Heading`, the hint text exists); `aTopWithoutTitleShowsNoText` (`CardTop(null)` has no text node).
- [ ] **Step 2: Run** `:core:ui:jvmTest --tests "*LatticeIconsTest*" --tests "*GroupedCardTest*"` → compile failure.
- [ ] **Step 3: Implement** (fetch the icons first).
- [ ] **Step 4: Run** the same → pass.
- [ ] **Step 5: Commit** `feat(ui): grouped card parts and the hide, show and drag icons (#170)`.

### Task 2: The drag-reorder helper (core/ui)

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/Reorder.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/ReorderTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class ReorderMove<K>(val key: K, val from: Int, val to: Int)
  @Stable class ReorderState<K : Any>(val listState: LazyListState) {
      val draggedKey: K?                 // null when idle
      val order: List<K>?                // the section's live order while dragging, else null
      fun offsetOf(key: K): Float        // the dragged row's translation; 0 for others
      fun start(key: K, keys: List<K>)
      fun dragBy(dy: Float)              // swaps with a section neighbour whose span holds the dragged row's middle
      fun end(): ReorderMove<K>?         // null when it ended where it started
      fun cancel()
  }
  @Composable fun <K : Any> rememberReorderState(listState: LazyListState): ReorderState<K>
  fun <K : Any> Modifier.reorderHandle(state: ReorderState<K>, key: K, keys: List<K>, onMove: (ReorderMove<K>) -> Unit): Modifier
  @Composable fun <K : Any> LazyItemScope.reorderItem(state: ReorderState<K>, key: K): Modifier
  ```
  `keys` are the section's lazy item keys in order; only they are swap targets, so a drag never leaves its section. `reorderHandle` uses `detectDragGestures` (y only), calls `onMove` once on release when the order changed, and while dragging runs a constant-speed auto-scroll when the dragged row is within 48 dp of the list's top or bottom edge (then re-checks swaps). `reorderItem`: the dragged row gets `zIndex(1f)` and `graphicsLayer { translationY = offsetOf(key) }`, plus a lifted shadow unless `reducedMotion()`; other rows `animateItem(fadeInSpec = null, fadeOutSpec = null)`, with `placementSpec = null` under reduced motion.

- [ ] **Step 1: Write the failing tests** on a test list: a `LazyColumn` (fixed 200 dp tall where noted) with a `"head"` item, rows keyed 1..4 (each 50 dp, a handle box tagged `handle-$k`), a `"foot"` item; rows drawn from `state.order ?: keys`.
  - `aDragReportsOneMoveOnRelease`: drag `handle-1` down 2.2 rows in small steps; before `up()` no move is recorded and `state.order == listOf(2, 3, 1, 4)`; after `up()` moves `== listOf(ReorderMove(1, 0, 2))` and `state.order == null`.
  - `aDragBackToItsPlaceReportsNothing` (Review Focus 2): down 2 rows, back up 2 rows, up → no moves.
  - `aDragStaysInItsSection`: drag `handle-4` down past `"foot"` and `handle-1` up past `"head"` → no move for 4; 1 stays first (no move).
  - `holdingNearTheBottomEdgeScrolls`: 20 rows in a 200 dp box; drag `handle-1` to 10 dp above the bottom and hold (advance `mainClock` 1 s) → `listState.firstVisibleItemIndex > 0`.
- [ ] **Step 2: Run** `:core:ui:jvmTest --tests "*ReorderTest*"` → compile failure.
- [ ] **Step 3: Implement.** Offset: `initialOffset + accumulatedDelta - currentItem.offset` (the item's `LazyListItemInfo` found by key), so a scroll or a swap keeps the row under the finger.
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(ui): drag to reorder a lazy list section (#170)`.

### Task 3: One screen, two tabs, one route (people)

**Files:**
- Create: `features/people/src/commonMain/kotlin/com/lattice/features/people/LabelsAndCategoriesScreen.kt`
- Modify: `LabelsScreen.kt`, `CategoriesScreen.kt` (drop the scaffold and the `*Screen` wrappers; take the snackbar host), `PeopleNavigation.kt`, `features/people/.../values/strings.xml`, `shared/src/commonMain/kotlin/com/lattice/shared/App.kt`
- Test: `features/people/src/jvmTest/kotlin/com/lattice/features/people/LabelsAndCategoriesContentTest.kt`, `OrganizeRouteTest.kt`; retarget `LabelsContentTest.kt`, `CategoriesContentTest.kt` to render through `LabelsAndCategoriesContent`

**Interfaces:**
- Produces: `enum class PeopleOrganizeTab { LABELS, CATEGORIES }`; `@Serializable data class LabelsAndCategoriesDestination(val tabName: String = PeopleOrganizeTab.LABELS.name)` with `constructor(tab: PeopleOrganizeTab)` and `val tab: PeopleOrganizeTab` (replaces both old destinations; `peopleGraph` wires `onManageLabels` → `LABELS`, `onManageCategories` → `CATEGORIES`; App's two settings lambdas navigate to `LABELS` and `CATEGORIES` until Task 6).
- Produces: `@Composable fun LabelsAndCategoriesContent(initialTab: PeopleOrganizeTab, onBack: () -> Unit, labels: @Composable (SnackbarHostState) -> Unit, categories: @Composable (SnackbarHostState) -> Unit, modifier: Modifier = Modifier)`: `SubPageScaffold` "Labels & categories" with the snackbar host, a `PrimaryTabRow` (tabs tagged `organize-tab-labels` / `organize-tab-categories`, texts the existing `labels_title` / `categories_title`; a tap animates the pager), a `HorizontalPager` tagged `organize-pager` (key = page).
- Produces: `@Composable fun LabelsAndCategoriesScreen(initialTab: PeopleOrganizeTab, onBack: () -> Unit, modifier: Modifier = Modifier, labelsViewModel: LabelsViewModel = koinViewModel(), categoriesViewModel: CategoriesViewModel = koinViewModel())`.
- Changes: `LabelsContent(labels, actions, message, onMessageShown, snackbar: SnackbarHostState, modifier, dialogSaves)` and `CategoriesContent(categories, actions, message, onMessageShown, snackbar: SnackbarHostState, modifier, dialogSaves)`: each shows its own message in [snackbar] (only while no dialog is open, as today).
- String: `organize_title` "Labels & categories".

- [ ] **Step 1: Write the failing tests.** A test helper `showOrganize(initialTab, labelActions, categoryActions, categories = …, categoryMessage = …, recreation: Recreation? = null)` (Recreation is `page/PersonTestFixtures.kt`'s).
  - `opensOnTheRoutesTab`: LABELS → `labels-add` exists, `categories-add` does not; CATEGORIES → the reverse.
  - `aTapOrASwipeSwitchesTabs`: tap `organize-tab-categories` → `categories-add`; swipe right on `organize-pager` → `labels-add`.
  - `theOpenTabSurvivesRecreation`: start on LABELS, tap Categories, recreate → `categories-add` exists.
  - `theOpenDialogSurvivesRecreationOnTheCategoriesTab` (Review Focus 3): on CATEGORIES open the rename dialog for Hobbies (today's `category-rename-4`; Task 5 retargets it to the row), recreate → `name-field` shows "Hobbies" and the Categories tab is current.
  - `aTabsMessageShowsInTheScreensSnackbar`: categories message "Could not save." → that text shows.
  - `OrganizeRouteTest.theRouteCarriesItsTab`: in a bare `NavHost`, navigate to `LabelsAndCategoriesDestination(PeopleOrganizeTab.CATEGORIES)` → `toRoute` gives CATEGORIES; `LabelsAndCategoriesDestination()` gives LABELS.
  - Retarget the existing tab tests' `show` through the helper; their assertions stay.
- [ ] **Step 2: Run** `:features:people:jvmTest --tests "*LabelsAndCategories*" --tests "*OrganizeRoute*" --tests "*LabelsContentTest*" --tests "*CategoriesContentTest*"` → compile failure.
- [ ] **Step 3: Implement.** Remove `CategoriesScreen`, `LabelsScreen`, `CategoriesDestination`, `LabelsDestination`.
- [ ] **Step 4: Run** the same, plus `:shared:compileCommonMainKotlinMetadata` → pass.
- [ ] **Step 5: Commit** `feat(people): labels and categories as one tabbed screen (#170)`.

### Task 4: Labels tab and the edit dialog's Delete (people)

**Files:**
- Modify: `ManageSupport.kt` (`NameDialog`), `LabelsScreen.kt`, strings
- Test: `LabelsContentTest.kt`

**Interfaces:**
- Changes: `internal fun NameDialog(title: String, initial: String, error: String?, onSave: (String) -> Unit, onDismiss: () -> Unit, builtInNote: String? = null, onDelete: (() -> Unit)? = null, deleteTag: String? = null)`: the note in muted `bodySmall` under the field; Delete a `TextButton` in `colorScheme.error`, tagged [deleteTag], before Cancel.
- Produces (core of the row look, reused in Task 5): `@Composable internal fun OrganizeRow(name: String, builtIn: Boolean, tag: String, onEdit: () -> Unit, modifier: Modifier = Modifier, actions: List<CustomAccessibilityAction> = emptyList(), trailing: @Composable RowScope.() -> Unit)`: a `Middle` card part, one `clickable(role = Role.Button, onClickLabel = rename)` row (min height 48 dp) tagged [tag]: the name (`weight(1f)`, `bodyLarge`), a `TagChip` "Built-in" when [builtIn], then [trailing]; [actions] as `customActions`.
- Labels page: `CardTop(null)`, a row per label (`label-{id}`, trailing a decorative `ChevronRight`), `CardBottom()`, then `AddButton` "Add label" (`labels-add`). A tap opens Rename; a built-in label's dialog shows `labels_builtin_note`; your own has Delete (`label-delete-{id}`), which closes the dialog, then opens today's confirmation.
- Strings: `built_in` "Built-in", `labels_builtin_note` "Built-in: it can be renamed, not deleted.".

- [ ] **Step 1: Write the failing tests** (retarget `label-rename-{id}` taps to `label-{id}`):
  - `builtInLabelsExplainThemselves`: three "Built-in" tags (unmerged tree); opening `label-1` shows "Built-in: it can be renamed, not deleted." and no `label-delete-1`; opening `label-4` shows `label-delete-4` and no note.
  - `deleteLabelAsksFirst`: tap `label-4`, `label-delete-4` → `name-field` gone, 'Delete "Neighbour"?' and "It is removed from everyone who has it. Their pages and entries stay." shown; `confirm-cancel` → no dialog at all, no calls; again and `confirm-delete` → `delete(4)`.
  - `lateSaveDoesNotCloseANewerDialog`, `addAndRename`: as today, retargeted.
- [ ] **Step 2: Run** `:features:people:jvmTest --tests "*LabelsContentTest*"` → fail.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(people): labels as a card; delete from the edit dialog (#170)`.

### Task 5: Categories tab: two cards, ⊖/⊕, drag, TalkBack moves (people)

**Files:**
- Modify: `CategoriesScreen.kt`, strings
- Create: `features/people/src/commonMain/kotlin/com/lattice/features/people/ShownMove.kt`
- Test: `CategoriesContentTest.kt`, `ShownMoveTest.kt`

**Interfaces:**
- Consumes: Task 1's card parts and icons, Task 2's `ReorderState`/`reorderHandle`/`reorderItem`, Task 4's `OrganizeRow` and `NameDialog`.
- Produces: `internal fun fullIndexForShownMove(all: List<DetailCategory>, shownOrder: List<Long>, id: Long): Int?`: [all] is the stored order (hidden included), [shownOrder] the shown ids after the move; returns `moveCategory`'s `toIndex` by the move rule above, or null when the shown order did not change.
- Page: `CardTop("On person pages", "Drag to reorder.")`, shown rows (or "None shown."), `CardBottom()`; only when some are hidden, `CardTop("Hidden", categories_hidden_hint)`, hidden rows, `CardBottom()`; then `AddButton` "Add category" (`categories-add`). Shown row trailing: ⊖ `IconButton` (`category-hide-{id}`, "Hide {name}") and the ≡ handle (`category-handle-{id}`, 48 dp, no description); hidden row trailing: ⊕ (`category-hide-{id}`, "Show {name} on person pages"). Shown rows carry custom actions `move_up` / `move_down` (not at the ends), each one `move` through `fullIndexForShownMove`. A tap opens Rename (built-in: `categories_builtin_note`; own: Delete `category-delete-{id}`, which closes the dialog, then runs `detailCount` and today's confirmation or snackbar).
- Strings: `categories_shown_title` "On person pages", `categories_drag_hint` "Drag to reorder.", `categories_hidden_title` "Hidden", `categories_hide_action` "Hide %1$s", `categories_show_action` "Show %1$s on person pages", `categories_none_shown` "None shown.", `categories_builtin_note` "Built-in: it can be renamed or hidden, not deleted."; remove `categories_hidden`, `categories_show`, `categories_hide`.

- [ ] **Step 1: Write the failing tests.** Fixture order: NOTES(1, built-in), PETS(5, hidden, own), LIKES(2, built-in), HOBBIES(4, own).
  - `ShownMoveTest`: HOBBIES to before LIKES → 2; NOTES to after HOBBIES → 3; NOTES to after LIKES → 2 (lands right after LIKES, PETS stays before it); unchanged order → null; with no hidden categories the shown index.
  - `theTwoCardsHoldShownAndHidden`: "On person pages" and "Hidden" headings; `category-hide-5` described "Show Pets on person pages", `category-hide-4` "Hide Hobbies"; PETS's row is below HOBBIES's; with none hidden, no "Hidden" heading; with all hidden, "None shown.".
  - `hideAndShowCallSetHidden`: `category-hide-5` → `setHidden(5,false)`; `category-hide-4` → `setHidden(4,true)`.
  - `dragAcrossAHiddenCategorySavesTheFullIndex` (Review Focus 1): drag `category-handle-4` up one row → calls `== listOf("move(4,2)")`.
  - `moveUpAndDownForTalkBack`: `category-1` has only "Move down", `category-2` both, `category-4` only "Move up", `category-5` none; invoking "Move up" on `category-4` → `move(4,2)`.
  - `aFailedMoveShowsTheStoredOrderAgain` (Review Focus 4): after the drag above, HOBBIES's row is above LIKES's; set the message → HOBBIES is below LIKES again.
  - `rowsKeepTheirControlsWithLargeText` (Review Focus 5): font scale 2, 360 dp box, a built-in named "Things they always bring up": `category-hide-{id}` and `category-handle-{id}` have width > 0 and sit inside the row.
  - Today's tests retargeted: `aMessageShowsInTheAddDialog`; `categoriesBuiltInHasNoDelete` via the dialog (note shown, no Delete for 1 and 2; Delete for 4 and 5); `deletingCategoryWithDetailsConfirmsWithCount`, `deletingEmptyCategoryStillAsks`, `failedCountDoesNotOpenDeleteConfirmation` (tap the row, then `category-delete-{id}`; the edit dialog is gone first); `lateSaveDoesNotCloseANewerDialog` (row tap); `renameAndAdd`.
- [ ] **Step 2: Run** `:features:people:jvmTest --tests "*CategoriesContentTest*" --tests "*ShownMoveTest*" --tests "*LabelsAndCategories*"` → fail.
- [ ] **Step 3: Implement.** Keep the dropped order (`pendingOrder`) until `categories` changes or `message` becomes non-null.
- [ ] **Step 4: Run** → pass; then the whole `:features:people:jvmTest`.
- [ ] **Step 5: Commit** `feat(people): categories in two cards with drag, hide and show (#170)`.

### Task 6: One Settings row; CLAUDE.md

**Files:**
- Modify: `features/settings/.../SettingsScreen.kt`, `SettingsNavigation.kt`, `features/settings/.../values/strings.xml`, `shared/.../App.kt`, `CLAUDE.md`
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/home/SettingsContentTest.kt`

**Interfaces:**
- Changes: `SettingsScreen(viewModel, onTrackerBoard, onLabelsAndCategories, onReminders, …)`, `SettingsContent(state, onTrackerBoard, onLabelsAndCategories, onReminders, onSuggestions, onData, onLicences, modifier)`, `settingsGraph(…, onLabelsAndCategories: () -> Unit = {})`; App passes `{ navController.navigate(LabelsAndCategoriesDestination()) }`.
- Strings: `settings_labels_categories` "Labels & categories", `settings_labels_categories_summary` "Relationship labels and detail categories"; remove `settings_labels`, `settings_labels_summary`, `settings_categories`, `settings_categories_summary`.

- [ ] **Step 1: Write the failing tests:** row tags lose `categories`; `staticSubtitlesUntilRead` expects "Labels & categories" over "Relationship labels and detail categories"; `liveSubtitles` expects "Family, Friend, Work… · 4 categories"; `reminderWordings` expects "Family · 1 category"; new `eitherPartAlone`: labels unread with 4 categories → "4 categories", labels Family/Friend/Work (no more) with the count unread → "Family, Friend, Work"; `eachRowOpensItsPage` expects six rows; the large-text test keeps its labels and categories.
- [ ] **Step 2: Run** `:features:settings:jvmTest --tests "*SettingsContentTest*"` → fail.
- [ ] **Step 3: Implement;** update CLAUDE.md's people module text (one `LabelsAndCategoriesDestination(tab)`), core/ui's components list (grouped card parts, reorder helper).
- [ ] **Step 4: Run** the house rules' final run (each changed module's `jvmTest` and `compileCommonMainKotlinMetadata`, and `:shared:compileCommonMainKotlinMetadata`) → pass.
- [ ] **Step 5: Commit** `feat(settings): one row for labels and categories (#170)`.
