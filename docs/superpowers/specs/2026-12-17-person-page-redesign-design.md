# Person page redesign: a profile card

Status: approved approach (A, "Profile card", with About as grouped lines). Milestone v0.4.0. Owner's words in quotes. Mockups were shown in the brainstorm companion. They are described here in words, so this document stands on its own.

## Intent

The person page works, but it is "a lot of just text everywhere": one long column of plain rows in the same type. An empty section still shows its own "+ Add…" row, so a new person's page is mostly blue links. The two most personal facts, when you last saw them and the "Days with them" mood line, are a small grey line at the top and one at the bottom. The owner wants the page to feel like a profile of someone you know, not a form. This is the first screen of a wider refresh: the timeline and then check-in come next, and each builds from the same `core/ui` pieces.

## Goals

The page, top to bottom:

1. **Header, centred:**
   - **The face:** a circle with the person's initials on a colour, then their name and `@handle` (the primary handle) in the accent colour.
   - **Below the handle:** any other handles ("also @x, @y") and the "Archived" marker, both kept as they are today.
   - **Label chips:** their labels; tapping one opens the existing labels dialog. *(My call.)*
   - **Link chips:** their links to other people (for example "Jo's sister ›"). Tapping one opens a small menu: "Open Jo", "Edit link", "Unlink". "Unlink" goes through the existing confirmation, so editing and unlinking stay reachable. *(My call.)*
   - **Starting points:** a person with no labels shows a dashed "+ Label" chip. Links are added from the ⋮ menu.
2. **Three stat tiles** in a row:
   - **Last with:**
     - a relative day: "Today", "Yesterday", "3 days ago", "2 weeks ago";
     - past a year, the date;
     - "Never" when there is none.
   - **Days with:** the number of distinct days they were marked "with" (all time, from the With them history). The mood sentence's own "· N days" counts only the "with" days that have a mood, so the two can differ slightly; both are true, and each says what it counts. *(My call.)*
   - **Mood those days:** reads from the existing `PersonLine`:
     - Holds: the signed estimate (`signedTenths`), in the mood colour for better or worse;
     - Unclear: "≈ 0" in plain text;
     - Thin: "–" with the caption "14 days needed";
     - None: "–" with the caption "no days yet".
   
   **Tapping a tile:**
   - "Last with" and "Days with" switch to the With them tab and scroll to it.
   - The mood tile opens a small sheet with the full sentence from #127 ("Days with them tend to go with better mood: about +0.4 of a face (likely +0.2 to +0.6) · 56 days", or the unclear and thin sentences), so the exact wording is always one tap away.
   - The tiles replace today's "Last with" line and the separate mood line.
3. **About card:** everything noted about them, as grouped lines.
   - **Dates** come first, one line each with an icon: "Birthday · Mar 14 (in 87 days) · turns 37", as today.
   - **Then each category with entries,** in today's order (Notes, Likes, Dislikes, then custom ones):
     - a small uppercase heading;
     - Notes and custom categories show one line per detail (a sentence; "from your entry" stays where it applies);
     - Likes and Dislikes show their details as short chips. A chip saved from an entry shows a small "↗"; its edit dialog gains an "Open entry" button, the one dialog change in this design. *(My call: otherwise "from your entry" would be lost for chips.)*
   - **Editing:** tapping a line or chip opens its existing edit dialog.
   - **Adding:** the card's "+" opens a short menu: Date, each category by name, and "Manage categories". It replaces every per-section "+ Add" row and the "Manage categories" row.
   - **A person with nothing noted** sees one line in the card: "Birthdays, notes, likes… Tap + to add the first."
4. **Gift ideas card,** only when there are open gifts:
   - open gifts with their status step (idea → bought → given), using today's row actions;
   - given gifts fold into a "Given · N" line that opens on a tap (like the Insights folded lists);
   - when there are no open gifts but some were given, only the folded line shows.
   - **Adding:** from the About "+" menu, which gains "Gift idea", and from ⋮.
5. **Stay in touch:**
   - when it's set, a quiet one-line card ("Stay in touch: every 3 weeks · next by Jan 6"), which opens its dialog on a tap;
   - when it's off, nothing shows; ⋮ gains "Stay in touch…".
6. **With them / Mentioned tabs** and the entry list: unchanged.

**The ⋮ menu** keeps Edit, Archive/Unarchive and Delete, and gains "Add link…" and "Stay in touch…", so nothing that was reachable before becomes unreachable.

## Non-goals and anti-goals

- **Out of scope:**
  - no photos of people (filed as #128; the face falls back to initials there too);
  - no changes to the people list, the data or the database, and no dialog changes beyond the "Open entry" button above.
- **Every action still reachable:** an action the old page offered must not become unreachable, and each one still goes through the same dialog and confirmation.
- **Copy never says "causes" or "makes you".** The mood tile shows a number only when the line holds up; Unclear and Thin never look like a result.
- **No literal colours.** The face colour comes from the theme (an assignment from the person's id over a small set of theme container colours), and mood colours come from `LocalMoodColors`.
- **Icons:** emoji or text until #123 lands. If #123 is merged first, use its icons.

## Constraints

- Build from `core/ui`. The new shared pieces live there, because the timeline, check-in and people list will use them:
  - `InitialsFace(name, seed)`;
  - `StatTile(value, caption, onClick)`;
  - `SectionCard(title, onAdd, content)`;
  - a `FoldedList`-style fold. Insights has one; move it to `core/ui` rather than copying it.
- Screen text in compose resources, counts as `<plurals>`; relative "last with" text is formatted in code from `AppClock`.
- **Accessibility:**
  - each tile reads as one item ("Last with: yesterday");
  - the face is decorative (the name follows it);
  - the chips are buttons with their text as the label.
- **Tests:** `PersonContentTest`'s section-order and empty-state tests change with the layout. Every existing behaviour test (dialogs, gift steps, links, recreation) must keep passing, retargeted to the new tags.

## Approaches considered

The layout options were shown as mockups:
- **A, Profile card (chosen):** a face, three numbers at a glance, and everything noted in one card.
- **B, Time together first:** a slim header, with entries as the page and the notes behind an "About" tab. It hides what you noted.
- **C, Tidy cards:** today's order, carded. It's cleaner, but it is still a list.

For the About card, grouped lines were chosen over all-chips: long notes made big, hard-to-read chips.

How to build it, my call: rebuild the page's layout in `features/people` on new `core/ui` pieces, keeping the view model, data and dialogs. Restyling the old rows wouldn't remove the "+ Add" wall, and a new screen would throw away tested dialogs.

## Left to the builder

- The exact face colour set and how the initials are chosen. Suggested: the first letters of the first two words, uppercased; one letter for a single word.
- Spacing, card shape and type scale within `LatticeTheme` and `Spacing`.
- How the mood sheet is presented (a bottom sheet or a dialog).
- Tags for the new pieces.
