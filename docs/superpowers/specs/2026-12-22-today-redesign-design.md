# Today screen redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/today-redesign.html`: open it in a browser). Milestone v0.4.0, part of #129. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

Today (People → Today, or a tap on the daily digest notification) lists the reminders due now: dates with a heads-up (birthdays, anniversaries, the owner's own labels) and stay-in-touch reminders. It was built before the v0.4.0 redesign. Each item is the notification's single line ("🎂 Ana K.'s birthday in 3 days · turns 30 · ideas: book, scarf") over two bare text buttons, so it reads as a log, not as things to act on.

The goals:
- Each reminder reads as a card about a person, built from the same pieces as the person page and the people list.
- A stay-in-touch reminder can be **done** from where it's shown. Today it clears only when a check-in marks that person "with", which means leaving, opening the check-in, finding them and marking them. The new "Check in with …" button opens the check-in with them already marked (owner's choice).

## Goals

The mockup shows it, with two states: things due, and nothing due with some snoozed.

1. **Sub-page:** `SubPageScaffold` titled "Today", Back as today (tag `today-back`), the snackbar for a failed snooze or unsnooze as today.
2. **One card per due item,** in plan order (`TodayPlan.items`, as today):
   - A `SectionCard` (no title) with `onClick` opening the person, as a tap on the row does today. Inside: the person's `InitialsFace` (seed = person id, about 40 dp) beside the text.
   - **Date item:**
     - Headline: "{name}'s {label}", with 🎂 before it for a birthday (`DateMath.isBirthday`). The label is cased by `DigestText.labelInLine` ("Ana K.'s birthday", "Sam's Diwali"), made public for this (a visibility change only, so the card and the notification can't drift apart) *(my call)*.
     - When line, muted: "Today", "In N days" (a plural), or "On {Dec 20}" for a date already past within the window (`daysUntil < 0`). After it, " · turns N" for a birthday with a year, or " · N years" for another date with a year.
     - Gift ideas, when there are any: "Gift ideas: {a, b}".
   - **Stay-in-touch item:**
     - Headline: "Stay in touch with {name}".
     - Detail line, muted: "Every week" or "Every N weeks", then " · last with {Nov 28}", or " · no check-ins with them yet" when there's no last date *(my call: the notification leaves it out)*.
     - The opener, when one is set, in quotes on its own line.
     - **"Check in with {name}"**: a tonal button (`FilledTonalButton`) above the snooze actions (see Check in with below).
   - **Snooze actions,** as today: a muted "Snooze:" label, then text buttons "Tomorrow" (1 day) and "1 week" (7 days). Tags `snooze-1-{key}` and `snooze-7-{key}` kept.
   - **Wording:** the screen words these lines from the item's fields through compose resources *(my call)*. `DigestText.line` stays as it is for the notification, which keeps its single line. Emoji are added in code, never at the start of a string resource (`LatticeIconsTest.noControlIsAGlyph`). Dates use the person page's `formatShortDate(date, today)` (the year only when it isn't this year) *(my call)*, so `TodayContent` gains a `today: LocalDate` parameter, from the view model's clock; the existing test expecting "until Dec 11, 2026" is retargeted.
3. **Nothing due:** `EmptyState` "Nothing today." (tag `today-empty`), with the Snoozed fold under it when anything is snoozed.
4. **Snoozed fold** *(my call)*: core/ui `FoldButton` "Snoozed (N)" (a plural; tag `today-snoozed`), closed by default, after the due cards. It opens to one compact row per snoozed item: the face (smaller), the headline, a muted "Until {date}" line, and an "Unsnooze" text button (tag `unsnooze-{key}`). A tap on the row opens the person. Its open state is kept with `rememberSaveable`.
5. **Re-planned on resume,** as today (`refreshDay()`), so the list is right after midnight.

## Check in with

On stay-in-touch cards only. Birthdays and other dates clear on their own once the day passes.

- **What it does:** opens the check-in with that person already marked "with" (mode unset). The check-in starts with its mood question as always; once a face is picked, the person's chip is shown selected in the people row (a marked person always shows there, even outside the 3 recent ones) and can be unmarked. Nothing is written until the owner saves, so "a mention is never contact" and "only an explicit 'with' writes contact" both hold: the save is the explicit act.
- **After saving,** the check-in closes back to Today (the normal pop), where the reminder has cleared because the plan is re-read. The save moment shows as it does for any new check-in.
- **Route:** `CheckInDestination` gains `withPerson: Long? = null` beside `face`, and `navigateToCheckIn` passes it through. `CheckInViewModel` seeds a **fresh** form's `with` with `{withPerson: null mode}`. A restored draft (`checkin_draft`) or save marker wins, as the composer's face already does. A person who doesn't exist or is archived by save time is dropped by the save's existing live-people filter.
- **The seed is taken once** *(my call)*: a flag in the `SavedStateHandle` (as the editor's `EDITOR_SEEDED_KEY`), so unmarking the person, leaving the form empty and then a background kill doesn't bring the mark back.
- **The seeded mark isn't the owner's input** *(my call)*. `CheckInUiState.hasExtras()` counts a marked person, so as written a check-in opened from Today would ask "Discard this check-in?" on Close or Back, even before a face, where the chip isn't on screen. Instead, `with` holding exactly the seed (that person, no mode) doesn't count as extras; any change to it (a mode, another person, unmarking and re-marking counts as the same state) is judged as usual. So Close from the first step just closes, as in the mockup, like a face-only check-in does today.
- **Wiring:** features/people can't depend on features/journal. `TodayScreen` gains an `onCheckIn: (personId: Long) -> Unit` parameter; `peopleGraph` takes it from `App`, which navigates to `CheckInDestination(withPerson = id)`, the way the person page's `onSearch` is wired.
- TalkBack reads it as its text, a button.

## Inventory: what the screen does today, and where each goes

| Today | In the redesign |
|---|---|
| `SubPageScaffold` "Today", Back (`today-back`) | Kept |
| Re-plan on resume (`refreshDay`) | Kept |
| Due items in plan order, each a `DigestText.line` (`today-row-{key}`), tap opens the person (`today-open-{key}`) | Cards worded from fields; tap on the card opens the person (keep both tags on the card) |
| "Tomorrow" / "1 week" snooze (`snooze-1-{key}`, `snooze-7-{key}`) | Kept, after a "Snooze:" label |
| Snackbar for a failed snooze or unsnooze | Kept |
| "Nothing today." (`today-empty`) | Kept |
| "Snoozed" heading (`today-snoozed`), rows with "until {date}" and "Unsnooze" (`unsnooze-{key}`), tap opens the person | A closed fold "Snoozed (N)" with compact rows; same actions and tags |
| Entry points: People's Today button, the digest notification (`OPEN_TODAY`) | Unchanged |
| Nothing shown while the first plan loads (null plan) | Kept |

New: the faces, the split wording, "Check in with …".

## Non-goals and anti-goals

- **No changes to the planner, snoozing or the notification:** `ReminderPlanner`, `TodayPlan`, `DigestText`'s output and the digest worker stay as they are (only `labelInLine` becomes public). No data changes.
- **No editing reminders here:** the person page owns dates, gifts and stay-in-touch settings. A tap opens the person.
- **No "Check in with" on date items,** and no other quick actions (calling, messaging: Lattice has no network or contacts access).
- **Anti-goal:** the button must never write anything by itself. It only opens the check-in.
- **Copy rule kept:** no "causes" or "makes you".

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `SectionCard(onClick)`, `InitialsFace`, `FoldButton`, `EmptyState`, `Spacing`; no literal colours.
- **Screen text in compose resources;** every count is a `<plurals>` ("In N days", "Every N weeks", "N years", "Snoozed (N)").
- **Tests:** today's `TodayContent` tests keep passing, retargeted where needed. New tests cover:
  - a date card's wording: birthday with and without a year, another label with a year, today, in N days, past within the window, gift ideas shown only when present;
  - a stay-in-touch card's wording, with and without a last date and an opener;
  - the Check in button on stay-in-touch cards only, calling `onCheckIn(personId)`;
  - the Snoozed fold closed by default, its count, opening it, Unsnooze;
  - "Nothing today." with the fold under it;
  - `CheckInViewModel`: `withPerson` marks a fresh form; a restored draft wins; the seed is taken once; a person archived before saving is left out.
  - `CheckInContentTest`: Close with only the seeded mark (with or without a face) closes without asking; with a mode added or another person marked, it asks.
- **Build order:** this depends on #159's check-in (merged). It's one PR: Today, the route parameter, and the check-in seed.

## Approaches considered

- **Chosen: rework `TodayScreen` in place,** keeping `TodayViewModel` and `TodayActions` as they are, plus the route parameter on the check-in.
- **Keep the single `DigestText` line on the cards:** least work, but the line mixes headline and details, and it's English built in core/data, not in compose resources. Rejected.
- **A "Done" button that marks contact directly:** quicker, but it would write contact without a check-in, breaking the rule that only an explicit "with" in a check-in writes contact, and it would leave no mood behind. Rejected.

## Left to the builder

- Sizes within `Spacing`; the snoozed rows' face size.
- Whether "Check in with …" sits above or beside the snooze actions (the mockup puts it above).
- Tags for new pieces (keep the old tags listed above); the check-in button `today-checkin-{key}` is a suggestion.
