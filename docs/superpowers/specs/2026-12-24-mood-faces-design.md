# Drawn mood faces, with a choice of style (#132)

Mockup: `docs/superpowers/mockups/mood-faces.html` (open in a browser; light and dark, tap to select, tap a save moment to play it).

## Why

The five mood faces are emoji, so every phone's font draws them differently: Samsung's differ from Google's. They are the most-seen thing in the app (the composer, the week strip, the check-in's first question, the save moment), and they ignore the mood colours used everywhere else. Drawn faces look the same on every phone, carry the mood colour themselves and can move.

The owner wants to choose between styles, and to be able to swap in new ones later without touching the screens (2026-12-24).

## Goals

- Four styles: **Shapes** (the default), **Round**, **Line** and **Emoji** (as today).
- A page in Settings to pick one. A tap changes the faces everywhere at once.
- **A new style is one definition**, its name and an entry in the list. No screen changes.
- Warm and expressive at every size, from about 18 dp (the week strip) to 64 dp and up (the save moment).
- In the save moment, the smile opens as the face grows in.

## Non-goals

- Tracker emoji: they stay emoji (the owner's own labels).
- The mood colours themselves (`MoodColors`), Insights' calendar, the rows' mood bars and the week strip's rings.
- Exporting the choice: like the reminder settings, it stays on the phone and is not in the backup.
- Faces animating anywhere but the save moment.

## Anti-goals (a failure even if it works)

- Clinical: thin, even line icons. That is why Material Symbols' faces were rejected.
- A face that can't be told from its background (dark brown "awful" on dark, pale "great" on white).
- A screen that draws a face its own way, so a style change misses it.
- The app opening in one style and flicking to another.

## Approaches

1. **Several styles behind one shared face, chosen in Settings (chosen by the owner).** Costs a small page and a stored setting. Every style has to be checked in both themes and at every size.
2. **One drawn style, no setting.** Less to build and test, with the same shared face underneath. Trying another style would need a new build.
3. **Drawn faces as vector image files.** Easy to add, but a file can't take the theme's colours or open its mouth, so they are drawn in code instead.

## The design

### The shared face (core/ui)

- `MoodFace(face, size, modifier, progress = 1f)` draws one face in the current style. It is the only way a screen shows a face. It is decorative: it has no semantics of its own, and the caller's words name the mood.
- `MoodFaceStyle { SHAPES, ROUND, LINE, EMOJI }`, provided to the whole app as `LocalMoodFaceStyle` beside `LocalMoodColors`. The default is `SHAPES`.
- Each style is one definition: how to draw a face in a square of any size, given the theme's colours and `progress`, and whether it carries its own mood colour. The mockup's paths are the starting point.
- `progress` runs from 0 (a flat mouth) to 1 (the finished face). Emoji ignores it.
- `Face.emoji()` becomes private to the emoji style, so no screen can bypass the shared face.

### The styles

| Style | Body | Features |
|---|---|---|
| Shapes | awful: a frazzled burst; bad: drooping; meh: a rounded square; good: a circle; great: a scallop | shared with Round |
| Round | a circle in the mood colour | dark ink, light on "awful"; blush on good and great |
| Line | a circle with a light tint and a thick outline | drawn in the mood colour |
| Emoji | none | the phone's own emoji |

**Contrast, checked by tests in both themes:** the features are at least 3:1 on the body, and the edge (Line's outline) at least 3:1 on the background and on `surfaceVariant`. Shapes and Round therefore have an edge that is lighter in dark and darker in light. The body keeps the exact mood colour, so a face always matches its bar and calendar cell.

### Where faces show

| Place | Today | After |
|---|---|---|
| Composer, check-in, search's pickers (`MoodFaces`) | emoji on a grey disc; the composer's ringed in the mood colour | the face alone. A drawn style drops the disc and the coloured ring. A selected face keeps its ring and highlight, and the check-in still dims the others. Emoji keeps today's look. |
| Week strip | emoji inside the day's rings | the face inside the same rings |
| Save moment | a 64 sp emoji that grows in | a 64 dp face that grows in while its mouth opens |
| Entry header | emoji in a coloured ring | the face; the ring only for Emoji |
| Search chip | the chip's text is "🙁–🙂" | the faces, with "to" between two |
| A person's entries | emoji beside the date | the face beside the date |

- Touch targets, spoken names and test tags in `MoodFaces` stay as they are.
- The search chip is now read as words ("Remove Bad to Good"). Today its spoken label holds the emoji themselves.
- A person's row gains the mood's spoken name, which the emoji used to give.
- With reduced motion, the save moment shows the finished face at once.

### The setting

- Settings → "Your journal" gets a third row, **Mood faces**, whose subtitle is the current style's name.
- The page (`SubPageScaffold`) lists the styles as radio rows, each with its name and its five faces. A tap applies and saves at once; there is no Save button. Each row reads as its name and whether it is selected.
- Storage: `AppearanceSettings` in core/data (`moodFaces: Flow<MoodFaceStyle>`, `setMoodFaces`), implemented in `app` by its own DataStore, stored by name. An unknown or unreadable value means Shapes.
- `MoodFaceStyle` therefore lives in core/data beside `Face`; the drawing lives in core/ui.
- **No flick at start:** the style is read before `App()` first draws, during the wait that already opens the database.
- A failed save keeps the old style and says so in a snackbar.

## Tests

- Every style draws all five faces at 18, 40 and 64 dp without a blank result, and no two moods of a style look the same.
- The contrast rules above, for every style and face, in both themes.
- Picking a style changes a face already on screen. The choice survives a restart, and an unknown stored name gives Shapes.
- The save moment ends on the finished face, and starts there with reduced motion.
- Spoken names: the picker row, the search chip and a person's row.
- A check that no screen draws a mood emoji outside the emoji style.
- On the S10: each style in light and dark, the week strip, a save moment, and font scale 2.

## Size

One PR, about 25 files. It starts after #183 and #184 merge, because it touches the Settings home they also change.

## My calls (please check)

- **Emoji is a fourth option,** so there is a way back to today's look.
- **Existing installs switch to Shapes** on update, rather than staying on emoji until changed.
- **The grey disc and the composer's coloured ring go away** for the drawn styles, since the face carries the colour.
- **The search chip's dash becomes "to",** so it reads the same on screen and aloud.

## Left to the builder

- The exact curves and how they are simplified below about 24 dp (for example, no blush).
- The timing of the mouth, as long as it finishes with the grow-in.
- Where the drawing code splits into files.
