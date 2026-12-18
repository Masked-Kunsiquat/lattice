# Save Moment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** After a new check-in or entry is saved, show a short full-screen moment built from it (face or photo, "Logged · Tuesday evening", one true line, and a one-time reminder offer), then close the form as now.

**Architecture:** The data layer adds one read transaction, `JournalRepository.momentLine`, and a once-only flag in `ReminderSettings`. core/ui gets `SaveMoment` (Compose, no dependency), a `reducedMotion()` platform hook and `NotificationAccess` (moved from settings). Each form's view model builds a `MomentUi` after a confirmed save of a new entry. The screen shows `SaveMoment` over the form and closes when it ends.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (animation APIs only), Room KMP, DataStore (`ReminderStore`), Koin.

**Spec:** `docs/superpowers/specs/2026-12-17-save-moment-design.md` (issue #125)

## Global Constraints

- No new dependency (no Lottie). Compose draws it.
- Never a debt: missed days are never shown, and a run is mentioned only while it's going. No points, badges or streak counters. No judgement of the mood.
- Copy never says "causes" or "makes you". Counts use `<plurals>`.
- The clock is `AppClock` only. Repositories return `DataResult` and rethrow `CancellationException`.
- The save-marker logic (`editor_saving`, `checkin_saving`) is unchanged; the moment comes after a confirmed save.
- Colours come from `LocalMoodColors` and `MaterialTheme`, and spacing from `Spacing`. Strings live in `composeResources`. Icons come from `LatticeIcons`. Faces stay emoji.

## Rulings made in this plan (for the owner to check)

1. **The moment plays only for a new check-in or entry**, never after editing an old one. An edit isn't logging, and "First entry in N days" would be false there.
2. **Gap:** the days between this entry's `local_date` and the newest *other* entry dated on or before it. It must be 3 or more. The very first entry has no gap, so it falls through to the week count.
3. **Run:** for each tracker *tapped* in this check-in (tap events, not text tokens), count the consecutive days ending on this entry's date that have any event for it. Only 3 or more counts. The longest run wins; a tie goes to the tracker's board order. Entries never have taps, so they never show a run.
4. **Week:** entries of this entry's kind from Monday of *this entry's* week to its date, itself included.
5. **When:** "Logged · Tuesday evening". The weekday is named when the entry's date is within the last 6 days, otherwise a short date ("Dec 4 evening"). Day parts: morning 05:00–11:59, afternoon 12:00–16:59, evening 17:00–21:59, night 22:00–04:59.
6. **The offer:** while it's up, a tap outside the buttons does nothing and Back counts as Not now. Both answers set the once-only flag. Remind me sets the check-in minute to this entry's local time rounded to the nearest 5 minutes (23:58 becomes 23:55, never 24:00), turns the reminder on, then asks for notification access. A denial leaves the reminder on, as on the Reminders screen, which shows its notifications-off banner.
7. **Timing:** the face scales in over 350 ms (overshoot 1.1), the ring fills over 700 ms, and the moment closes at 1,200 ms. With reduced motion, the same card shows still and closes at 1,200 ms.
8. **The line read is capped at 300 ms**, so a slow read never delays the moment. Past the cap, or on failure, the moment shows without a line.

## Review Focus

- Saving an *edit* of an old entry: no moment, and the form closes as before.
- Process death during the moment: the restored form closes as saved, via `findSaved` as now, with no second moment.
- A backdated new entry (two weeks ago): the week count is for *its* week, the gap is measured before *it*, and "Logged · Dec 4 evening".
- A double tap on Save, or a tap on the moment while it is still growing in: it closes once and `onDone`/`onSaved` run once.
- Rotating during the moment, or during the offer: the moment stays and the offer doesn't reset (`MomentUi` sits in the view model's state, not in `remember`).

---

