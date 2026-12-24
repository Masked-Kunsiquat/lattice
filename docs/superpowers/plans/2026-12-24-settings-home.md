# Settings home, Reminders, Suggestions and Licences (#168) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the Settings home (three cards with live subtitles and a footer), Reminders, Suggestions and Licences from core/ui pieces, adding the shared `StatusColors` and `StatusLine` that later Settings PRs reuse.

**Architecture:** core/ui gains `StatusColors` (fixed tones, provided by `LatticeTheme`) and `StatusLine(kind, text)`. features/settings gains `SettingsHomeViewModel`, which turns the stored settings into typed summaries (`RemindersSummary`, `BackupSummary`, …) that `SettingsContent` words. Reminders, Suggestions and Licences keep their view models and change only their layout (Reminders' state gains `today`).

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3), Koin (`viewModel { }`), kotlinx-datetime, JVM Compose UI tests (`runComposeUiTest` from `androidx.compose.ui.test.v2`).

**Spec:** `docs/superpowers/specs/2026-12-22-settings-home-redesign-design.md` (read it whole, including its inventory table: nothing in it may be dropped). Mockup: `docs/superpowers/mockups/settings-redesign.html`.

## Global Constraints

- Build from core/ui: `SubPageScaffold`, `SectionCard`, `StatusLine`, `StatusColors`, `Spacing`, `LatticeIcons`. No literal colours outside `theme/`; no literal dp where a `Spacing` value fits.
- Every screen string in `features/settings/src/commonMain/composeResources/values/strings.xml` (or core/ui's for core/ui pieces); counts use `<plurals>`; no `%%`. Dates via core/ui `formatShortDate(date, today)`; times via settings' `formatMinute`.
- `StatusLine`: colour is never the only signal (icon and words carry the state); its icon is decorative, TalkBack reads the text.
- Keep every existing test tag the spec's inventory lists: `notifications-off`, `digest-switch`, `digest-time`, `paused-until`, `checkin-switch`, `checkin-time`, `reminders-loading`, `reminders-load-error`, `suggestions-switch`, `nano-status`, `nano-retry`, `suggestions-loading`, `suggestions-load-error`.
- The home never starts a Nano status check (it reads only `SuggestionSettings.enabled`).
- No new settings, no change to scheduling, Nano setup, or any data. The only new binding is the optional `AppInfo`.
- New icons only through `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable <name>`, then `LatticeIcons` and `LatticeIconsTest` (its file count goes 23 → 26).
- Tests use invented data only. Never log settings values, names or paths; a caught exception logs only its type.
- Gradle: `--max-workers=2`, foreground, one invocation per call, `./gradlew --stop` after each. Commits are signed (1Password): retry once on "failed to fill whole buffer"; never `--no-verify`/`--no-gpg-sign`, never change git config.

## Decisions this plan makes (beyond the spec)

- **Labels and Categories stay two rows** in "Your journal" until #170 joins their screens: "Labels" ("Family, Friend, Work…": the first three names, "…" when there are more) and "Categories" ("4 categories": the count of non-hidden ones). Row titles lose their "People: " prefix inside the card.
- **Backup states 2–6 need a folder.** With no folder (and not lost) the row says "Automatic backups off" even if an old backup date is stored.
- **A failure with no success ever:** attention, "The last backup try failed" (the spec's state 3 assumes a date).
- **The enum is `StatusKind`** (`Good`, `Working`, `Attention`, `Problem`); problem's colour is `MaterialTheme.colorScheme.error`, not a field of `StatusColors`.
- **`RemindersUiState.today: LocalDate?`** (null in hand-built test states): "Paused until" formats with `formatShortDate(date, today ?: date)`.
- **`backupStoppedFlow`** goes (only the route used it); `backupStopped(...)` stays (DataViewModel uses it).

## Review Focus

1. **A setting that can't be read** (a `ReminderSettings` flow throws, as its KDoc says it may) leaves only that row on its static subtitle; the other rows still update → `anUnreadableSettingKeepsItsStaticSubtitle` (Task 2).
2. **A backup that goes stale while the screen sits in the back stack** turns to "Backups stopped" on return, with no settings change → `refreshRechecksTheBackupState` (Task 2).
3. **Midnight passes:** a pause ending today stops showing on the home after `refresh()` (the reminders summary drops `pausedUntil` once `today >= it`, as `RemindersViewModel` does) → `aPauseThatEndedIsNotShown` (Task 2).
4. **Large text:** a long subtitle (several label names, "Last backup Dec 21 · 3 photos left out") wraps instead of pushing the › off the row at font scale 2 in a 360 dp box → `rowsKeepTheirChevronWithLargeText` (Task 3).
5. **Turning the digest back on with a pause still in the future** shows "Paused until …" and Resume, not the chips → `aStoredPauseShowsWhenTheDigestIsOn` (Task 4).

---

### Task 1: `StatusColors` and `StatusLine` in core/ui

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/theme/StatusColors.kt`
- Modify: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/theme/Theme.kt` (provide `LocalStatusColors` beside `LocalMoodColors`)
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/StatusLine.kt`
- Add icons: `check_circle`, `warning`, `error` (via `tools/fetch_icons.py`); modify `icons/LatticeIcons.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/theme/StatusColorsTest.kt`, `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/StatusLineTest.kt`, `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/icons/LatticeIconsTest.kt`

**Interfaces:**
- Produces: `data class StatusColors(val good: Color, val working: Color, val attention: Color)`; `val darkStatusColors`, `val lightStatusColors`; `val LocalStatusColors = staticCompositionLocalOf { darkStatusColors }`.
- Produces: `enum class StatusKind { Good, Working, Attention, Problem }`; `@Composable fun StatusLine(kind: StatusKind, text: String, modifier: Modifier = Modifier)`: a `Row` of an 18 dp icon and the text, both in the kind's colour (`Problem` → `colorScheme.error`), `bodyMedium` with `FontWeight.Medium`, `Spacing.tight` between. Icons: Good `LatticeIcons.CheckCircle`, Attention `LatticeIcons.Warning`, Problem `LatticeIcons.Error`, Working a 16 dp `CircularProgressIndicator` (2 dp stroke; a still arc, `progress = { 0.75f }`, when `reducedMotion()`). The icon is tagged `status-icon-good` / `-working` / `-attention` / `-problem` and has no content description; the `Row` merges descendants, so TalkBack reads only the text.
- Produces: `LatticeIcons.CheckCircle`, `LatticeIcons.Warning`, `LatticeIcons.Error`.

- [ ] **Step 1: Write the failing tests**
  - `StatusColorsTest` (copy `MoodColorsTest`'s `contrast` and add a CIELAB ΔE76 helper):
    - `statusTextIsReadableOnItsSurfaces`: for dark (`latticeSurfaceDark`, `latticeSurfaceContainerLowDark`) and light (`latticeSurfaceLight`, `latticeSurfaceContainerLowLight`), each of good, working, attention has contrast ≥ 4.5 against both surfaces.
    - `theFourStatesStayDistinct`: in each palette, every pair of good, working, attention and that palette's error (`latticeErrorDark` / `latticeErrorLight`) is ≥ 20 apart in ΔE.
    - `goodIsGreenWorkingIsBlueAttentionIsAmber`: good's green channel is its largest; working's blue is its largest; attention's red > blue and green > blue.
  - `StatusLineTest`: for each `StatusKind`, `StatusLine(kind, "Ready")` shows `status-icon-<kind>` and the text; `onNodeWithText("Ready")`'s merged node has no other text or content description (TalkBack reads only "Ready").
  - `LatticeIconsTest`: add the three icons to its map and the file count to 26.

- [ ] **Step 2: Run and see them fail**

Run: `./gradlew --max-workers=2 :core:ui:jvmTest --tests "*Status*" --tests "*LatticeIconsTest*"` → compile failure.

- [ ] **Step 3: Implement** as in Interfaces. Fetch the icons first (`python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable check_circle warning error`). Pick tones that pass the test (the mockup's are placeholders). KDoc `StatusColors` with the spec's reason for fixed tones (Lattice's primary is amber; dynamic colour can make primary green).

- [ ] **Step 4: Run** `./gradlew --max-workers=2 :core:ui:jvmTest` → all pass.

- [ ] **Step 5: Commit** `feat(ui): status colours and StatusLine (#168)`.

### Task 2: `SettingsHomeViewModel` and `AppInfo`

**Files:**
- Create: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/home/SettingsHomeViewModel.kt` (the view model, its state and summaries)
- Create: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/AppInfo.kt`
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/BackupHealth.kt` (add `backupSummary`; remove `backupStoppedFlow`)
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/di/SettingsKoinModule.kt`
- Modify: `app/src/main/kotlin/com/lattice/di/AppKoinModule.kt` (bind `AppInfo`)
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/home/SettingsHomeViewModelTest.kt`, `BackupHealthTest.kt` (drop the flow test, add summary tests), `di/SettingsKoinModuleTest.kt` (add `AppInfo::class`, `RelationshipRepository::class`, `PersonMemoryRepository::class` to `extraTypes` if `verify` asks for them)

**Interfaces:**
- `interface AppInfo { val versionName: String }`, KDoc "Bound by the Android app from its package's version; unbound elsewhere, which hides the footer's version line." App binding: `single<AppInfo> { object : AppInfo { override val versionName = BuildConfig.VERSION_NAME } }`.
- In `BackupHealth.kt`:
  ```kotlin
  sealed interface BackupSummary {
      data object FolderLost : BackupSummary
      data object Stopped : BackupSummary
      data class LastTryFailed(val lastBackup: LocalDate?) : BackupSummary
      data class PhotosLeftOut(val lastBackup: LocalDate, val count: Int) : BackupSummary
      data class Ok(val lastBackup: LocalDate) : BackupSummary
      data object FirstSoon : BackupSummary
      data object Off : BackupSummary
  }
  fun backupSummary(folder: String?, lost: Boolean, last: Instant?, setAt: Instant?, failure: Instant?, photosLeftOut: Int, now: Instant, zone: TimeZone): BackupSummary
  ```
  The first that applies: `lost` → FolderLost; `folder == null` → Off; `backupStopped(folder, last, setAt, now)` → Stopped; `failure != null && (last == null || failure > last)` → LastTryFailed(last's date); `photosLeftOut > 0 && last != null` → PhotosLeftOut; `last != null` → Ok; else FirstSoon. Dates are `last` in `zone`.
- In `home/SettingsHomeViewModel.kt`:
  ```kotlin
  data class LabelsSummary(val firstNames: List<String>, val more: Boolean)
  /** A null minute is a reminder that's off; [pausedUntil] only while it's still in the future. */
  data class RemindersSummary(val digestMinute: Int?, val pausedUntil: LocalDate?, val checkInMinute: Int?)
  /** Each null part is not read yet or unreadable: its row shows its static subtitle. */
  data class SettingsHomeUiState(
      val today: LocalDate,
      val boardCount: Int? = null,
      val labels: LabelsSummary? = null,
      val categoryCount: Int? = null,
      val reminders: RemindersSummary? = null,
      val suggestionsOn: Boolean? = null,
      /** Null where AutoBackupSettings isn't bound, or until it's read. */
      val backup: BackupSummary? = null,
      val version: String? = null,
  )
  class SettingsHomeViewModel(
      trackers: TrackerRepository, relationships: RelationshipRepository, memory: PersonMemoryRepository,
      reminders: ReminderSettings, suggestions: SuggestionSettings,
      backups: AutoBackupSettings?, appInfo: AppInfo?, private val clock: AppClock,
  ) : ViewModel() {
      val state: StateFlow<SettingsHomeUiState>
      /** Reads the clock again (the screen calls it on resume): a backup can go stale and a pause end with no settings change. */
      fun refresh()
  }
  ```
  Each part is its own flow, `.catch { emit(null) }` (rethrowing `CancellationException`), so one unreadable setting leaves the others live. `labels`: empty list → null (static subtitle). `categoryCount`: non-hidden categories. `reminders`: digest minute when enabled else null; `pausedUntil` only when the digest is on and `today < it`; check-in minute when enabled else null. `backup` combines the six `AutoBackupSettings` flows with the refresh trigger and calls `backupSummary(…, clock.now(), clock.timeZone())`. Koin: `viewModel { SettingsHomeViewModel(get(), get(), get(), get(), get(), getOrNull(), getOrNull(), get()) }`.

- [ ] **Step 1: Write the failing tests**
  - `BackupHealthTest`: one test per summary state and the order (`lostBeatsEverything`, `noFolderIsOffEvenWithAnOldBackup`, `staleIsStopped`, `aFailureAfterTheLastBackup`, `aFailureWithNoBackupEver`, `photosLeftOut`, `aRecentSuccessIsOk`, `aFolderWithNothingYetIsFirstSoon`); drop the `backupStoppedFlow` test.
  - `SettingsHomeViewModelTest` (in-memory DB for the repositories, `FakeAutoBackupSettings`, small fakes for `ReminderSettings` and `SuggestionSettings` with `MutableStateFlow`s, a `MovableClock`):
    - `theBoardCount`: the seeded board's size, then one more after adding a tracker to the board.
    - `theFirstThreeLabelsAndMore`: the 3 built-ins → `LabelsSummary(["Family","Friend","Work"] as stored, more = false)`; a 4th → `more = true`.
    - `categoriesCountOnlyShownOnes`: hiding one lowers the count.
    - `remindersBothOff`, `digestOnCheckInOff`, `digestPausedAndCheckInOn` (the summaries' fields).
    - `aPauseThatEndedIsNotShown`: paused until tomorrow; advance the clock two days; `refresh()`; `pausedUntil == null`.
    - `suggestionsOnAndOff`.
    - `unboundBackupsAreNull`: `backups = null` → `backup == null` always.
    - `refreshRechecksTheBackupState`: a backup 2 days ago is `Ok`; move the clock 2 more days; `refresh()` → `Stopped`.
    - `anUnreadableSettingKeepsItsStaticSubtitle`: a `ReminderSettings` whose `digestEnabled` throws → `reminders == null` while `suggestionsOn` still updates.
    - `theVersionComesFromAppInfo`: bound → "0.4.0-test"; unbound → null.

- [ ] **Step 2: Run and see them fail** — `./gradlew --max-workers=2 :features:settings:jvmTest --tests "*BackupHealthTest*" --tests "*SettingsHomeViewModelTest*"` → compile failure.

- [ ] **Step 3: Implement** as in Interfaces. Add the `AppInfo` binding to `AppKoinModule`.

- [ ] **Step 4: Run** `./gradlew --max-workers=2 :features:settings:jvmTest` → all pass (the Koin test included).

- [ ] **Step 5: Commit** `feat(settings): the home's view model reads live summaries (#168)`.

### Task 3: The Settings home screen

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/SettingsScreen.kt` (becomes `SettingsScreen` (the route-facing composable that takes the view model) plus `SettingsContent`)
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/SettingsNavigation.kt` (the `SettingsDestination` composable: `koinViewModel<SettingsHomeViewModel>()`, `LifecycleEventEffect(ON_RESUME) { vm.refresh() }`, no more `backupStoppedFlow`)
- Modify: `features/settings/src/commonMain/composeResources/values/strings.xml`
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/home/SettingsContentTest.kt`

**Interfaces:**
- `@Composable internal fun SettingsContent(state: SettingsHomeUiState, onTrackerBoard: () -> Unit, onLabels: () -> Unit, onCategories: () -> Unit, onReminders: () -> Unit, onSuggestions: () -> Unit, onData: () -> Unit, onLicences: (() -> Unit)?, modifier: Modifier = Modifier)`.
- Layout: the "Settings" title (`headlineSmall`), then `SectionCard`s "Your journal" (Tracker board, Labels, Categories), "Reminders & suggestions" (Reminders, Suggestions), "Data" (Backup & restore, then Open-source licences only when `onLicences != null`), then the footer (centred, `bodySmall`, `onSurfaceVariant`): "Lattice {version}" only when `state.version != null` (tag `settings-version`), and "Everything stays on this phone.".
- A row: title (`titleMedium`) over the subtitle, a trailing decorative `LatticeIcons.ChevronRight`; the whole row is one `clickable` with `Role.Button`, merged for TalkBack; no dividers. The title/subtitle column has `Modifier.weight(1f)` so text wraps before the ›. Tags: `settings-row-board`, `-labels`, `-categories`, `-reminders`, `-suggestions`, `-data`, `-licences`. A subtitle with a status is a `StatusLine`; otherwise a muted `bodyMedium` text.
- Wording (each null part → today's static subtitle string):
  - Board: plural `settings_board_count` "%1$d on the board".
  - Labels: the names joined with ", ", plus "…" when `more` (a `settings_labels_more` "%1$s…" string).
  - Categories: plural `settings_categories_count` "%1$d category" / "%1$d categories".
  - Reminders: both minutes null → `settings_off` "Off"; otherwise `settings_two_parts` "%1$s · %2$s" of the digest part (`settings_digest_at` "Digest %1$s", `settings_digest_paused` "Digest paused until %1$s", `settings_digest_off` "Digest off") and the check-in part (`settings_checkin_at` "Check-in %1$s", `settings_checkin_off` "Check-in off"). Times `formatMinute`, dates `formatShortDate(date, state.today)`.
  - Suggestions: `settings_on` "On" / `settings_off` "Off".
  - Backup (null → `settings_data_summary` "Export or import everything"): FolderLost problem "Backup folder lost"; Stopped problem "Backups stopped" (existing string); LastTryFailed attention "Last backup %1$s · the last try failed" or, with no date, "The last backup try failed"; PhotosLeftOut attention plural "Last backup %1$s · %2$d photo left out" / "… photos left out"; Ok good "Last backup %1$s"; FirstSoon muted "Automatic backups on · first one soon"; Off muted "Automatic backups off".
  - Strings renamed in value: `settings_labels` "Labels", `settings_categories` "Categories" (used only by the home). `settings_data` stays "Data" (the Data screen's title uses it); the row title is a new `settings_backup_restore` "Backup & restore". New card titles `settings_card_journal` "Your journal", `settings_card_reminders` "Reminders & suggestions", `settings_card_data` "Data"; footer `settings_version` "Lattice %1$s", `settings_stays_local` "Everything stays on this phone.".

- [ ] **Step 1: Write the failing tests** in `SettingsContentTest`:
  - `staticSubtitlesUntilRead`: `SettingsHomeUiState(today)` shows today's static subtitles.
  - `liveSubtitles`: board 12, labels Family/Friend/Work with more, 4 categories, digest 1140 paused until Dec 29 (today Dec 24, 2026), check-in 1260, suggestions on → "12 on the board", "Family, Friend, Work…", "4 categories", "Digest paused until Dec 29 · Check-in 9:00 PM", "On".
  - `eachBackupStateHasItsKind`: for each `BackupSummary`, the expected text and `status-icon-<kind>` (none for FirstSoon and Off).
  - `theVersionLineFollowsAppInfo`: shown as "Lattice 0.4.0" when set; `settings-version` absent when null.
  - `licencesRowOnlyWhenBound`.
  - `eachRowOpensItsPage`: clicking each row tag calls its callback once.
  - `rowsKeepTheirChevronWithLargeText`: under `Density(density, fontScale = 2f)` in `Modifier.width(360.dp)`, with long subtitles, each row's chevron (tag it `settings-row-chevron` inside each row; use `onAllNodesWithTag(..., useUnmergedTree = true)`) has a width > 0 and its right edge within the row.
- [ ] **Step 2: Run and see them fail** (`--tests "*SettingsContentTest*"`).
- [ ] **Step 3: Implement**; wire the route as in Files.
- [ ] **Step 4: Run** `./gradlew --max-workers=2 :features:settings:jvmTest` → all pass.
- [ ] **Step 5: Commit** `feat(settings): the home shows three cards with live subtitles (#168)`.

### Task 4: Reminders

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/RemindersScreen.kt` (layout; remove `formatPauseDate` and `MONTHS`)
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/RemindersViewModel.kt` (`RemindersUiState.today: LocalDate? = null`, set from its `today` flow)
- Modify: strings (`reminders_pause` → "Pause"; new `reminders_digest_note` "Once a day: the dates and people to stay in touch with that are due.", `reminders_checkin_note` "A nudge if you haven't checked in by then.")
- Test: `RemindersContentTest.kt`, `RemindersViewModelTest.kt`

**Layout (spec §3):** the notifications-off banner as an outlined card bordered in `LocalStatusColors.current.attention` holding `StatusLine(Attention, "Notifications are off for Lattice")` and the "Open settings" text button (card tagged `notifications-off`). Then a `SectionCard(title = null)` per reminder: its header is today's toggleable `SwitchRow` (same tags). Digest while on: the time row (`digest-time`), then either "Pause" with `FilterChip`/`AssistChip`s "1 day" and "1 week", or, while `pausedUntil != null`, "Paused until {formatShortDate}" (`paused-until`) with a "Resume" text button. Digest while off: only the muted note. Check-in: the header, the muted note, and while on the time row (`checkin-time`). The time picker dialog is unchanged.

- [ ] **Step 1: Write the failing tests** in `RemindersContentTest`: `theTimeHidesWhileOff` (both off: no `digest-time`, no `checkin-time`; the digest note shows), `pauseChipsOrPausedUntil` (not paused: "1 day" and "1 week", no Resume; paused: `paused-until` reads "Paused until Dec 29" with today Dec 24, 2026, "Resume" shows, no chips), `aStoredPauseShowsWhenTheDigestIsOn` (digest on with a future pause → paused line and Resume), `theNotificationsBannerIsAStatusLine` (`notifications-off` holds `status-icon-attention`). In `RemindersViewModelTest`: `theStateCarriesToday`. Retarget existing tests that clicked the always-visible Pause/Resume buttons.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew --max-workers=2 :features:settings:jvmTest` → all pass.
- [ ] **Step 5: Commit** `feat(settings): reminders as cards; pause or paused, one at a time (#168)`.

### Task 5: Suggestions and Licences

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/SuggestionsScreen.kt`
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/licences/LicencesScreen.kt` (no `HorizontalDivider`; rows spaced by `Spacing.item`)
- Modify: strings (`suggestions_switch` → "Suggest details"; new `suggestions_about` "Finds likes, dates and other details in an entry, to save to a person's page. It runs on this phone with Gemini Nano; nothing leaves it.")
- Modify: `CLAUDE.md` (core/ui components list: `StatusLine` and `theme/StatusColors`; the features/settings line: the home's `SettingsHomeViewModel` with live subtitles and the optional `AppInfo`; the app's `AppInfo` binding)
- Test: `SuggestionsContentTest.kt`, `licences/LicencesContentTest.kt`

**Layout (spec §4):** one `SectionCard(title = null)`: the toggleable header "Suggest details" (`suggestions-switch`), the muted `suggestions_about` sentence, and while on the status as a `StatusLine` tagged `nano-status` (Checking and Downloading → Working, Ready → Good, NotSupported → Attention, Failed → Problem) with today's text, then "Try again" (`nano-retry`) only for Failed.

- [ ] **Step 1: Write the failing tests:** `eachStatusHasItsKind` (each `NanoStatus` → its `status-icon-<kind>` inside `nano-status`, and the text), `theSentenceShows`; in `LicencesContentTest`, `noDividers` is not testable by semantics — skip it and keep the existing licence tests passing.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement**, then update CLAUDE.md.
- [ ] **Step 4: Run** `./gradlew --max-workers=2 :features:settings:jvmTest :core:ui:jvmTest :features:settings:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata` → all pass.
- [ ] **Step 5: Commit** `feat(settings): suggestions with a status line; licences without dividers (#168)`.
