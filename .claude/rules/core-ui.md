---
paths:
  - "core/ui/**"
---

# core/ui: the shared components

The rules for using these (sub-pages, confirmations, colors, icons, text) are in the root `CLAUDE.md`, under UI.

## Theme
- `LatticeTheme`: one accent, dark-first, dynamic color on Android 12+. `theme/Spacing`; `theme/TokenColors` (`tokenColor(kind)`, also what the entry form colors words with as they are typed).
- `theme/StatusColors` (#168): fixed good, working and attention tones as `LocalStatusColors`, never from the color scheme; problem is `colorScheme.error`. `StatusColorsTest` holds 4.5:1 on `surface` and `surfaceContainerLow`, and ΔE ≥ 20 between the four.
- `theme/MoodColors` (`LocalMoodColors`): every pair at least 8 L* apart (`MoodColorsTest`).

## Mood faces (#132)
- `MoodFace(face, size, progress)` is the only way to show a mood face. It draws in the current `MoodFaceStyle`, which `LatticeTheme(moodFaces)` provides as `LocalMoodFaceStyle`.
- A style is one `MoodFaceArt` (`Draw`, `carriesColor`), one `MoodFaceStyle` entry and one name in settings. No screen changes.
- Drawn in a 100-unit square on a `Canvas`, with colors from `theme/MoodFaceColors` (`MoodFaceColorsTest` holds 3:1); the body is always `LocalMoodColors.of(face)`.
- Emoji is the only style, and the only place, where a mood emoji may appear (`NoLooseMoodEmojiTest`); it is sized in dp.
- The face is decorative: the caller names the mood.

## People
- `PersonFace` (#128): a person's photo in a circle, or their initials (`InitialsFace`, drawn only here) while it loads, when none is set and when it can't be opened; never an error text. Decorative, so a screen that makes it a control describes it on a parent. Sizes up to 64 dp use the thumbnail.
- `LocalPersonPhotos` is the one app-wide map of every person's photo, from `ProvidePersonPhotos` in `App()`; empty until read, and if it can't be.
- `personMatches` is `peopleMatching`'s test, shared with the people list: a prefix of the handle or of a word of the name.

## Cards, rows and lists
- `SectionCard`: an outlined card with a heading and an optional "+" with a menu slot, or any `trailing` control. `GroupedCard` (#170: `CardTop(title, hint)`, `Modifier.cardPart(CardEdge)` rows, `CardBottom()`) is lazy items that read as one.
- `FoldButton` and `FoldedSection` read as "Expanded" or "Collapsed".
- `TagChip`: a small non-clickable pill for a row's trackers and people. `StatTile`: a value over a caption, one clickable item.
- `Reorder` (#170), one section of a `LazyColumn`: `ReorderState<K>` holds the dragged key, its offset and the live `order`. `Modifier.reorderHandle(state, key, keys, onMove)` reports one `ReorderMove(key, from, to)` on release, none when it ended where it started. `reorderItem` lifts the dragged row and animates the rest (still under reduced motion). A drag held near an edge auto-scrolls, asking for frames only then.

## Trackers
- `TrackerTile`: one tracker ("emoji label" over a detail), read as a selected button, with an optional long-press reset. With `onClick = null` it is a picture of one (the board's preview), not a button.
- `TrackerTileText` (#169), shared by the check-in and the board: `TRACKERS_SHOWN` (7, the tiles before "N more"), `trackerTileLabel` (a value tile shows "7.5 h") and `trackerTileDetail` ("Added today", "2 today", "Today").

## Status and saving
- `StatusLine`: the state of something (a setup, a backup, a permission), as an icon per `StatusKind` (Good, Working, Attention, Problem) and words in its color. The icon is decorative and the line does not merge itself, so inside a clickable row it reads as part of the row. Form errors stay plain `error` text.
- `StatusCard`: a status line on its own card, with an optional action, for a state above a page's cards.
- `FormHeader`: a Close text button and a trailing slot. `PinnedSaveBar`: an optional error line over a full-width Save.
- `SaveMoment` and `MomentOfferCard`: the short confirmation after a new entry.

## Photos (`photos/`)
- A screen asks for photos with `rememberPhotoPicks(onPicked)`: `pick` many, `pickOne` one, null without a picker. It gets only what it asked for itself: each screen has an owner key, saved with it, and the process-wide `PickedPhotoInbox` keeps results by that key (#194: a check-in opened over the picker used to get a person's photo).
- `ZoomablePhoto`: pinch to `MAX_ZOOM` 5, pan held by `panLimit`.
- The crop: `CropState` keeps zoom and position as fractions of the photo, so a rotation keeps the crop. `crop` is the `SquareCrop` the round window shows, `placement` is how it is drawn. `CropPhoto` has zoom and move as TalkBack actions.
- `PhotoImage`: Coil with a decrypting fetcher and a memory cache only (`photos.md`).

## Text and platform
- `text/Dates.kt` (#208) is the one way to show a date or a time: `formatShortDate` ("Dec 4"), `formatWeekdayDate` ("Fri, Dec 4", an entry's day), `formatMonthDay` (a yearly day), `dayLabel`, `monthTitle`; a year shows only outside today's. `timeText` follows the phone's 12 or 24-hour clock (`LocalUses24HourClock`, provided by `App` from `systemUses24HourClock()` and read again on resume), and so do the time pickers (`rememberClockTimePickerState`, never `rememberTimePickerState`). A view model's message with a time uses `UiText.DateTime`.
- `loggedWhen` (`text/DayPart`): "Saturday evening"; 00–05 is that day's early morning, never its night.
- `tokenText`: the token colors and search marks of a rendered text, for the timeline row and the read view.
- `platform/`: `NotificationAccess`, `reducedMotion`, `PrivateScreen` (no screenshots while it is composed), `rememberSecretCopy` (a copy Android's preview hides).
