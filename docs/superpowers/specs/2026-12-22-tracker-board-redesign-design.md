# Tracker board redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/tracker-board-redesign.html`: open it in a browser), with the ⊖/⊕ symmetry added at the owner's request. Milestone v0.4.0, part of #129: the second of four Settings designs. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

The tracker board (Settings → Tracker board) decides which trackers the check-in shows and in what order. Today it's one list of every unarchived tracker, on the board or not, mixed together, and each row carries four controls (↑, ↓, Edit, Archive). The check-in shows only the first 7 board trackers before "N more" (`TRACKERS_SHOWN` in `CheckInScreen.kt`), and nothing here says so. The goals:
- The board's order reads as what the check-in will show, including where "N more" starts.
- Trackers kept off the board (a Daylio import can add dozens) are apart from the board and easy to move either way: the owner asked that taking a tracker off the board be as plain as putting one on.
- Editing explains itself: what each kind means, why a tag can't change, and how the tracker will look on the check-in.

## Goals

The mockup shows the board, both cards, the editor sheet (add and edit) and the archived fold.

1. **Sub-page:** `SubPageScaffold` "Tracker board", the extended FAB "Add tracker" as today (it clears an old error first, as today).
2. **"On the check-in" card** (`SectionCard` titled "On the check-in"):
   - A muted hint: 'Drag to reorder. The first 7 show at once; the rest under "N more".' The 7 comes from the same constant the check-in uses *(my call: move `TRACKERS_SHOWN` somewhere both modules can read, such as core/ui next to `TrackerTile`, rather than repeating the number)*.
   - The board trackers (`onBoard && !archived`) in board order. Each row: the emoji in a small tile, the name, a muted "#tag · kind (unit)", then a **⊖** icon button and a **≡** drag handle.
   - After the 7th row, a dashed divider reading 'under "N more"' (N = the rows after it), only when there are more than 7.
   - With no board trackers: a muted line, "Nothing yet: put trackers on from below." (or the add button).
3. **"Not on the check-in" card,** shown only when it has rows: unarchived trackers with `onBoard = false`, in board order. Each row: emoji, name, "#tag · kind", and a **⊕** icon button.
4. **⊖ and ⊕** (owner's request: both directions look alike):
   - ⊖ takes the tracker off the board (`onBoard = false`); it moves down into the second card, keeping its board order. TalkBack: "Take {name} off the check-in".
   - ⊕ puts it on the board **at the end** (`onBoard = true`, then its order after the last board tracker). TalkBack: "Put {name} on the check-in".
   - Both are one tap with no confirmation: each undoes the other.
   - The view model gains `setOnBoard(id, onBoard)` (today only `edit` can change it, with every field). Putting on reuses `reorder(boardIds + id)`.
5. **Drag to reorder** (board rows only):
   - Dragging the ≡ handle moves the row within the board card; the others shift live. On release the new order is saved with `reorder(ids)` (board ids only; it keeps the rest after them). One save per drag, never one per row crossed.
   - The divider for "N more" follows the order as it changes.
   - **Accessibility:** each board row has TalkBack custom actions "Move up" and "Move down" (not at the ends), using the existing `moveUp`/`moveDown`. The ↑ and ↓ buttons go.
   - **Built in-house** as a core/ui piece, with no new dependency *(my call)*: a drag-reorder helper for a `LazyColumn` section (state that holds the dragged key and offset, plus a handle modifier using `detectDragGestures`).
   - **The board rows are keyed lazy items, not children of one `SectionCard`** *(my call)*: `SectionCard` holds a `Column`, so rows inside it couldn't be lazy items or auto-scroll. Instead, the two cards are drawn as grouped lazy items: a header item, row items and an end item, given a card's look (first and last rounded, the same colour and border as `SectionCard`) by a small core/ui helper, so they read as the cards in the mockup.
   - **Auto-scroll:** a drag held near the top or bottom edge scrolls the list, so a tracker can move from first to last on a long board *(my call: in scope, a simple constant-speed version)*. Categories also reorders with ↑ and ↓ today (`CategoriesScreen.kt`), and its redesign (the fourth Settings design) is expected to reuse it.
   - Reduced motion: rows still move, without the lifted shadow animation.
6. **A tap on a row** (anywhere but its buttons) opens the editor sheet for that tracker. Edit and Archive leave the rows.
7. **Editor sheet** (`ModalBottomSheet`, replacing `TrackerEditDialog`), titled "Add tracker" or "Edit tracker":
   - **Emoji and name** side by side: the emoji in a large tappable box (a text field, `take(16)` as today, default ⭐), then "Name".
   - **Tag:** "#" prefix. When adding: editable, with the muted line "What you type in an entry: #{tag}. It can't change later." When editing: shown disabled, with "Can't change: your entries use #{tag}." (the tag stays because entry text names it).
   - **Kind:** a segmented button (Toggle, Count, Value) with one muted line for the chosen kind: Toggle "Did it or not, once a day.", Count "How many times: each tap adds one.", Value "A number you type, like hours of sleep."
   - **Unit (optional):** shown for Count and Value only *(my call: today it's shown disabled for Toggle)*; switching to Toggle clears it, as `normalizedUnit` already does on save.
   - **On the check-in:** a switch row (one toggleable node, tag `on-board-switch`, as today). Saving with it turned on (from off) puts the tracker at the end of the board, as ⊕ does *(my call: two ways in, one behaviour)*; `edit` reorders in that case.
   - **Shows as:** a live preview using core/ui `TrackerTile` exactly as the check-in draws a tapped tile, so the owner sees the real thing *(my call)*. The check-in's wording (`detailText()`, `displayLabel()` and the strings `tracker_added`, `tracker_count_today`, `tracker_value_today`: "Added today", "2 today", a value tile's name replaced by "7.5 h" with "Today") moves from features/journal into core/ui beside `TrackerTile`, and both screens use it; the check-in's tests are retargeted. The preview sits at the check-in's half width and isn't interactive: `TrackerTile` gains an optional `onClick` (null: no click and not read as a button) *(my call)*.
   - **Errors** as today, beside their fields: a bad tag, a taken tag, a blank name; "Couldn't save" for anything else.
   - **Actions:** Save. When adding, Cancel. When editing an unarchived tracker, **Archive** (no confirmation: it's undone from the fold, and its history keeps resolving). When editing an archived tracker, **Restore**.
   - The sheet's form survives rotation (`rememberSaveable`, as the dialog's does).
8. **Feedback** *(my call)*: Archive (from the sheet) shows a snackbar "{name} archived" with **Undo** (restores it), since the tracker disappears into a closed fold. ⊖ and ⊕ show nothing: the row visibly moves between cards. The scaffold's snackbar slot holds it; a failed save keeps today's "Couldn't save" line.
9. **Archived fold:** `FoldButton` "Archived (N)", closed by default, as today. Each row: emoji, name, "#tag · kind", and a "Restore" text button; a tap on the row opens the sheet. Archiving leaves `onBoard` and the order alone, so Restore puts a tracker back in the card it came from. It's back at its old place only if nothing was reordered meanwhile; after a drag or ⊕ (which save only the board's ids, the rest following), it lands at the end of its card. That's today's behaviour too, and it stays *(my call: making `reorder` keep every other tracker's slot isn't worth the change)*.

