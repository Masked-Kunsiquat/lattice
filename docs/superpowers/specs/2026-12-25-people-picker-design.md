# Picking people, contact modes and sorting

Status: approved by the owner in chat on 2026-12-25, after trying the first v0.4.0 test build on a real journal. Issue #199, milestone v0.4.0. Calls marked *(my call)* were proposed by the designer.

## Intent

On a real journal, marking who you were with is a struggle. The check-in shows 3 people, and "Someone else" opens a dialog that lists nobody until you type, so you have to remember who is in there (v0.3.0 listed everyone). Once people are marked, each one's name and three mode chips share a wrapping row, so every row breaks somewhere else. And the People list can't be sorted.

## The picker

- "Someone else" on the check-in opens a **full page**, not a dialog and not the People tab itself: a tap always selects, and the check-in waits underneath with its draft.
- It lists **everyone at once**, as the People list draws them (face, name over handle, last with), each with a checkbox. The search field, label chips and sort are the People list's own.
- People already marked start ticked. Several can be ticked or unticked. **Done** ("Done · 2 people") hands the choice back. Close and Back leave the check-in as it was *(my call, as More filters does)*.
- Someone kept keeps their contact mode. Someone new has none. Unticked people are unmarked.
- **Add person** is there too, filled in from the search text when nobody matches *(my call)*. The new person is ticked, and the search and label filter are cleared so they show. This replaces the old rule that a check-in never leads to a new person; nothing is written about contact until the check-in is saved.
- Archived people are left out, except those the check-in is already with (an edit), so none is dropped unseen.
- A mention is still never contact: only a tick here or a chip writes it.

## Contact modes

One line per marked person: their face, the name with the chosen mode's word under it, and three icon buttons (in person, call, messages) that line up from row to row. A second tap on the chosen one clears it, as today. Each is read as "{name}: {mode}", on or off.

## Sorting

- A sort button beside the search field offers **Recently seen** (the default, today's order), **Longest ago**, **A–Z** and **Z–A**.
- People never marked "with" go last in both date orders *(my call: a list of never-logged names would bury the people the order is for)*. Ties go by name. Names compare without case or accents.
- The choice is remembered on the phone with the other appearance settings (not in the backup), and the picker uses it. The check-in's 3 chips keep their own order (#64).

## Approaches considered

- **Chosen: a page in `features/people` on the People list's view model and rows.** The check-in gets the ids back through its back-stack entry, as search does with More filters; `App` wires the two.
- **The People tab in a selection mode:** one more state on a screen that already has search, Today and the archived fold, and a bottom bar that could drop the draft.
- **A bigger dialog or bottom sheet:** little room with the keyboard open, and a second copy of the rows.

## Out of scope

No schema or backup change. The order of the check-in's chips is #64.
