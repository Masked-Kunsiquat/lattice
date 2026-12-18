# Check-in redesign: one question, then one calm page

Status: approved approach (A + B combined). Milestone v0.4.0. Owner's words in quotes. Mockups were shown in the brainstorm companion. They are described here in words, so this document stands on its own.

## Intent

The owner doesn't have a check-in habit yet ("idk tbh, i dont use the app much yet"), so this is not designed around a usage pattern. It is designed to be "focused/intentional".

What's wrong today:
- **Save is out of reach:** the screen is longer than one phone screen, so Save sits under Photos and needs a scroll.
- **Nothing stands out:** the faces, Energy, the 12 tracker buttons and every person are outlined boxes with the same weight.
- **"With" lists everyone,** which becomes a wall as people are added.
- **The extras come last:** "Add a note" and Photos sit at the bottom.

The redesign makes the mood a single deliberate question and makes everything else optional, fast and visible without scrolling. With the timeline redesign, a face tapped in the composer opens this screen, so it's where every "more than a line" log happens.

## Goals

1. **On open: one question.** Only "How are you?", the time of day ("Thursday evening") and the five faces, centred, with Save shown but disabled.
   - A check-in opened with a face already chosen (`CheckInDestination(face)`: the composer, the launcher shortcut with a face, a restored draft) skips this and opens at step 2.
2. **After a face: one calm page.** The faces shrink into a row at the top (the chosen one lit, the others dimmed but still tappable), and the rest grows in below in order:
   - **Energy:** Low / OK / High chips, optional, as today.
   - **"What did today hold?"**
     - **The tiles:** compact tiles for the on-board trackers in board order (`on_board`, `board_order`). Each shows its emoji and either its name or its value once set (😴 7.5 h, ☕ 2).
     - **Taps:** today's rules stay: a toggle switches; a count adds 1 per tap, and a long press resets it; a value tracker opens today's value entry.
     - **"Today so far":** the line (`JournalRepository.trackerDay`) keeps its amounts ("So far today: ☕ ×3 · 😴 7 h") and sits as a muted line under the heading, wrapping if it must. *(My call.)*
     - **More than 7 trackers:** the first 7 show, and a "⋯ N more" tile expands the rest in place. *(My call.)*
   - **"Who were you with?"**
     - **The chips:** the first 3 people in `PeopleDao`'s existing order (most recent "with" day first, then people never marked "with" by name), so a new journal still shows three people. Then "🔍 Someone else", which opens a search of all people (the `@`-suggestion piece shared with search and the composer). *(My call.)*
     - **No new people here:** a search with no match says "No one matches" and points to People. Check-in never creates a person, as today. *(My call.)*
     - **The order:** #64 (v0.5.0) later changes which people show first.
     - **Picked people:** anyone picked from search joins the chips for this check-in.
     - **Contact modes:** in person, call and messages are chosen as today.
     - **Rule:** only an explicit tap here writes contact (a mention is never contact).
   - **"Anything else?"** An inline note field with a 📷 button for photos. The photo rules, the staging and the draft mirroring stay as they are.
3. **Save** is pinned at the bottom from the start: disabled until a face is chosen, enabled after. Mood alone is a complete check-in. A save plays #125's full-screen moment.
4. **The header:** Close at the left, the date and time at the right. The time is display only: a check-in is saved at "now", as today. *(My call: changing it needs a data-layer change, out of scope.)*
5. **Leaving with something entered:** Close and system Back ask "Discard this check-in?" (`ConfirmDialog`) once anything beyond the starting face is set (energy, a tracker, a person, a note or a photo). With nothing entered, they leave at once. Today Back leaves silently. *(My call, from the rule that destructive actions get a confirmation.)*

Every behaviour of today's check-in stays:
- the draft in `SavedStateHandle` (`checkin_draft`);
- the save marker and the `findSaved` lock after a kill;
- photo staging and picks queued until the draft is ready;
- "Today so far";
- the "a check-in on top wins" navigation rule.

## Non-goals and anti-goals

- **No Next button and no wizard:** step 1 is the only gate, and everything after it is one page.
- **No new tracker kinds, and no tracker editing here:** the board editor stays in Settings.
- **No Health Connect reading** (that's #130; its design decides how a recorded value shows on a tile), and no likelihood ordering of people (that's #64).
- **Nothing reads as required** beyond the face. No "you didn't log X".
- **Rules unchanged:** copy never says "causes" or "makes you"; a mention is never contact; no literal colours.

## Order and dependencies

This comes last in the v0.4.0 order (person page, then #125, then the timeline, then this), so the shared chip, the shared `@`-suggestion piece and #125's save moment exist when it starts. If it is built earlier: it adds whichever shared piece is missing to `core/ui`, and without #125, Save closes the form as today. *(My call.)*

## Constraints

- Build from `core/ui`: the shared chip (from the person page or timeline work), the tracker tile as a new shared piece (the timeline's tracker chips and Settings' board editor may want it), and the people search piece.
- Screen text in compose resources, counts as `<plurals>`; times of day ("Thursday evening") formatted in code from `AppClock`.
- **Motion:** the step 1 → 2 transition animates. With "remove animations" on, the page simply appears.
- **TalkBack:** it announces the new sections when they appear.
- **Tests:** today's `CheckIn*` tests keep passing, retargeted to new tags. New tests cover:
  - step 1 shown only without a face;
  - Save disabled until a face is chosen;
  - "N more" expanding;
  - the recent-people rule;
  - picking someone through search.

## Approaches considered

The options were shown as mockups:
- **A, one question at a time:** mood, then trackers, then people, then a note, with "save now" on every step. It's deliberate, but it takes more taps.
- **B, one calm page:** everything on one screen, with Save pinned. It's fast, but it has less of a ritual.
- **C, mood first, with extras in a sheet:** a big face and a sheet below.
- **Chosen: A + B.** The mood is asked alone (A's focus), then the page opens in place (B's speed).

How to build it, my call: rework `CheckInScreen` in place, keeping `CheckInViewModel` and its state. The rework adds:
- a "step" that is derived, not stored: step 1 while no face is chosen;
- the recent-people read;
- the people search.

A new screen would throw away the tested draft, save and photo machinery.

## Left to the builder

- The animation details, and the tile and chip sizes within `Spacing`.
- How the "N more" expansion animates.
- Where the time-of-day words change (morning, afternoon, evening, night).
- Tags for the new pieces.
