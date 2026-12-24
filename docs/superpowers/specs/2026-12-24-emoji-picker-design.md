# An emoji picker for trackers (#37)

## Why

A tracker's emoji is typed into a text field: you switch the keyboard to emoji yourself, and nothing stops letters or several emoji. The owner approved this shape on 2026-12-24.

## What it does

- In the tracker sheet, the emoji is a button showing the emoji. A tap opens **"Choose an emoji"** in a sheet of its own: recently used first, then every emoji by category. A tap on one sets it and returns to the tracker sheet. Close, or Back, changes nothing.
- Press and hold an emoji for its skin tones, where it has them.
- Where there is no picker (JVM and iOS), today's text field stays.
- Bundled from #186, as it is the same sheet: **the sheet works at large text sizes.** The emoji box grows with the text instead of clipping, and the three kind buttons stay readable at 2× on a 360 dp phone.

## Not included

- Searching emoji: the AndroidX picker has none (checked in version 1.7.0). Categories only.
- Checking or changing emoji already saved, text ones included. They stay as they are until changed.
- Any other place that uses emoji.

## A failure even if it works

- Any network permission or access, or emoji fonts being downloaded.
- White text on a white picker, or a crash when it opens.
- Scrolling the emoji list dragging the sheet closed.

## Approaches

1. **AndroidX's `emoji2-emojipicker` (chosen).** Google keeps its emoji list current; it hides emoji the phone can't draw. It is an Android View, so it needs a wrapper and a theme.
2. **Our own grid.** It would match the app exactly and could have search, but we would maintain the emoji list, names and skin tones ourselves.
3. **Keep the text field, but refuse anything except one emoji.** Smallest, but you still have to find the emoji keyboard.

## Facts about the library (checked 2026-12-24, version 1.7.0)

- No permissions in its manifest and no network classes in its code. It keeps recent emoji and skin tones in the app's own SharedPreferences, which Lattice already excludes from Android backup.
- It reads `?attr/colorAccent`, an AppCompat attribute, while `Theme.Lattice` is a platform theme that is always dark. It therefore has to be created in an AppCompat theme that is light or dark to match the app.
- It brings in AppCompat, RecyclerView and Guava. Release builds are not shrunk (`isMinifyEnabled = false`), so all of it adds to the APK. The PR states the size before and after.
