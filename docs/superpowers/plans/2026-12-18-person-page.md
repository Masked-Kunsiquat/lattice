# Person Page Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the person page becomes a profile card. It has a centred face header with label and link chips, three stat tiles, an About card, a Gifts card and a quiet Stay in touch card, above the unchanged With / Mentioned tabs (#129, first screen).

**Architecture:**
- New shared pieces go in `core/ui/components`: `InitialsFace`, `StatTile`, `SectionCard`, and `FoldedSection`, which is moved out of Insights' `FoldedList`.
- `features/people/page` rebuilds `PersonContent`'s layout on them. The view model, data, dialogs and `PersonActions` are kept. The only dialog change is an "Open entry" button in `DetailDialog`.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3), Compose resources, kotlin.test and Compose desktop UI tests.

**Spec:** `docs/superpowers/specs/2026-12-17-person-page-redesign-design.md`

## Global Constraints

- **Every action the old page offered stays reachable,** through the same dialog and confirmation (spec anti-goal).
- **Copy never says "causes" or "makes you".** The mood tile shows a number only for `PersonLine.Holds`.
- **No literal colours.**
  - The face colour comes from the theme: the seed picks one of `primaryContainer`, `secondaryContainer` or `tertiaryContainer`, with its matching `on…` colour for the text.
  - Mood colours come from `LocalMoodColors`: `goodInk` for better, `bad` for worse.
