# Changelog

All notable changes to Lattice (Android) are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versions correspond to `versionName` in `app/build.gradle.kts`.

---

## [Unreleased]

### Added
- **Search by meaning** (#73). Search for "burned out at work", and entries that say it in other words come up as related entries, under the ones with your words. It works on every phone and never leaves it. Your older entries are read once in the background after the update. The app grows by about 55 MB for it.
- **HDR photos glow** (#370): opened full screen, on Android 14 or newer and a screen that can show it. Photos you already added on such a phone usually have it too.
- **People you link in the text are one tap away from "with"** (#421). They have their own rows under "Who were you with?": tap in person, call or messages, and both are said at once. On a saved entry, the same buttons are beside anyone who is only mentioned. Nobody is marked until you tap.
- **Nicknames** (#418). Add "Mom" on someone's page, and Lattice offers to link it as it does their name, in new entries and older ones, with or without the capital. Your entries keep the word you wrote. Backups made with this version can't be read by older ones.
- **Lattice finds people you haven't added yet** (#419). "Find people in old entries" also lists names that come up in your entries and belong to nobody. Add the person, or say it's another name for someone, and all their entries are ready to link. What isn't a person goes on a list you can change your mind about.
- **Select all or none** when you link older entries.
- **Tap a tab again to start over.** The journal goes back to today, the other tabs to the top, and People clears its search and label.

### Changed
- **Softer colors on phones before Android 12** (#323): the gold of the icon instead of bright orange. The "Check in" shortcut has it on every phone.

### Fixed
- **Restoring a backup no longer wears HDR photos down a little each time** (#370), on Android 17. Other photos were already kept as they are.
- **Lattice no longer starts with a dark screen in light mode** (#323).
- **Screen readers say what the add buttons for people and trackers do.** They had no name before.
- **You can see what you type with the phone held sideways** (#323). The keyboard and the Save button used to cover the field. Save comes back when you close the keyboard.

## [0.6.0] — 2026-12-29

**Lattice notices more in what you write.** It can link the names you type, find people in your older entries, and offer dates like birthdays for someone's page. Nothing is linked or saved until you tap it, and it all still happens on your phone.

> **Export a backup before you update**, as before any update.

### Added
- **Lattice has its own icon**: an L in a lattice. It also follows your wallpaper colors when your phone uses themed icons.
- **"Find details" finds dates too** (#59). Write "Mira's birthday is March 3rd" and Lattice offers to put it on Mira's page, with a reminder. This works on every phone, also without Gemini Nano, once **Suggest details** is on in Settings.
- **Names you type can become links** (#38). Write "Lunch with Mira" and tap **Link Mira?** to connect the entry to her, without typing `@`. This works on every phone, and nothing is linked without a tap.
- **Find people in old entries** (#48). In Settings, see who your older entries name without a link, tick the entries that mean them, and link those together. **Undo** puts the text back.

### Changed
- **"Find details" suggests your own sentences** (#154). Each suggestion is now a whole sentence from the entry, never a piece that could say the opposite of what you wrote (#23). On phones with the newest Gemini Nano, it also reads each sentence on its own, so it finds more lasting facts and picks fewer sentences about what just happened (#24).

### Fixed
- **Suggestions no longer go missing after you change an entry.** The search could stop without a word.
- **Suggestions start even when the phone can't say how much text on-device AI takes** (#289). Setting them up used to fail then.
- **Tapping Back several times quickly no longer leaves an empty screen** (#333). The later taps closed the journal behind it.
- **Restoring a backup no longer lowers the quality of ordinary photos** (#247). Each restore used to save every photo again, a little worse each time. Ultra HDR photos still are (#370).

---

## [0.5.0] — 2026-12-26

**Backups you can keep anywhere, and one page for everything you log.** Lock your backups with a password and they're safe in a cloud folder. Check-ins and entries are now the same thing.

> **Export a backup before you update**, as before any update. And keep your recovery code somewhere other than your phone: without it and the password, nobody can open an encrypted backup, Lattice included.

### Added
- **Encrypted backups:** choose a password and keep the recovery code. From then on the daily backup is locked, and either one opens it. Backups you made before stay readable by anyone who has the file; Lattice offers to delete the ones in your backup folder. It's optional, and a plain export stays available behind a warning.
- **Share a backup** straight to a cloud app or anywhere else, once it's encrypted.
- **Moving to a new phone:** with encryption on, Android's own backup and phone-to-phone transfer can bring an encrypted copy along, and Lattice asks for the password or recovery code on the new phone. A large journal can arrive without its photos, so keep a backup of your own too (see the guide). This hasn't been tried between two real phones yet, so look through your journal on the new one before you erase the old one.
- **Trackers and people on anything you write**, not only on a check-in.
- **Names in a check-in's text:** type `@` for suggestions, see how the text will show, and add someone new after saving.

### Changed
- **One page for everything you log.** Start with a face and everything shows; start with words and they come first. Every part is optional, a mood too: tap the chosen face again to clear it.
- **Five faces everywhere.** The mood grid in the editor is gone, and energy sits under the faces. Older entries keep their exact mood unless you pick another face.
- **"Check in with…"** on Today opens the whole page with that person already chosen.
- Search no longer asks for check-ins or entries, since everything is an entry now.
- **Dates and times read the same everywhere:** "Dec 4", with the weekday on entries and the year only when it isn't this one. Times follow your phone's 12 or 24-hour setting.
- **A person's page** shows names in its entries, like the timeline, instead of `@handles`. Words keep the same colors while you type as after you save.

### Fixed
- **Insights claims less by luck.** A mood often lasts for days, and so does a sick week or a visit, but every day counted as separate evidence. When your moods tend to last, days in a row now count for less, so some rows may move to "No clear difference". The same goes for the mood line on a person's page.
- **A damaged backup or Daylio file** with an impossible date (the year 900000, say) is refused before anything is replaced.
- **Labels and categories:** a quick double tap on Save no longer saves twice.
- **A photo picked for someone** could end up in a new entry instead, if you opened the check-in reminder while still choosing it. It now always goes where you asked for it.
- **Choosing a new backup folder** while a backup to the old one is still failing no longer switches automatic backup off.

---

## [0.4.0] — 2026-12-25

**A new look, and people have faces.** Every screen has been redesigned to match, mood faces are now drawn, and you can add a photo for each person.

> **Export a backup before you update.** This version changes how the journal is stored. Once you've opened your journal with it, an older version can't open it.

### Added
- **A photo for each person** (#128): pick one and fit the face to the circle. It shows on their page, in the People list and wherever their initials did. It is encrypted like every other photo, and included in backups.
- **Drawn mood faces** (#132) in four styles: Shapes, Round, Line and Emoji. Choose one in Settings → Mood faces.
- **Write from the timeline:** a box at the bottom saves a note without leaving the page, with a mood if you tap a face.
- **A short confirmation after you save** (#125), with one true line, such as a tracker you've logged several days running.
- **Edit a check-in fully** (#162): its trackers, people, energy, note, photos and time. A new check-in can have its date and time changed too.
- **Search in the People list** (#167), and **"Check in with…"** on a stay-in-touch reminder (#166).
- **Sort the People list** (#199): recently seen, longest ago, A–Z or Z–A. Lattice remembers your choice.
- **Pick a tracker's emoji from a grid** (#37).
- **Other files in a Daylio backup** can still be saved when that backup is already imported (#102).
- **Open-source licenses** in Settings (#134).
- **[A user guide](https://masked-kunsiquat.github.io/bowerbird/lattice/)** (#80).

### Changed
- **The timeline** has today at the bottom, a strip with the last seven days' moods on top, and names instead of `@handles`.
- **The check-in** asks one question, then shows everything else on one calm page. "Someone else" lists everyone, so you can tick several people at once or add someone new (#199).
- **Redesigned to match:** the person page, reading and writing an entry, Today, the People list, Settings, the tracker board, labels and categories (now one screen), and backup and restore.
- **An entry shows its energy** (#145). It was saved before, but never shown.
- **Searching for a person's name** finds the entries that mention their `@handle` (#143).

### Fixed
- **Automatic backup** (#187):
  - a damaged settings file no longer crashes Lattice at start; it asks you to choose the backup folder again;
  - a finished backup is no longer deleted when it can't be put in place;
  - storage apps that are fussy about how a file is opened no longer make it drop the folder.
- **Dialogs on a person's page** wait while they save, and close properly if you turn the phone (#139, #141).
- **Pasting a very long text** into the editor and then leaving the app can no longer crash it (#147).

### Upgrading
- Installs over 0.3.x and keeps your journal. The database moves to schema 3, one way only.
- Backups are now format 2. Backups from older versions still restore. Older versions can't read new ones.

---

## [0.3.0] — 2026-12-18

**Insights:** what tends to go with better or worse days, worked out on the phone from your own entries. There are also real icons across the app, and a mood grid whose corners have names.

### Added
- **The Insights tab** (#58): pick a span (90 days, a year, all time) and Mood or Energy.
  - **"Tends to go with better / worse mood" rows** for trackers, such as "about +0.6 of a face (likely +0.3 to +0.9)", with a range bar and the day counts behind each row. A row appears only when the difference holds up under a statistical test across all the rows. Everything else is folded into "No clear difference" and "Not enough days yet".
  - **"By day of the week"**, a mood calendar for the year, and a trend chart (weeks or months, with the typical range).
  - **Tap a tracker row** to open search on the days behind it.
  - A note explains how to read the rows: "tends to go with" describes days that happen together, and says nothing about why.
- **"Days with them"** on a person's page: whether days you marked being with them tend to go with better or worse mood. Only an explicit "with" counts, never a mention.
- **The mood grid names its corners:** Tense, Excited, Down, Relaxed. These replace the axis caption, and TalkBack reads the mood you set (#108).

### Changed
- **Real icons** (Material Symbols, Rounded) replace the text and glyph controls: Back, close, more, search, edit, add, fold and move arrows, and the tab bar. Each has a spoken label, and the archived folds say whether they are open. Emoji stay for trackers and moods (#123).
- **Search by a value tracker** (Sleep, say) counts only real values: a bare `#sleep` is never an hour, so "Sleep at least 7" and Insights' Sleep rows agree on which days count (#124).
- **Screen text** lives in string resources, so it can be reviewed in one place and translated later (#7, #110).

### Fixed
- **A tiny difference that holds up** shows two decimals ("+0.04") instead of reading as "+0.0" (#126).
- **Import errors** wrapped inside another error now show their real message: no double period on the Data screen, and the Daylio import recognizes a problem with the file (#116, #118).

### Upgrading
- Installs over 0.2.x and keeps the journal; the database schema is unchanged.

---

## [0.2.1] — 2026-12-16

Fixes and hardening after the first release: safer imports (Lattice backups and Daylio), a mood grid you can see under wallpaper colors, and steadier "Find details".

### Fixed
- **Leaving the Data screen during an import** no longer cancels it half-done: Back waits until the import is written and the app restarts (#28).
- **Daylio import:**
  - an error that isn't about the file (a missing Sleep tracker, say) keeps your activity choices instead of sending you back to the start;
  - a file that can't be read says so;
  - after the photos, progress shows "Adding entries…";
  - choosing "New tracker" for an activity that matches an existing toggle adds "(Daylio)" to its label instead of making a second tracker with the same name.
- **The mood grid's axes and border** show under dynamic (wallpaper) color, where they could vanish into the grid (#91).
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
