# Real icons for the app's own controls (#123)

Status: approved (short design). Milestone v0.3.0.

## Intent

The app draws its own controls as text or emoji: the 📓 👥 📊 ⚙️ tabs, 🔍, ✍️, "Back", ×, ⋮, ‹ ›, › ⌄, ℹ️ and a typed "+". They render differently on every phone's emoji font, sit off the text baseline, and don't match Material 3. Replace them with real vector icons. The owner decided "Back" becomes an ← arrow, and picked the Rounded style.

## Goals

- **The icon files:** Material Symbols **Rounded**, weight 400, 24 px, as Android XML vector drawables in `core/ui/src/commonMain/composeResources/drawable/`, copied from Google's `material-design-icons` repository (`symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml`, plus `_fill1_24px` for the filled versions).
- **Making them usable:** each file is normalised for Compose:
  - `android:fillColor` is set to `#000000` (a colour reference crashes with "Invalid color value");
  - the `android:tint="?attr/…"` attribute is removed (Compose ignores tint; colour comes from `Icon`'s `tint`).
  
  `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable <name>[:fill]…` fetches and normalises them, so adding an icon later is one command. The Apache 2.0 notice and licence text sit beside them.
- **The code:** a `LatticeIcons` object in `core/ui` (core/ui's `Res` is internal) exposes each icon as a `@Composable` `Painter`. Buttons use `Icon` inside `IconButton`.
- **The swaps:**
  - **Sub-pages:** `SubPageScaffold`'s "Back" text button becomes an ← (`arrow_back`) icon button, read aloud as "Back".
  - **Tabs:** Journal `book_2`, People `group`, Insights `bar_chart` (like the 📊 it replaces), Settings `settings`. The selected tab uses the filled version.
  - **Timeline:** 🔍 becomes `search`, and ✍️ on Write becomes `edit`.
  - **Close and remove:** × and ✕ become `close`, on the search chips, More filters, the suggestion card and `PhotoRow`.
  - **Person page:** ⋮ becomes `more_vert`.
  - **Insights:** the year arrows become `chevron_left` and `chevron_right`; the fold chevrons become `chevron_right` and `expand_more`; ℹ️ becomes `info`.
  - **Add buttons:** "+ Filter" and every "+ Add…" text button show an `add` icon before the text, and the "+ " leaves the strings.
- **Accessibility:**
  - an icon-only button has a spoken label (a string resource);
  - an icon beside text that already says it is decorative (`contentDescription = null`).

## Non-goals

- **Staying emoji:** trackers and the mood faces (`MoodFaces`) are content.
- **Not adding:** no `material-icons-extended` and no icon font.
- **Local only:** no downloadable fonts and no network at runtime. `tools/fetch_icons.py` is a development tool.
- **The photo "+" box** in the picker stays as it is (a drawn plus inside a tile).

## Constraints

- **Rules:** CLAUDE.md's UI rule ("Icons are text or emoji… there is no Material icon dependency") is rewritten for `LatticeIcons`.
- **Tests:** every test that found a control by its glyph text finds it by content description or tag instead.
- **Size:** the PR stays well under 100 files.
