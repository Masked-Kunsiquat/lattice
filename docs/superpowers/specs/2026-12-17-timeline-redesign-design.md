# Timeline redesign: a week strip on top, a composer at the bottom

Status: approved approach (B + C combined, quick entries save in place, a lighter save moment for the composer). Milestone v0.4.0. Owner's words in quotes. Mockups were shown in the brainstorm companion. They are described here in words, so this document stands on its own.

## Intent

The owner opens Lattice "mostly to log stuff, sometimes look back". Today the timeline is a stack of same-shaped rows with lines between them:
- check-ins and written entries differ only by a bold "Check-in";
- tokens show raw (`~office`, `@noor`, `+work`);
- logging means the "How are you?" faces at the top or a floating Write button.

The redesign makes logging the easiest thing on the screen and makes looking back a scroll up. It shares the goal of #125 (the save moment): logging should feel "a little more alive and intentional" and stop feeling "like a chore".

## Goals

1. **The list flips:** oldest at the top, newest at the bottom, like a chat. The screen opens at the bottom (today), just above the composer. Scrolling up looks back.
2. **Day headings:** "Today", "Yesterday", then "Tue 15 Dec", adding the year only outside the current year. They're small, uppercase and muted. The heading no longer carries a face; the week strip shows each day's face.
3. **Rows:**
   - **Mood bar:** each row has a thin bar on its leading edge in its entry's mood colour (`Face.nearest(valence)` → `LocalMoodColors`). An entry without a mood has no bar.
   - **Time:** muted, at the start.
   - **Text:** the entry's text, with tokens in soft colour and their symbol hidden (people, contexts and places each get their own theme colour).
     - A `@handle` that resolves to a person shows the person's name. One that doesn't resolve shows the handle. *(My call: the text in the database is unchanged; this is display only.)*
     - **In search results,** excerpts render tokens the same way. A match anywhere inside a token highlights the whole rendered token (searching "noor" highlights "Noor Haddad"), and an excerpt never starts in the middle of a token. The highlight code maps raw offsets to rendered ones. *(My call: search rows would otherwise look different from the timeline.)*
   - **Chips:** a check-in shows its trackers and its "with" people as chips under the text. The word "Check-in" goes away; the chips tell the kinds apart. *(My call.)*
   - **Photos:** thumbnails as today.
   - **Search:** search results use the same row (`EntryRow` is shared), so search gets the bar and the coloured tokens too.
4. **Week strip,** pinned at the top under a title that shows the month of the scrolled position, with 🔍 at the right as today:
   - **The days:** the last 7 days ending today. Each shows its weekday letter, its day's face (the mean valence of that day's entries, through `Face.nearest`, as the Insights calendar does) and its date. A day with entries but no mood shows a dot; a day with no entries shows nothing.
   - **Today:** highlighted.
   - **Tapping a day** scrolls the list to that day's heading (or to the nearest earlier day with entries).
   - **Swiping the strip** moves it a week back or forward, but never past today.
