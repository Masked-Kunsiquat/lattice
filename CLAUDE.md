# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

**Lattice** is a local-first Android journal app: mood check-ins, free-text entries, people and trackers. Kotlin Multiplatform with Compose Multiplatform, Room KMP, Koin (no annotations) and Kermit. No accounts, no network. The design is in `docs/superpowers/specs/2026-12-04-lattice-design.md` and the Phase 1 plan is in `docs/superpowers/plans/2026-12-04-lattice-phase-1.md`.

The Gradle root is the repo root. Package root `com.lattice`; applicationId `com.lattice`, and `com.lattice.debug` for debug builds (`applicationIdSuffix`), so a debug install is a separate app with its own data and never touches the real journal; no product flavors. The debug source set overrides `app_name` ("Lattice debug") and `res/xml/shortcuts.xml`, whose `targetPackage` must match the application id: change both copies together.

## Modules

```
app/          Android start-up: LatticeApp (startKoin), MainActivity (reads the stored mood face style in the wait that opens the database and hands it to `App(initialMoodFaces)`), appearance/AppearanceStore (`AppearanceSettings`: the mood face style and the people sort, DataStore `appearance`, not exported), di/AppKoinModule (allModules; binds settings' optional `AppInfo` from `BuildConfig.VERSION_NAME`)
shared/       KMP/CMP root: App()
architecture/ JVM, tests only: the house rules as tests (HouseRulesTest); nothing of it ships
core/ai/      KMP: Nano types copied from hangr, DetailSuggester contract, DetailPrompt, grounding (no Compose, no Android APIs)
core/data/    KMP: AppClock (and `time/untilDayCheck`: how long a screen showing "today" waits before reading the day again, until midnight and at most a minute), DataResult, AppError, Room, export/import, photo storage, mood/ (`Face`, `Face.ofDay`: a day's face, a tie going to its last mood), daylio/ (Daylio import), search/ (SearchFilter, SearchRepository, highlight), insights/ (per-day facts and statistics), tokens/ (the `@ # ~ +` tokens in a text, and rendering them), reminders/ (what the digest says and when), settings/ (the settings contracts the app implements), Koin data module (dataModule = commonDataModule + androidDataModule)
core/sample/  KMP: debug-only sample-data seeder (seedSampleData, SeedClock): 8 weeks of invented history through the real repositories; app depends on it with debugImplementation only
core/ui/      KMP/CMP: LatticeTheme, the shared components, icons, text and date helpers (details: core-ui.md)
features/journal/  KMP/CMP: the timeline and its composer, search, the entry form and read view (journal.md)
features/insights/ KMP/CMP: InsightsDestination (tab): span and metric pickers, the "tends to go with" rows (RowCard, a tracker row opens search on its "with" side), MoodCalendar, TrendChart; InsightsViewModel, insightsModule
features/people/   KMP/CMP: the people list and picker, the person page, labels and categories, Today (people.md)
features/settings/ KMP/CMP: Settings and its pages: mood faces, tracker board, reminders, suggestions, Backup & restore, Daylio import, licences (settings.md)
```

Every module but `app` and `architecture` targets `android`, `jvm`, `iosArm64` and `iosSimulatorArm64`. Each has a `test` lifecycle task that runs `testAndroidHostTest` and `jvmTest`, so the root `./gradlew test` covers them. The "Check in" launcher shortcut (`res/xml/shortcuts.xml`, action `com.lattice.shortcut.CHECK_IN`) is routed by `MainActivity` into `App(pendingShortcut)`.

## Where the details are

Each topic has its own file in `.claude/rules/`. Claude Code loads one when a file its `paths` name is read or edited. **Read the file yourself before planning or reviewing work on its topic**, and if your tool doesn't load it. A change to how something works updates its file in the same PR.

| File | Covers |
|---|---|
| `database.md` | Room, migrations, the SQLCipher key, the lost-key screen |
| `backup-format.md` | Export and import, the zip's rules and limits, the photo swap |
| `automatic-backup.md` | The daily backup: folder, retention, failures; what Android itself carries to a new phone |
| `photos.md` | Photo files and their key, picking photos, restored drafts and save markers |
| `daylio.md` | The Daylio import |
| `search.md` | The search index, filters, highlighting, the search screens |
| `insights.md` | The statistics and the Insights tab |
| `reminders.md` | The digest and the check-in reminder |
| `suggestions.md` | Gemini Nano |
| `licences.md` | The open-source licences list |
| `sample-data.md` | The debug sample journal |
| `core-ui.md`, `journal.md`, `people.md`, `settings.md` | What each module holds and how its screens behave |

## Docs site

The user guide (#80) is Markdown in `docs/site`, built by Zensical (`zensical.toml`, pinned in `docs/requirements.txt`); `docs/superpowers` is never part of it. It describes the latest release: a change to what the app does or says updates its page in the same PR. Preview with `zensical serve`. `docs.yml` builds it with `--strict` and publishes to GitHub Pages only with a release (a `v*` tag) or by hand (`gh workflow run docs.yml --ref <tag>`; on `main` that also shows what isn't released yet), and only while the repository variable `DOCS_PUBLISH` is `true`. The site loads no web fonts; its one outside request is the header's GitHub box (`repo_url`: stars, forks and the latest release from api.github.com). Screenshots show only the sample journal.

## Release builds

Releases are signed with the same key as hangr (alias `hangr`): the planned cross-app sharing uses a signature-level permission, so every app must share one key, and an update signed with another key cannot replace an install without deleting the journal. Never change the key. Locally, `bash tools/build-release.sh` reads the keystore from 1Password into a temp folder for one build (deleted on exit) and takes the passwords and alias from the gitignored `.env.build` (`op://` references) through `op run`; the key password is the keystore password. On Windows `op run` starts commands through cmd, so the script runs `bash ./gradlew`. CI (`release.yml`) uses the repo secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Before installing a release, check that its certificate SHA-256 (the script prints it) matches a published hangr release.