- **Icons** come from `LatticeIcons` (#123 is merged). The "↗" on a chip saved from an entry is a small text mark, by the spec's wording.
- **Screen text** goes in `features/people` (or `core/ui`) `strings.xml`. Counts use `<plurals>` that keep their number. Relative "last with" text is formatted in code from `today` (read from `AppClock`, as the page already gets it).
- **Accessibility:**
  - each tile is one merged item that reads "Last with: Yesterday";
  - the face is decorative (`clearAndSetSemantics {}`);
  - chips are buttons whose label is their text.
- **Spacing** uses `Spacing`. Build from `core/ui`; a piece a second screen needs lives there.
- **PR size:** a single PR, well under 100 files.

## Calls left to the builder (mine)

- **Initials:** the first letter of the first two words, uppercased, so "Sam Lee" is "SL" and "Sam" is "S". A name with no letters shows "?".
- **Face colour:** `seed` (the person id) mod 3 over the three container colours above.
- **Relative last-with:**

  | Days ago | Text |
  |---|---|
  | 0 | Today |
  | 1 | Yesterday |
  | 2–13 | N days ago |
  | 14–59 | N weeks ago (days / 7) |
  | 60–364 | N months ago (days / 30) |
  | 365 or more | the date ("Mar 9, 2025") |

  A future date, from a clock change, reads "Today".
- **The mood sheet** is an `AlertDialog` with the full #127 sentence and an OK button.
- **Stay in touch card text** follows the spec: "Stay in touch: every 3 weeks · next by Dec 19", from `StayInTouchView.dueOn`. A card that is due reads "· due now".
- **Gift ideas card:**
  - its own card after About, only when open or given gifts exist;
  - given gifts fold under "Given · N" (`FoldedSection`);
  - the card's "+" opens the add-gift dialog.

## Review Focus

1. **Nothing becomes unreachable.** Each of these has a test on its new path:
   - add date, detail, gift and link;
   - labels;
   - stay in touch, on and off;
   - manage categories;
   - edit and unlink a link;
   - open a link's person;
   - Edit, Archive and Delete.
2. **A brand-new person** (nothing noted, no labels, no links, never "with") sees:
   - the face;
   - the "+ Label" chip;
   - tiles reading "Never", "0" and "–" (no days yet);
   - one About line;
   - no Gifts card and no Stay in touch card.
3. **The mood tile never looks like a result** unless the line holds: Unclear shows "≈ 0", and Thin or None shows "–" with its caption.
4. **Recreation:**
   - the open-dialog and save-finishes-late tests keep passing (`memoryDialogSaver`);
   - the link menu and the mood sheet are plain `rememberSaveable` state.
5. **Long content:**
   - a long note wraps as a line;
   - many likes wrap in a `FlowRow`;
   - a long name wraps under the face;
   - the three tiles share the width equally and their captions wrap.

---

### Task 1: core/ui pieces

**Files:**
- Create:
  - `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/InitialsFace.kt`
  - `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/StatTile.kt`
  - `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/SectionCard.kt`
  - `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/FoldedSection.kt`
- Modify: `features/insights/.../FoldedList.kt` (uses `FoldedSection`), `core/ui` `strings.xml` (`section_add` "Add")
- Test: `core/ui/src/jvmTest/.../components/KitTest.kt`, plus a new `InitialsTest.kt`

**Interfaces (produced):**
- `fun initialsOf(name: String): String`.
- `@Composable fun InitialsFace(name: String, seed: Long, modifier: Modifier = Modifier, size: Dp = 64.dp)`: decorative.
- `@Composable fun StatTile(value: String, caption: String, onClick: () -> Unit, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified, description: String = "$caption: $value")`:
  - one merged clickable node whose content description is `description`;
  - the value in `titleLarge`, the caption in `labelMedium` / `onSurfaceVariant`.
- `@Composable fun SectionCard(title: String?, modifier: Modifier = Modifier, onAdd: (() -> Unit)? = null, addDescription: String? = null, content: @Composable ColumnScope.() -> Unit)`:
  - an outlined card (`surfaceContainerLow`);
  - the title in `titleSmall` and marked as a heading;
  - a trailing Add icon button when `onAdd` is set, described by `addDescription`.
- `@Composable fun FoldedSection(title: String, modifier: Modifier = Modifier, openLabel: String? = null, closeLabel: String? = null, content: @Composable ColumnScope.() -> Unit)`:
  - a full-width row with a trailing chevron;
  - its state description reads `fold_expanded` / `fold_collapsed`, and its click label is `openLabel` / `closeLabel`;
  - its open state is `rememberSaveable`.

- [ ] **Step 1: Failing tests**
  - `InitialsTest`:
    - `"Sam Lee"` → `"SL"`, `"sam"` → `"S"`;
    - `"  Ana  María  Ruiz "` → `"AM"`, `"Émile"` → `"É"`;
    - `"@@"` → `"?"`, `""` → `"?"`.
  - `KitTest`:
    - `aStatTileReadsAsOneItemAndClicks`: content description "Last with: Yesterday", and a click counts;
    - `aSectionCardsAddIsALabelledIcon`: content description "Add to About" clicks, and the title is a heading;
    - `aFoldedSectionOpensOnATap`: the content is hidden, a tap shows it, and the state reads Collapsed then Expanded;
    - `theFaceIsDecorative`: no node has the initials' text in the merged tree.
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest --max-workers=2` in the foreground. Expected: compile failure (the pieces are missing).
- [ ] **Step 3: Implement** the four pieces. `FoldedList` in Insights becomes a wrapper: an empty list still reads `empty`, and items render through `FoldedSection` with the Insights show/hide labels.
- [ ] **Step 4: Run** `./gradlew :core:ui:jvmTest :features:insights:jvmTest --max-workers=2 --continue`. Expected: PASS, with `unclearAndThinRowsOpenOnTap` unchanged.
- [ ] **Step 5: Commit** `feat(ui): InitialsFace, StatTile, SectionCard and FoldedSection (#129)`.

### Task 2: Header and stat tiles

**Files:**
- Create:
  - `features/people/.../page/Header.kt` (face, name, handles, archived, chips);
  - `features/people/.../page/StatTiles.kt` (tiles and the mood sheet);
  - `features/people/.../LastWith.kt` (`formatLastWith`).
- Modify:
  - `PersonContent.kt`: the new header and tiles replace the old header and `MoodLine`; the ⋮ menu gains "Add link…" and "Stay in touch…";
  - `Sections.kt`: the old `Header` and `relationshipsSection` are removed;
  - people `strings.xml`.
- Test: `PersonContentTest`, `RelationshipsContentTest`, a new `LastWithTest`

**Interfaces:**
- Consumes: Task 1's `InitialsFace` and `StatTile`.
- Produces:
  - `@Composable internal fun formatLastWith(date: LocalDate?, today: LocalDate): String`;
  - `internal fun daysWith(page: PersonPage): Int` (distinct `withHistory` local dates).

**Behaviour and tags:**
- **Label chips** (`person-label-<id>`) open the labels dialog. With no labels, a dashed `add-label` chip "Label" (with the Add icon) opens it.
- **Link chips** (`person-link-<linkId>`, text "Jo's mom" from `"${otherName}'s ${otherIs}"`) open a menu:
  - `link-open-<id>` "Open Jo";
  - `link-edit-<id>` "Edit link";
  - `link-unlink-<id>` "Unlink", through the existing confirm.
- **Tiles:** `tile-last-with`, `tile-days-with` and `tile-mood`, in a row tagged `section-tiles`.
  - Last with and Days with select the With tab and scroll to `section-tabs`.
  - Mood opens `mood-sheet` with the #127 sentence.
- **⋮ menu:** `menu-add-link` "Add link…" opens the add-link dialog; `menu-stay-in-touch` "Stay in touch…" opens its dialog.

- [ ] **Step 1: Failing tests**
  - `LastWithTest`: today → "Today"; 1 → "Yesterday"; 3 → "3 days ago"; 14 → "2 weeks ago"; 59 → "8 weeks ago"; 60 → "2 months ago"; 364 → "12 months ago"; 365 → the date; null → "Never".
  - `PersonContentTest`:
    - `theTilesReadLastWithDaysWithAndMood`: `lastWith` = yesterday and a 3-item `withHistory` over 2 dates give "Last with: Yesterday" and "Days with: 2". `Holds(22, 0.5, 0.1, 0.9)` shows "+0.5" in the tile, and the sheet reads the full #127 sentence.
    - `theMoodTileNeverLooksLikeAResultUnlessItHolds`:
      - `Unclear(22)` → "≈ 0", and the sheet reads "No clear difference in mood on days with them · 22 days";
      - `Thin(9)` → "–" with "14 days needed";
      - `None` → "–" with "no days yet".
    - `aTileOpensTheWithTab`: with the Mentioned tab selected, a tap on `tile-days-with` selects With.
    - `aBrandNewPersonSeesStartingPoints`: tiles "Never", "0" and "–", plus the `add-label` chip.
    - The old `aHoldingLineReadsInFull`, `aWorseLineSaysWorse`, `anUnclearLineReads` and the thin test are retargeted to read the sheet.
  - `RelationshipsContentTest`, retargeted:
    - label chips replace `header-labels`, and a chip opens the labels dialog;
    - `person-link-7` opens a menu whose `link-open-7` opens person 2, and whose `link-edit-7` and `link-unlink-7` keep the old flows;
    - `menu-add-link` replaces `add-link`;
    - `addLabelIsMultiSelectWithManage` opens through `person-label-1`;
    - `aPersonWithNoLabelsAddsOneFromTheChip` uses `add-label`.
- [ ] **Step 2: Run** `./gradlew :features:people:jvmTest --max-workers=2 --continue`. Expected: the new and retargeted tests fail.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(people): the person page header and stat tiles (#129)`.

### Task 3: About card

**Files:**
- Create: `features/people/.../page/AboutCard.kt`
- Modify:
  - `PersonContent.kt` (the About card replaces `datesSection`, `categorySection` and `manageCategoriesRow`);
  - `DetailDialog.kt` (an optional `onOpenEntry`, which adds the "Open entry" button tagged `detail-open-entry`);
  - `Sections.kt` (the old sections are removed);
  - `strings.xml`.
- Test: `PersonContentTest`

**Behaviour and tags:**
- **The card** is tagged `section-about`, titled "About", and its "+" (`about-add`) opens a menu:
  - `about-add-date` "Date";
  - `about-add-category-<id>` for each category by name;
  - `about-add-gift` "Gift idea";
  - `about-manage-categories` "Manage categories".
- **Dates:** one line each (`date-<id>`, the `formatDateRow` text), first.
- **Categories:** each category with details gets an uppercase heading (`about-category-<id>`).
  - Notes and custom categories show lines (`detail-<id>`, with the "from your entry" link `detail-source-<id>` as today).
  - Likes and Dislikes (by `builtin_key`) show chips (`detail-<id>`). A chip with a source shows " ↗" after its text, and its dialog has "Open entry".
- **Nothing noted:** one line, "Birthdays, notes, likes… Tap + to add the first." (`about-empty`).

- [ ] **Step 1: Failing tests** (`PersonContentTest`):
  - `aNewPersonSeesOneAboutLine`: the empty line exists, and "Add a date", "Add to Notes" and "Dates" don't. `about-add` lists Date, Notes, Likes, Dislikes, Gift idea and Manage categories.
  - `likesAreChipsAndASourcedChipOpensItsEntry`: a Likes detail with source 42 shows "Spicy food ↗", and a tap opens the dialog. `detail-open-entry` calls `onOpenEntry(42)` and closes the dialog.
  - `notesAreLinesWithTheirSourceLink`: the existing source tests pass unchanged on lines.
  - Retarget `emptySectionShowsOnlyAddRow` (replaced by the above), `birthdayHeadsUpPrefillsThree`, `anEditedHeadsUpSurvivesALabelChange`, `giftHintShownWhenGivenBefore` and `noGiftHintWhenNothingGiven` to open through `about-add` and its items.
  - `RelationshipsContentTest.manageCategoriesOpensCategories` opens through `about-add` → `about-manage-categories`.
- [ ] **Step 2: Run** `./gradlew :features:people:jvmTest --max-workers=2 --continue`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(people): the About card (#129)`.

### Task 4: Gifts, Stay in touch, order, docs

**Files:**
- Modify:
  - `PersonContent.kt` (the Gifts card, the Stay in touch card, the final order);
  - `Sections.kt` (gift rows move into `GiftsCard`);
  - `Formatting.kt` (`formatStayInTouch` → "next by");
  - `strings.xml`;
  - `CLAUDE.md` (the module line and the UI section's core/ui pieces);
  - `#129`'s checklist (via `gh` after the PR).
- Test: `PersonContentTest`, `RelationshipsContentTest`, `FormattingTest`

**Behaviour and tags:**
- **The Gifts card** (`section-gifts`, "Gift ideas") appears only when open or given gifts exist.
  - Open gifts are rows (`gift-<id>`, `gift-step-<id>`).
  - Given gifts sit under a `FoldedSection` "Given · N" (`gifts-given`).
  - Its "+" opens add-gift.
- **The Stay in touch card** (`section-stay-in-touch`) appears only when it's set, and a tap opens the dialog. When it's off, ⋮ → `menu-stay-in-touch` opens the dialog.
- **Order:** header → `section-tiles` → `section-about` → `section-gifts` → `section-stay-in-touch` → `section-tabs`.

- [ ] **Step 1: Failing tests**
  - `sectionsInSpecOrder`: the tag list above.
  - `giftStepsIdeaBoughtGiven`: steps on open gifts. The given gift is hidden until `gifts-given` is tapped, then `gift-3` shows with no step.
  - `noGiftsCardWithoutGifts`.
  - `stayInTouchOffAndEveryN`: the card reads "Stay in touch: every 3 weeks · next by Dec 19".
  - `stayInTouchOffRowReadsOff` → `stayInTouchOffShowsNoCardAndOpensFromTheMenu`: no `section-stay-in-touch`, and ⋮ → `menu-stay-in-touch` → `touch-off` is selected.
  - `FormattingTest`: the stay-in-touch line covers "next by" and "due now".
- [ ] **Step 2: Run** `./gradlew :features:people:jvmTest --max-workers=2 --continue`. Expected: FAIL.
- [ ] **Step 3: Implement,** remove dead code from `Sections.kt` (keep `TimelineRow`) and the unused strings, and update `CLAUDE.md`.
- [ ] **Step 4: Run** `./gradlew :core:ui:jvmTest :features:people:jvmTest :features:insights:jvmTest :features:people:compileCommonMainKotlinMetadata --max-workers=2 --continue`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(people): gifts and stay-in-touch cards; the profile page order (#129)`.