5. **The composer,** pinned above the bottom navigation:
   - **Layout:** a row of the five faces, then a text box ("Write something…") with ↗ (open the full editor) and ➤ (save).
   - **Saving:** typing and pressing ➤ saves an **entry** right there through `JournalRepository.saveEntry`, at the current time. Its mood is the face picked, if any (a face is selected only while there is text; tapping it again clears it). Tokens are derived from the text as for every entry. ➤ is disabled while the text is blank.
   - **With an empty box, tapping a face** opens the check-in screen with that mood, as the "How are you?" faces do today.
   - **↗** opens the full entry editor with the composer's text and face carried over. The composer then clears, and the editor's draft rules take over.
   - **Suggestions:** typing `@` suggests people as search's box does today. That suggestion piece moves to `core/ui`, and search and the composer share it.
   - **Saved state:** the unsent text and face survive a background kill (mirrored into the timeline view model's `SavedStateHandle`, as `editor_draft` is).
   - **No duplicates:** a save interrupted by process death is never added twice. Use the editor's save marker and `findSaved` check.
   - **While saving:** the composer is locked until the save lands.
   - **A failed save** keeps the text and shows the error as the editor does.
   - **After a save, people:** a `@handle` nobody holds gets the editor's "new person?" prompt on the timeline. The composer clears only after the prompts are answered, and the prompts survive a background kill as the editor's do. *(My call: otherwise a quick entry would leave unresolved mentions.)*
   - **After a save, no detour:** the composer stays on the timeline instead of opening the read view. "Find details" is one tap away on the new row. *(My call.)*
   - The floating Write button and the "How are you?" header are removed.
6. **The lighter save moment** (composer only):
   - **The new row:** it slides in under Today, and its face grows in.
   - **The line:** #125's one short true line ("3 entries this week", "First entry in 4 days. Welcome back") shows for about 2 seconds just above the composer.
   - **Reduced motion:** no movement; the line still shows.
   - **TalkBack:** it announces the line.
   - **The reminder offer:** #125's one-time "Want a nudge around this time tomorrow?" also shows here, as a small card above the composer with Remind me and Not now. It stays until it's answered or swiped away, and the same "never ask again" rule applies. Otherwise someone who logs only from the composer would never see it. *(My call.)*
   - **Before #125 lands:** if this ships before #125, only the row animation plays.
   - The full-screen moment of #125 stays for the check-in screen and the full editor.

## Non-goals and anti-goals

- **Not in the composer:** no photos, no energy, no trackers and no "with" people. ↗ and the check-in screen do those.
- **Saved entries:** no editing or deleting from the composer; tapping a row opens the entry as today.
- **No chat bubbles** and no left/right alignment: it is a journal, not a conversation.
- **Never a debt:** the strip never marks a missed day as a gap or a failure (an empty day is simply blank), and the line never says "you missed".
- **Copy and colour:** copy never says "causes" or "makes you". No literal colours.

## Constraints

- **Text:** the text is the source of truth. Mentions, contexts and places are derived on save, unchanged; display-only rendering never rewrites text.
- **Clock:** AppClock only: "now" for a composer save, "today" for the strip and the headings.
- **Building:** build from `core/ui` (the shared pieces from the person page redesign, plus the moved suggestion piece). The person page PR adds the shared chip (labels, links); the timeline uses it for tracker and "with" chips, and the check-in redesign will too. If the timeline goes first, it adds that chip instead. *(My call.)* Screen text goes in compose resources; counts are `<plurals>`.
- **Performance:** the timeline loads every entry today (`JournalDao.timeline()`, no paging). The flipped list must open at today without a visible jump on the S10's 1,400-day sample journal. If it can't, paging comes in here.
- **Shortcuts:** the "Check in" launcher shortcut and the digest's Today action are unchanged.
- **Tests:**
  - `TimelineScreen` and search row tests change with the layout;
  - the composer's save, restore, duplicate guard, `@` suggestions and face rules each get a test;
  - `EntryRow` keeps one implementation shared with search.

## Approaches considered

The layout options were shown as mockups:
- **A, a Today card on top:** logging in one card, each past day carded. It's good, but logging is still at the top, away from the thumb.
- **B, a composer at the bottom (chosen, with C's strip):** chat-like; logging always under the thumb.
- **C, a week strip with a log card (its strip chosen):** quick jumps back in time.

Composer behaviour:
- **Save in place (chosen):** pick a face if you like, type, ➤.
- **The box as a shortcut to the editor:** simpler, but logging takes as many steps as today.

The save moment:
- **A lighter in-place moment for the composer (chosen).**
- **The full-screen moment everywhere:** heavier for quick notes.

How to build it, my call: rework `TimelineScreen` in place and add the composer and the strip in `features/journal`. A separate quick-entry screen would add the step this removes.

## Order in v0.4.0

1. The shared pieces and the person page redesign.
2. The save moment (#125).
3. This timeline, in two PRs: (a) the flipped list, rows and strip; (b) the composer and its lighter moment.
4. The check-in screen redesign.

## Left to the builder

- **Composer details:** how it behaves with the keyboard open (for example, collapsing the faces).
- **Animations:** their exact timing and curves.
- **The strip:** whether it highlights the day currently scrolled to.
- **Token colours:** which theme containers they use.
- **Tags** for the new pieces.