## Verification

CI runs the full verification: open a **draft** PR and mark it ready when CI is green (the machine here has 16 GB, and CI is faster). Locally, run the affected modules' tests, and `:core:data:assembleAndroidDeviceTest` when device tests change (CI does not compile them). The full list, for a run without CI:

```bash
./gradlew spotlessCheck test lint assembleDebug :core:ai:compileCommonMainKotlinMetadata :core:data:compileCommonMainKotlinMetadata :core:sample:compileCommonMainKotlinMetadata :core:ui:compileCommonMainKotlinMetadata :features:insights:compileCommonMainKotlinMetadata :features:journal:compileCommonMainKotlinMetadata :features:people:compileCommonMainKotlinMetadata :features:settings:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata
```

Then check that the debug APK requests no network permission (no output and exit 0 expected; it fails if the APK or aapt2 is missing; CI's `build` job runs the same check; the subshell keeps `set -e` out of your shell):

```bash
(
  set -euo pipefail
  APK=app/build/outputs/apk/debug/app-debug.apk
  test -f "$APK"
  AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)aapt2
  PERMS=$("$AAPT2" dump permissions "$APK")
  grep -q '^package: com.lattice' <<<"$PERMS"
  if grep -E 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)' <<<"$PERMS"; then exit 1; fi
)
```

Gradle's build cache and configuration cache are on (`gradle.properties`, #87): unchanged tasks come back `FROM-CACHE`, even after a clean or a branch switch. Build logic must stay configuration-cache safe: read project state at configuration time and hand tasks providers, never `project` at execution time; a run that reports configuration cache problems is a failure to fix, not to suppress. Locally, Gradle runs with `--max-workers=2` and Android Studio closed (the machine has 16 GB).

**Formatting:** ktlint through Spotless (#152, rules in `.editorconfig`, lines up to 160 characters). Run `./gradlew spotlessApply` before committing Kotlin; CI's `lint` job fails on `spotlessCheck`.

Test rules and anything that could lose or expose data thoroughly. For a screen, test what it must do (what it saves, what it asks before deleting, what a screen reader hears), not how it looks: such tests only break at the next redesign.

Coverage (#75) is a report, never a gate: Kover (applied to every KMP module from the root `build.gradle.kts`, with generated code and the test fixtures excluded) merges the JVM tests into `./gradlew :koverHtmlReport :koverXmlReport` (`build/reports/kover/`), and `python -I tools/coverage_summary.py build/reports/kover/report.xml` prints the per-module table. CI's `test` job writes that table to the run summary and uploads the report as the `coverage` artifact. Add no verify rules or thresholds.

CI (`ci.yml`) also runs Kover's report; `ios-compile.yml` runs `iosCompileCheck` (add `-Pkotlin.native.enableKlibsCrossCompilation=true` locally). A new module is added to the list above.

## UI

Screens share one look through `core/ui`; build new screens from it, never by copying another screen:
- **Sub-pages** (anything with Back) use `SubPageScaffold(title, onBack, …)`: a ← Back icon button (content description "Back"; `backColor` tints it), `actions`, and optional snackbar, bottom bar and FAB slots. `title` is a String, or any composable (a search field; `{}` for none). It applies no system-bar insets, because the app's outer Scaffold does, so a screen with a text field adds `imePadding()` itself.
- **Yes/no confirmations** (every destructive action) use `ConfirmDialog`: its buttons are tagged `confirm-delete` and `confirm-cancel`, and "Cancel" is the default `dismissText`. Dialogs that hold a form or a picker stay their own `AlertDialog`.
- **A list with nothing to show** uses `EmptyState(text)`.
- **Colours and type** come from `MaterialTheme` (`LatticeTheme`), never literal colours (the black and white around a full-screen photo or its crop are the exception). New code spaces with `Spacing` (`screen`, `item`, `tight`) instead of literal dp.
- **Icons** come from `LatticeIcons` (core/ui `icons/`): Material Symbols Rounded XML vectors in core/ui's `composeResources/drawable` (Apache 2.0, `core/ui/MATERIAL_SYMBOLS_NOTICE.md`). Add one with `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable <name>[:fill]`, which refuses anything but a plain icon name, sets `fillColor` to `#000000` and drops `tint` (a colour or attr reference crashes on Android); then add its `LatticeIcons` getter and its entry and file count in `LatticeIconsTest` (which checks every file, and `noControlIsAGlyph` fails on a control drawn as a bare symbol: a symbol-only `Text("…")` literal or a string resource starting with one). An icon-only button has a content description; an icon beside text that says it is decorative. "+ text" buttons use `AddButton` (an add chip takes the icon as `leadingIcon`). Trackers stay emoji (content); mood faces are drawn by core/ui's `MoodFace` and never as an emoji outside its Emoji style. No icon font or `material-icons-extended`.
- **Screen text** lives in each module's `src/commonMain/composeResources/values/strings.xml` (Compose resources, `androidResources { enable = true }`; an internal `Res` in `com.lattice.<module>.resources`), read with `stringResource` / `pluralStringResource` (a count uses `<plurals>`, never an `if` on 1); the Android-only app uses `res/values/strings.xml`. Text in a `semantics {}` block is read in the composable first. Messages a view model produces are `UiText` (`core/ui/.../text`: `Res`, `Plural`, `Raw` for an exception's own technical text; an argument may be a `UiText`), resolved by the screen with `text()` (or `resolve()` outside composition); never put one in a `SavedStateHandle`. The data layer reports refusals as codes: `BackupProblem`, `BackupPart` and `DaylioProblem`, worded in settings (`settings/text/ProblemText.kt`, `reasonText` looks through the cause chain), and `InputProblem` (`AppError.ValidationError.Refused`, from every repository, `DateMath.dateProblem` and `PhotoStore`), worded in core/ui (`InputProblem.text()`; `refusalText(fallback)` looks through the cause chain with core/data's `findCause`). No refusal in the data layer carries English text; a technical error keeps its own, shown as `Raw`. core/ai reports codes too: `OnDeviceAiException.Reason`, worded by journal (`journal/text/AiText.kt`), and `NanoSetupProblem`, worded by settings (`settings/text/SetupText.kt`). Tests compare English through `english()`. Compose resources do not unescape `%%`: write a single `%`. Dates and times are formatted in code, only by core/ui's `text/Dates.kt`.

When a second screen needs the same piece (a row, a chip, a picker), move it into `core/ui` rather than copying it.

## Rules

**Checked by tests (#151):** `architecture/` reads every module's source with Konsist and fails when one of these is broken: the clock, `DataResult` from repositories, what each module may import, no database access outside core/data, no network imports, no exception logged where journal text is held, who writes contact, American spelling in what people read (strings, the guide, the README, the changelog), and **every table and column being in the backup**. An exception is named in `HouseRulesTest`, with its reason. A new rule is broken on purpose once, to see it fail. Ignoring a repository's answer is a compile error (`@MustUseReturnValues`, `-Xreturn-value-checker` in the root build file); `val _ = …` says it is meant.

- **Clock:** read now and today through `AppClock` (`com.lattice.core.data.time`; `SystemAppClock` in production, `FixedAppClock` in tests), never `Clock.System`, `currentSystemDefault()`, `System.currentTimeMillis()`, `Instant.now()`, `LocalDate(Time).now()`, `java.util.Date(`, `Calendar.getInstance` or `SystemClock.`. The only exception is `AppClock.kt`.
- **A mention is never contact.** `@person` in any text writes only `entry_mentions`. Only an explicit "with" tap in the entry form writes `entry_contacts`.
- **Text is the source of truth.** Mentions, contexts and places are derived from entry text and rebuilt on save.
- **Local only:** no INTERNET permission, no network library, no analytics. Android's own backup and phone-to-phone transfer may take only the encrypted backups in `files/phone-backup` (`PhoneBackupRulesTest`, `automatic-backup.md`). ML Kit GenAI (Gemini Nano in `app/.../ai`) brings INTERNET and ACCESS_NETWORK_STATE in through its transport library; the app manifest removes both with `tools:node="remove"` and CI checks the debug APK.
- **Never log** a key, journal or search text, a photo's bytes or its file name. Tests and logs hold invented data only.
- **A schema change** needs a real migration with a test and a new committed schema JSON (`database.md`), and its backup row changes with it (`backup-format.md`). A released schema JSON is never edited.
- **Repositories** return `DataResult<T>` from one-shot reads and writes and rethrow `CancellationException`; live, observed reads (for example `timeline()`, `item(id)`, `trackerDay(date)`, `handleNames()`) return a plain `Flow`.
- **Destructive actions** ask first, through `ConfirmDialog`.
- **Copy** never says "causes" or "makes you". Insights say only "tends to go with", and only for rows that hold up (spec `docs/superpowers/specs/2026-12-16-insights-v1-design.md`).