### Task 1: The line (core/data)

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/JournalDao.kt` (three queries)
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/repository/MomentLine.kt`
- Modify: `core/data/.../repository/JournalRepository.kt` (`momentLine`)
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/repository/MomentLineTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  sealed interface MomentLine {
      data class WelcomeBack(val days: Int) : MomentLine
      data class Running(val emoji: String, val label: String, val days: Int) : MomentLine
      data class ThisWeek(val kind: EntryKind, val count: Int) : MomentLine
  }
  suspend fun JournalRepository.momentLine(entryId: Long): DataResult<MomentLine?>  // null: the entry is gone
  ```
- DAO, read in one `db.useReaderConnection`/read transaction: `previousDate(entryId, localDate): String?` (the newest other entry with `local_date <= ?`); `trackerDates(trackerId, upTo): List<String>` (distinct `local_date` of events joined to entries, descending); `countKindBetween(kind, from, to): Int`.

- [ ] **Step 1: Write the failing tests** (`inMemoryLatticeDatabase()`, `FixedAppClock`, `RepoFixture`):
  - `aGapOfThreeDaysWelcomesBack`: entries on Dec 1 and Dec 4 → `WelcomeBack(3)`.
  - `aGapOfTwoDaysFallsThrough`: Dec 2 and Dec 4 → `ThisWeek(CHECKIN, n)`.
  - `theFirstEntryCountsTheWeek`: one check-in → `ThisWeek(CHECKIN, 1)`.
  - `aTappedTrackerOnThreeDaysRuns`: taps of the seeded `sleep` tracker on Dec 2, 3 and 4 (the Dec 4 check-in tapped it) → `Running("😴", "Sleep", 3)`.
  - `aRunMustIncludeThisEntry`: a tracker on Dec 1–3 but not tapped in the Dec 4 check-in → no `Running`.
  - `theLongestRunWins` (2 tapped trackers, runs 3 and 4 → 4).
  - `aGapBeatsARun` (order 1 before 2).
  - `theWeekStartsMonday`: entries Sun Dec 13 and Mon Dec 14, saved on Wed Dec 16 → `ThisWeek(…, 2)` counts only Monday on.
  - `entriesCountEntries`: a mix of 2 check-ins and 1 entry; the entry's line → `ThisWeek(ENTRY, 1)`.
  - `aBackdatedEntryUsesItsOwnWeek`.
- [ ] **Step 2:** Run `./gradlew :core:data:jvmTest --max-workers=2 --continue`. Expected: compile failure on `momentLine`.
- [ ] **Step 3:** Implement the DAO queries and `momentLine` (one read transaction; the rule order as in Ruling 2–4; dates parsed as `LocalDate`).
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(data): the save moment's one true line (#125)`.

### Task 2: The once-only offer flag and notification access in core/ui

**Files:**
- Modify: `core/data/.../settings/ReminderSettings.kt`, `core/data/src/jvmMain/.../testing/InMemorySettings.kt`, `app/src/main/kotlin/com/lattice/reminders/ReminderStore.kt`, `features/settings/src/jvmTest/.../RemindersViewModelTest.kt` (`FlakySettings`)
- Move: `features/settings/.../NotificationAccess.kt` → `core/ui/src/commonMain/kotlin/com/lattice/core/ui/platform/NotificationAccess.kt` (same names; update imports in settings, `app` and `shared`)
- Test: `app/src/test/kotlin/com/lattice/reminders/ReminderStoreTest.kt`

**Interfaces:**
- Produces: `ReminderSettings.checkInOffered: Flow<Boolean>` and `suspend fun markCheckInOffered()`. The DataStore key is `check_in_offered`. Marking does not reschedule.
- Produces: `com.lattice.core.ui.platform.NotificationAccess` and `AlwaysGrantedNotifications`.

- [ ] **Step 1:** Write the failing test `ReminderStoreTest.theOfferIsMarkedOnce`: false by default, true after `markCheckInOffered`, and it survives a new store on the same file.
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest --max-workers=2`. Expected: compile failure.
- [ ] **Step 3:** Implement the flag in all three implementations, and move `NotificationAccess`.
- [ ] **Step 4:** Run `./gradlew :app:testDebugUnitTest :features:settings:jvmTest :shared:compileCommonMainKotlinMetadata --max-workers=2 --continue`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(reminders): a once-only check-in reminder offer flag; NotificationAccess moves to core/ui (#125)`.

### Task 3: `SaveMoment` (core/ui)

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/SaveMoment.kt`
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/platform/ReducedMotion.kt` (`@Composable expect fun reducedMotion(): Boolean`), plus actuals: Android `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`; JVM `false`; iOS `UIAccessibilityIsReduceMotionEnabled()`
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/DayPart.kt` (`@Composable fun loggedWhen(at: LocalDateTime, today: LocalDate): String`)
- Modify: `core/ui/src/commonMain/composeResources/values/strings.xml`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/SaveMomentTest.kt`, `.../text/DayPartTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class MomentUi(val face: Face?, val photo: String?, val at: LocalDateTime, val line: MomentLine?, val offer: Boolean)
  @Composable fun SaveMoment(moment: MomentUi, today: LocalDate, onFinished: () -> Unit, onRemindMe: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier)
  ```
  `photo` is a stored file name shown with `PhotoImage`. With neither a face nor a photo, it shows 📓. `onFinished` runs exactly once: on the timer, a tap or Back, and never on its own while `offer` is true. Both offer buttons also end it.
- Strings: `moment_logged` "Logged · %1$s"; `moment_welcome_back` (plural) "First entry in %1$d days. Welcome back"; `moment_running` (plural) "%1$s %2$s logged %3$d days running"; `moment_checkins_week` and `moment_entries_week` (plurals) "%1$d check-in(s) this week" and "%1$d entry/entries this week"; `moment_offer` "Want a nudge around this time tomorrow?"; `moment_remind_me` "Remind me"; `moment_not_now` "Not now"; `day_morning` / `day_afternoon` / `day_evening` / `day_night`; `day_part` "%1$s %2$s" (weekday or date, then part).
- Tags: `save-moment`, `moment-remind-me`, `moment-not-now`.

