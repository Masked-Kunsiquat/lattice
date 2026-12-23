# Labels and categories redesign (one tabbed screen)

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/labels-categories-redesign.html`: open it in a browser). Joining the two screens into one tabbed screen was the owner's idea. Milestone v0.4.0, part of #129: the last of four Settings designs. Builds on the tracker board design (`2026-12-22-tracker-board-redesign-design.md`), whose core/ui drag helper and grouped-card look it reuses. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

Labels (family, friend, work, plus the owner's own; they group people and drive the people list's filter chips) and detail categories (Notes, Likes, Dislikes, plus the owner's own; the sections of a person's page) are both about how people are organized, and both are small lists with the same actions. Today they're two screens built before the redesign: rows with up to five controls each (↑, ↓, Hide/Show, Rename, Delete), hidden categories greyed out among the rest, and nothing saying why a built-in has no Delete.

The goals:
- **One screen, "Labels & categories", with two tabs** (owner's idea): one place for how people are organized, and one row on the Settings home instead of two.
- The same patterns as the tracker board (cards, drag to reorder, ⊖/⊕, a tap to edit), so the management screens feel like one family.
- Built-ins explain themselves.

## Goals

The mockup shows both tabs, opening on either, the edit and delete dialogs, drag, and ⊖/⊕.

1. **The screen:** `SubPageScaffold` "Labels & categories", then a tab row (Labels, Categories) over a `HorizontalPager`, so tabs switch by tap or swipe. Dragging stays on the vertical ≡ handle, so it doesn't fight the swipe.
   - **Route:** one destination replaces `CategoriesDestination` and `LabelsDestination`: `LabelsAndCategoriesDestination(tab: PeopleOrganizeTab = LABELS)` (an enum, Labels or Categories; names are the builder's) *(my call)*.
   - **Who opens it:** the Settings home row (on Labels); the person page's "Manage labels" (labels dialog) on Labels and "Manage categories" (About ⋮) on Categories. `App` and `peopleGraph` wire them as today.
   - **The open tab** is kept with `rememberSaveable` (the route's tab is only the start), so rotation and process death keep it.
2. **Labels tab:**
   - One grouped card listing labels in their stored order (`sort_order, id`, unchanged; no reordering, as today).
   - Each row: the name, a "Built-in" tag for built-ins, and a ›. A tap opens the edit dialog. Tags `label-{id}` on the row.
   - "+ Add label" (`AddButton`, tag `labels-add`) under the card.
3. **Categories tab:**
   - **"On person pages" card:** the hint "Drag to reorder.", then the shown categories in order. Each row: the name, "Built-in" for built-ins, a **⊖** ("Hide {name}", tag `category-hide-{id}`) and a **≡** drag handle.
   - **"Hidden" card,** only when some are hidden: today's hint ("Hidden categories keep their details but don't show on person pages."), then each hidden category with a **⊕** ("Show {name} on person pages", same tag `category-hide-{id}`).
   - ⊖/⊕ call `setHidden` (no confirmation: each undoes the other). A hidden category keeps its place in the order, so showing it again puts it back where it was.
   - **Drag** uses the tracker board's core/ui helper: only shown categories are dragged; on release one `move(id, toIndex)` is saved, with `toIndex` converted to the full list's index (hidden categories included) *(the builder works out the conversion; one save per drag)*. TalkBack offers "Move up"/"Move down" actions on shown rows (not at the ends), and the ↑/↓ buttons go.
   - Rows tagged `category-{id}`. "+ Add category" (tag `categories-add`).
   - Both cards use the grouped lazy-item card look from the tracker board design (drag needs lazy items).
4. **Edit dialog** (both tabs; today's `NameDialog`, gaining an optional Delete): titled "Rename label" / "Rename category" (or "Add label" / "Add category" from + Add), the name field, Save and Cancel, errors in place as today ("Enter a name." and the repositories' refusals).
   - **Built-in:** the muted line "Built-in: it can be renamed, not deleted." for a label, "Built-in: it can be renamed or hidden, not deleted." for a category *(my call)*, and no Delete.
   - **Your own:** a **Delete** text button (in the error colour, tags `label-delete-{id}` / `category-delete-{id}`). **Delete closes the edit dialog first** *(my call)*, then runs today's steps with no dialog open, exactly as the old row button did, so a count refusal shows in the snackbar where TalkBack can reach it, and the existing dialog state and saver need no new "came from" state. Cancel on the confirmation closes it (back to the list, not to the edit dialog). The confirmations:
     - Label: 'Delete "{name}"?' with "It is removed from everyone who has it. Their pages and entries stay."
     - Category: first `detailCount` (today's rule: an unknown count refuses with the snackbar 'Could not check what is in "{name}". Nothing was deleted.'), then 'Delete "{name}" and its N details?' or 'Delete "{name}"?' with today's text.
   - The dialog machinery stays as it is (`DialogSaves`, `CloseOnSave`, the token, the saver that restores the open dialog after rotation): it moves along with each tab's content.
5. **No success message after a delete** *(my call: as today; the row disappearing is the feedback)*.
6. **Messages:** each tab's snackbar messages (save and delete failures, the count refusal) show in the screen's one snackbar host *(my call)*; each view model keeps its own `message`.
7. **Settings home:** its "Your journal" card shows **two** rows: Tracker board, and "Labels & categories" with the subtitle "{first three label names, as stored}… · N categories" (for example "Family, Friend, Work · 4 categories"; shown categories counted; "…" only when there are more than three labels). The Settings home design is updated to match (see Related).

## Inventory: what the screens do today, and where each goes

| Today | In the redesign |
|---|---|
| Two screens: Categories, Labels; two Settings rows; person-page links to each | One screen with two tabs; one Settings row; each person-page link opens its tab |
| Categories: hint about hidden | The Hidden card's hint |
| Categories: ↑/↓ (`category-up/down-{id}`, `move`) | Drag; TalkBack Move up/down |
| Categories: Hide/Show (`category-hide-{id}`) | ⊖/⊕ with the same tag; hidden ones in their own card |
| Categories: "(hidden)" greyed in the list | The Hidden card |
| Categories: Rename (`category-rename-{id}`) | A tap on the row opens the dialog (tag the row's tap target `category-rename-{id}` or retarget the tests) |
| Categories: Delete (own only; `detailCount` first; refusal snackbar; confirm with count) | In the dialog; same steps and copy |
| Categories: "+ Add category" (`categories-add`) | Kept |
| Labels: Rename (`label-rename-{id}`), Delete own (`label-delete-{id}`) with confirm | A tap opens the dialog; Delete in it; same copy |
| Labels: "+ Add label" (`labels-add`) | Kept |
| Dialog survival across rotation, late-save closing, snackbars | Kept |

New: the tabs and the single route, the "Built-in" tags and explanations, the two category cards.

## Non-goals and anti-goals

- **No new data** (no per-label people counts), and no change to repositories or ordering rules.
- **Labels stay unordered** by the owner (no drag for labels).
- **No change to delete rules:** built-ins can't be deleted; categories' details go with them, after the count check.

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `ConfirmDialog`, `AddButton`, the tracker board's drag helper and grouped-card look, `Spacing`, `LatticeIcons` (the ⊖, ⊕ and handle icons the tracker board design adds).
- **Build order** *(my call)*: after the **Settings home** PR (it adds the "Your journal" card and `SettingsHomeViewModel`, so this PR only collapses `onCategories`/`onLabels` into one row and adds the subtitle's category count) and after the **tracker board** PR (it adds the drag helper and icons). The order for these Settings PRs: home, tracker board, labels and categories; Data and Daylio any time after home.
- **Screen text in compose resources.**
- **Tests:** `CategoriesContentTest` and `LabelsContentTest` keep their behaviour assertions (retarget taps to the row and the dialog's Delete; `failedCountDoesNotOpenDeleteConfirmation` keeps its meaning, the edit dialog having closed first). New tests cover:
  - the route's tab opening on Labels or Categories, and the open tab surviving recreation;
  - the two category cards' membership, ⊖/⊕ calling `setHidden`;
  - a drag saving one `move` with the full-list index (a hidden category between shown ones included);
  - TalkBack Move up/down on shown rows, absent at the ends;
  - the dialog: the built-in line and no Delete for a built-in; Delete for your own leading to today's confirmations;
  - the Settings home's single row and its subtitle.
- **One PR** comfortably.

## Approaches considered

- **Chosen: one tabbed screen** (owner's idea), keeping `CategoriesViewModel` and `LabelsViewModel` and their contents, under one scaffold and route.
- **Two screens, restyled:** the first sketch; two rows and two routes for two small lists about the same thing. Superseded.
- **One screen with both lists stacked (no tabs):** no tab to find, but a long page mixing two kinds of thing, and categories' drag would scroll past labels. Rejected.

## Related

- **The Settings home design** listed "Detail categories" and "Relationship labels" as two rows; with this design it's one row, "Labels & categories", and `SettingsHomeViewModel` reads `PersonMemoryRepository.categories()` (shown count) beside the label names. That spec is updated in the same docs change.

## Left to the builder

- Names for the route, its tab enum and the new composables.
- Sizes within `Spacing`.
- Tags for new pieces (keep the old ones listed above where the element still exists).