## Inventory: what the screen does today, and where each goes

| Today | In the redesign |
|---|---|
| Hint: 'Trackers marked "on board" appear on the check-in screen, in this order.' | The board card's hint, which also names the 7 |
| One list of unarchived trackers, on and off board mixed, in board order | Two cards: on the check-in, not on it |
| Row: emoji, name, "#tag · kind (unit) · on/off board" | Kept, minus "on/off board" (the card says it) |
| ↑ / ↓ buttons (`moveUp`, `moveDown`) | Drag; TalkBack "Move up"/"Move down" actions |
| Edit button → dialog | A tap on the row → sheet |
| Archive button | In the sheet |
| Archived fold "Archived (N)"; Edit and Restore | Kept; a tap on the row edits, Restore stays on the row and in the sheet |
| "Add tracker" FAB → dialog (tag, name, emoji, kind, unit, on board) | Kept → sheet with the same fields |
| On-board switch in the dialog (`on-board-switch`) | Kept in the sheet; plus ⊖/⊕ on the rows |
| Errors: bad tag, taken tag, blank name, other; "Couldn't save" line on the board | Kept |
| `reorder(ids)` (drag result), unit normalised for toggles | Kept |

New: ⊖/⊕ with `setOnBoard`, the "N more" divider, kind explanations, the Shows as preview, the core/ui drag helper.

## Non-goals and anti-goals

- **No change to tracker data,** its rules (tags fixed once made, unit dropped for toggles) or how the check-in uses the board.
- **No deleting trackers:** archive keeps history resolving; there is still no delete.
- **No emoji picker:** the emoji stays a text field (the keyboard's emoji panel).
- **No new dependency** for dragging.
- **Anti-goal:** a drag must never save a half-finished order or one save per row; one `reorder` on release.

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `SectionCard`, `FoldButton`, `TrackerTile`, `Spacing`, `LatticeIcons`. New icons (the ⊖, ⊕ and drag handle: Material Symbols `do_not_disturb_on`, `add_circle`, `drag_indicator`, or close equivalents) go through `tools/fetch_icons.py` and `LatticeIconsTest`. `MoveUp`/`MoveDown` stay while categories uses them.
- **Screen text in compose resources.**
- **Tests:** today's tracker board tests keep passing, retargeted where needed. New tests cover:
  - the two cards' membership, and the "N more" divider shown only past 7, with the right N;
  - ⊖ and ⊕ (`setOnBoard`; ⊕ lands at the end of the board);
  - a drag saving one `reorder` with the board ids in the new order (drive the helper's state in a test);
  - TalkBack Move up/Move down actions present, absent at the ends;
  - the sheet: tag editable only when adding, kind explanation per kind, unit hidden for Toggle, the preview's detail per kind, Archive versus Restore versus Cancel;
  - restore returning a tracker to its card (its old place when nothing was reordered);
  - the sheet's switch turned on putting the tracker at the end of the board;
  - Archive's snackbar and its Undo;
  - the shared tile wording (moved from journal), used by both the check-in and the preview.
- **One PR:** the screen, the sheet, the core/ui drag helper and the moved constant.

## Approaches considered

- **Chosen: rework the editor in place,** keeping `TrackerBoardViewModel` (plus `setOnBoard`), with an in-house drag helper in core/ui.
- **Keep ↑/↓ buttons:** no drag code, but two buttons on every row, which is the clutter this removes. Rejected; they live on as TalkBack actions.
- **A reorder library:** less code to write, but a dependency for one gesture, and the project keeps its dependencies few (and lists every one under licences). Rejected *(my call)*.
- **Drag between the two cards to put on or take off:** neat, but harder to build and to find; ⊖/⊕ do it in one tap. Rejected.

## Left to the builder

- Sizes within `Spacing`; the emoji tile's size; the lifted row's look.
- Where `TRACKERS_SHOWN` lands, as long as the check-in and the board read the same value.
- The drag helper's API shape.
- Tags for new pieces (keep `on-board-switch`).