- [ ] **Step 1: Write the failing tests:**
  - `DayPartTest`: 05:00 morning, 11:59 morning, 12:00 afternoon, 17:00 evening, 22:00 night, 04:59 night. A date 6 days back gives a weekday name; 7 days back gives "Dec 4".
  - `itReadsAsOneAnnouncement`: the `save-moment` node's merged `contentDescription` is "Logged, Tuesday evening. 3 check-ins this week."
  - `itFinishesOnItsOwn`: `mainClock.advanceTimeBy(1_200)` → `onFinished` called once.
  - `aTapFinishesOnce`: two taps → 1 call; the timer passing afterwards → still 1.
  - `theOfferWaits`: `offer = true`, advance 5,000 ms → 0 calls; tap the background → 0; `moment-not-now` → `onNotNow` and `onFinished`, once each.
  - `noLineStillShows`: `line = null` → "Logged · …" only.
  - `noMoodShowsTheNotebook`: `face = null, photo = null` → "📓" is shown.
  - `CopyTest`-style: no moment string contains "causes", "makes you", "streak" or "missed".
- [ ] **Step 2:** Run `./gradlew :core:ui:jvmTest --max-workers=2 --continue`. Expected: compile failure.
- [ ] **Step 3:** Implement it (an `Animatable` scale and ring, a `Canvas` arc in the mood colour and a `LaunchedEffect` timer; Back is handled by the screen in Task 4). The reduced-motion branch snaps to the end values.
- [ ] **Step 4:** Run the same command, plus `:core:ui:compileKotlinIosArm64 -Pkotlin.native.enableKlibsCrossCompilation=true`. Expected: PASS and compiles.
- [ ] **Step 5:** Commit `feat(ui): SaveMoment, a short confirmation built from your entry (#125)`.

### Task 4: Wire it into check-in and the editor

**Files:**
- Modify: `features/journal/.../checkin/CheckInViewModel.kt`, `CheckInScreen.kt`, `CheckInUiState.kt`
- Modify: `features/journal/.../entry/EntryEditorViewModel.kt`, `EntryEditorScreen.kt`
- Modify: `features/journal/.../JournalNavigation.kt` (`checkInScreen(onDone, notifications)`, `entryEditorScreen(…, notifications)`), `features/journal/.../di` (inject `ReminderSettings`), `shared/.../App.kt` (pass `notifications`)
- Modify: `CLAUDE.md` (the journal line, Reminders: the offer flag, core/ui components list)
- Test: `features/journal/src/jvmTest/.../checkin/CheckInViewModelTest.kt`, `.../entry/EntryEditorViewModelTest.kt`, `.../checkin/CheckInScreenTest.kt`

**Interfaces:**
- Consumes: `momentLine` (Task 1), `checkInOffered`/`markCheckInOffered` and `NotificationAccess` (Task 2), `MomentUi`/`SaveMoment` (Task 3).
- Produces: in each UI state, `moment: MomentUi?`. It is set together with `saved = true` for a new entry only. View model actions: `momentFinished()`, `remindMe()` and `notNow()`. `remindMe()` sets the minute, enables the reminder, marks it offered, then sets `requestNotifications = true` for the screen, as `RemindersScreen` does.

- [ ] **Step 1: Write the failing tests:**
  - `aNewCheckInShowsTheMoment`: save → `moment` has the face, the entry's time and `ThisWeek(CHECKIN, 1)`; `saved` is true.
  - `anEditShowsNoMoment` (editor, an existing id) → `moment == null` and `saved` is true.
  - `aFailedLineReadStillShowsTheMoment` (a repository whose read fails) → `line == null`.
  - `theOfferAppearsOnceWhileTheReminderIsOff`: `InMemoryReminderSettings` off and unoffered → `offer` true; `notNow()` → the flag is set; a second save → `offer` false.
  - `remindMeRoundsTheTime`: saved at 21:47 → `checkInMinute` is 21:45, enabled, and the notification request fires.
  - `noOfferWhileTheReminderIsOn`.
  - Screen: `doneRunsOnceAfterTheMoment`: save, advance 1,200 ms → `onDone` called once. `backDuringTheOfferIsNotNow`.
  - Restore: `aRestoredSaveClosesWithoutAMoment` (the save marker path) → `onDone`, `moment == null`.
- [ ] **Step 2:** Run `./gradlew :features:journal:jvmTest --max-workers=2 --continue`. Expected: compile failure.
- [ ] **Step 3:** Implement it. The view model reads `momentLine` with `withTimeoutOrNull(300)` and the offer flag after `DataResult.Success`, then sets `saved` and `moment` in one update. The screen shows `SaveMoment` over the form while `moment != null`. Its `onFinished` calls `momentFinished()` then `onDone`/`onSaved`, guarded to run once. Back while the moment is shown calls `notNow()` if there is an offer, then finishes.
- [ ] **Step 4:** Run `./gradlew :features:journal:jvmTest :features:journal:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata --max-workers=2 --continue`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(journal): the save moment after a new check-in or entry (#125)`.

After Task 4: an Opus whole-branch review, then the full verification from CLAUDE.md, then a device check on the S10. That means a check-in, an entry with no mood (📓) and one with a photo, the offer (Remind me, then the Reminders screen shows it on at the rounded time), and "remove animations" on and off (restored afterwards).
