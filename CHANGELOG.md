# Changelog

All notable changes to Lattice (Android) are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versions correspond to `versionName` in `app/build.gradle.kts`.

---

## [Unreleased]

---

## [0.2.1] — 2026-12-16

Fixes and hardening after the first release: safer imports (Lattice backups and Daylio), a mood grid you can see under wallpaper colours, and steadier "Find details".

### Fixed
- **Leaving the Data screen during an import** no longer cancels it half-done: Back waits until the import is written and the app restarts (#28).
- **Daylio import:**
  - an error that isn't about the file (a missing Sleep tracker, say) keeps your activity choices instead of sending you back to the start;
  - a file that can't be read says so;
  - after the photos, progress shows "Adding entries…";
  - choosing "New tracker" for an activity that matches an existing toggle adds "(Daylio)" to its label instead of making a second tracker with the same name.
- **The mood grid's axes and border** show under dynamic (wallpaper) colour, where they could vanish into the grid (#91).
- **Find details:** leaving the entry just as suggestions arrive no longer replaces them with an error, and editing the entry drops the old suggestions before the new text shows.
- **The editor** can't take typing while it is saving (that text was silently dropped before).
- **Importing a Lattice backup:**
  - a file with the same tracker tag twice is refused with a clear message before "Replace everything?", not with a database error after it;
  - tags and handles typed in another case in a hand-edited file are lowercased so they match your text.

### Security
- **Imports are hardened against crafted files:**
  - a Daylio backup can bring at most 2 GB of photos, and only one journal file;
  - a Lattice backup can't hold ids large enough to break later saves;
  - zip entries are size-checked while they're read.
- **Dependency updates:** Guava (pinned past an advisory) and ML Kit GenAI 1.0 (the "Find details" model).

---

## [0.2.0] — 2026-12-15

The first published release. Lattice is a local-first journal: mood check-ins, free-text entries, people and trackers, all stored encrypted on the phone with no account and no network access. This release lists everything since the start of the project, headed by **journal search**, **photos**, **Daylio import**, **people memory**, **reminders** and on-device **Gemini Nano suggestions**.

### Added
- **Journal search** (#39): a 🔍 button on the timeline searches entry text (word prefixes and `"phrases"`, accents and case ignored), with matches highlighted in an excerpt. Filter chips for people (with, mentioned or either), mood range, place, kind and dates; `@name` in the search box adds a person. **More filters** adds tracker conditions (a day's total, e.g. "Coffee ≥ 2"), contexts and a live "Show N entries" count.
- **Photos on entries and check-ins**: picked photos are stripped of metadata, resized, and stored encrypted (AES-256-GCM) on the phone; a photo row in the editor, thumbnails on the timeline, a grid on the read view and a pinch-zoom viewer with no share action.
- **Daylio import** (Data → Import from Daylio): brings a Daylio backup's entries, moods, activities, notes and photos into the journal. Activities map to trackers, places or contexts (with "Set all to…"), sleep ranges go to the Sleep tracker, and attachments that aren't photos can be saved to a folder. A second import of the same backup is refused.
- **People memory**: categories (notes, likes, dislikes and your own) and labels (family, friend, work and your own) on each person, a Today digest of what's coming up, and snoozes.
- **Reminders**: a daily digest notification and a check-in reminder, each with its own time; details stay off the lock screen.
- **Suggestions (Gemini Nano)**: on supported phones, "Find details" on an entry suggests things worth remembering about the people in it, running entirely on the device. Off by default.
- **"Today so far"** on the check-in screen: the day's tracker totals, counting this check-in's taps.
- **Automatic backups** to a folder you choose, daily, keeping the newest 7; the Data screen says when they have stopped.

### Changed
- **Backups are zip files** carrying the photos; imports check the whole file and change nothing until it's ready.
- **Faster start-up**: the database opens with a raw key instead of deriving one on every connection (about 0.6 s each before).
- **Screens share one look**: every sub-page, confirmation and empty list uses the same frame.

### Fixed
- **Unsaved entries and check-ins survive Android closing the app** in the background, and a save that was interrupted is never saved twice.
- **A lost or mismatched database key** shows a recovery screen ("Try again" or a confirmed "Start fresh" that keeps the old files) instead of crashing.
- **Search screen polish** (#68, #70): results never show rows from a previous filter, a long paste is cut instead of refused, TalkBack reads chips and mood pickers properly, and a fast double tap can't close the wrong screen.

---

## [0.1.0]

A private build (versionCode 3) installed on one phone, never published; there is no record of the exact commit it came from. 0.2.0 installs over it and keeps its journal.

Phase 1, the base both builds share: the journal timeline, mood check-ins with trackers, free-text entries with `@mentions`, `~places` and `+contexts`, people, and an encrypted database (SQLCipher).
