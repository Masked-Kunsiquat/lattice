# UiText PR 1 (settings) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every message the settings screens show comes from string resources. The Daylio and backup refusals become codes.

**Architecture:**
- A `UiText` type in core/ui is resolved by the screen.
- View-model state carries `UiText`.
- core/data reports `DaylioProblem` and `BackupProblem` codes, which settings maps to its own strings.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform resources 1.13 (`StringResource`, `PluralStringResource`, `getString`, `getPluralString`), kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-16-ui-text-design.md` (#110)

## Global Constraints

- Copy moves word for word. A count uses `<plurals>`, never an `if` on 1. Every plural form keeps its number.
- core/data and core/ai get no Compose dependency.
- Each exception's own text reaches the screen only as `UiText.Raw` inside a translated sentence, as it does today. Never log it.
- Branch `refactor/ui-text-settings`. Gradle runs one at a time with `--max-workers=2`, and lint never runs with assembleDebug.

## Review Focus

1. **A message with several counts** ("Replace everything with: 3 entries, 1 person, 12 trackers?"): each count is its own plural, so 1 reads singular.
2. **Daylio refusals about the file:** these still go back to choosing a file. Any other refusal keeps the mapping with a banner. The decision now comes from `DaylioProblem.aboutTheFile`, not from message text.
3. **An exception with no message:** the fallback wording stays (`"database error"` for export and import; the read-failed sentence for Daylio).
4. **A newer backup format:** the message names the version number.
5. **Process restore:** no `UiText` ends up in a `SavedStateHandle`. Messages are state only, and none of the settings view models saves them today.

---

### Task 1: UiText

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/UiText.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/text/UiTextTest.kt`

**Interfaces:**
- Produces:

```kotlin
sealed interface UiText {
    data class Res(val res: StringResource, val args: List<Any> = emptyList()) : UiText
    data class Plural(val res: PluralStringResource, val count: Int, val args: List<Any> = emptyList()) : UiText
    data class Raw(val text: String) : UiText
}
fun uiText(res: StringResource, vararg args: Any): UiText          // Res
fun uiPlural(res: PluralStringResource, count: Int, vararg args: Any): UiText  // Plural
@Composable fun UiText.text(): String     // resolves UiText args first
suspend fun UiText.resolve(): String      // same, via getString / getPluralString
```

- [ ] **Step 1: Write the failing tests.**
  - `resolvesAResourceWithArgs`
  - `resolvesNestedArgsFirst`: a `Res` whose arg is a `Plural` gives the plural's text inside the sentence.
  - `pluralKeepsItsCount`
  - `rawIsVerbatim`
  - `composableMatchesSuspend`: `text()` inside `runComposeUiTest` equals `resolve()`.

  Use core/ui's existing strings with a `%1$s` and a `<plurals>` if it has them. Otherwise add `ui_text_test_*` entries to `src/jvmTest/composeResources` only if CMP supports test resources. If it doesn't, rule and ledger it, and test through settings' strings in Task 4.
- [ ] **Step 2:** Run `./gradlew :core:ui:jvmTest --tests "*UiTextTest*" --max-workers=2`. Expected: FAIL (unresolved `UiText`).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(ui): UiText for messages a screen resolves`.

### Task 2: Daylio problem codes

**Files:**
- Modify: `core/data/.../daylio/DaylioCodec.kt`, `DaylioImporter.kt`, `DaylioReader.kt`, `DaylioDocument.kt`, `DaylioAttachments.kt`, `util/AppError.kt`
- Test: `core/data/src/jvmTest/.../daylio/DaylioReaderTest.kt`, `DaylioImporterTest.kt`, `DaylioAttachmentsTest.kt`; `androidDeviceTest/.../DaylioZipDeviceTest.kt` (compile only)

**Interfaces:**
- Produces:

```kotlin
enum class DaylioProblem(val aboutTheFile: Boolean) {
    NOT_A_BACKUP(true), DAMAGED(true), ALREADY_IMPORTED(true), TOO_MUCH_PHOTO_DATA(true),
    PHOTOS_NOT_READY(false), SLEEP_MISSING(false),
}
class DaylioFormatException(val problem: DaylioProblem, cause: Throwable? = null) : Exception(problem.name, cause)
// in AppError.ValidationError:
data class DaylioRefused(val problem: DaylioProblem) : ValidationError()
```

The `DAYLIO_*`, `PHOTOS_NOT_READY` and `SLEEP_MISSING` copy constants are deleted. Every `InvalidInput(<daylio constant>)` becomes `DaylioRefused(problem)`.

- [ ] **Step 1:** Change the existing assertions so they compare problems (`assertEquals(DaylioProblem.DAMAGED, e.problem)`, `assertEquals(AppError.ValidationError.DaylioRefused(ALREADY_IMPORTED), error)`). Add `everyFileProblemSaysSo`, which checks the `aboutTheFile` flags against the list above.
- [ ] **Step 2:** Run `:core:data:jvmTest --tests "*Daylio*"`. Expected: FAIL (compile).
- [ ] **Step 3:** Implement. `DaylioImportViewModel` will not compile until Task 5: keep the change inside core/data, and run only core/data in this task.
- [ ] **Step 4:** Run `:core:data:jvmTest --tests "*Daylio*"` and `:core:data:compileAndroidDeviceTestKotlinAndroid` (or the device-test compile task that exists). Expected: PASS.
- [ ] **Step 5:** Commit `refactor(data): Daylio refusals are codes`.

### Task 3: Backup problem codes

**Files:**
- Modify: `core/data/.../backup/BackupCodec.kt`, `BackupTransfer.kt`, `ZipBackupTransfer.kt` (androidMain)
- Test: `BackupCodecTest.kt`, `BackupRepositoryTest.kt` (jvmTest), `ZipBackupTransferTest.kt` (androidHostTest)

**Interfaces:**
- Produces:

```kotlin
enum class BackupProblem { NOT_A_ZIP, NOT_TEXT, NOT_JSON, NOT_LATTICE, NO_VERSION, NEWER_VERSION, DAMAGED }
class BackupFormatException(val problem: BackupProblem, val detail: String? = null, val version: Int? = null, cause: Throwable? = null) : Exception(problem.name + (detail?.let { ": $it" } ?: ""), cause)
enum class BackupPart { ZIP, JSON }
class BackupTooLargeException(val part: BackupPart) : Exception("${part.name} over the size cap")
```

`detail` holds only what today's message appends after "incomplete or damaged:" (the parser's first line, or the reference check's detail). `version` is set only for `NEWER_VERSION`. `ZipBackupTransfer.NOT_A_BACKUP` becomes `BackupFormatException(NOT_A_ZIP)`.

- [ ] **Step 1:** Change the assertions to compare `problem`, `detail` and `version`. Keep every case (each one still refuses before the confirm). Add `newerFormatCarriesItsVersion`.
- [ ] **Step 2:** Run `:core:data:jvmTest --tests "*Backup*"`. Expected: FAIL (compile).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `:core:data:jvmTest --tests "*Backup*"` and `:core:data:testAndroidHostTest --tests "*ZipBackupTransfer*"`. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(data): backup refusals are codes`.

### Task 4: Data screen messages

**Files:**
- Modify: `features/settings/.../DataViewModel.kt`, `DataScreen.kt` (and any screen that reads `DataUiState` messages), `features/settings/src/commonMain/composeResources/values/strings.xml`
- Create: `features/settings/.../text/ProblemText.kt` (`DaylioProblem.text(): UiText`, `BackupProblem`/`BackupFormatException.text(): UiText`, `BackupTooLargeException.text()`, `OnDeviceAiException.Reason.text()`)
- Test: `DataViewModelTest.kt`, `AutoBackupViewModelTest.kt`, plus a test helper `jvmTest/.../Resolve.kt` (`suspend fun UiText?.english(): String?`)

**Interfaces:**
- Consumes: Task 1 `UiText`, Task 2 `DaylioProblem`, Task 3 `BackupProblem`, `BackupPart`.
- Produces: the `DataUiState` fields that were `String`/`String?` messages become `UiText`/`UiText?`, and `ProblemText.kt` is shared with Tasks 5 and 6.

- [ ] **Step 1:** In the existing tests, replace each `state.message` with `state.message.english()`. Keep the expected sentences exactly as they are. Add:
  - `confirmCountsEachPlural` (1 entry, 2 people, 1 tracker; and 1 photo removed);
  - `newerFormatNamesItsVersion`;
  - `exportFailureWithNoMessageSaysDatabaseError`.
- [ ] **Step 2:** Run `:features:settings:jvmTest --tests "*DataViewModelTest*" --tests "*AutoBackupViewModelTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement. Strings are named `data_*` and plurals `data_*_count`. `rootMessage` returns `UiText.Raw`, with the fallback `"database error"` kept as raw text (it describes the cause, not copy).
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(settings): Data screen messages from resources`.

### Task 5: Daylio import messages

**Files:**
- Modify: `features/settings/.../daylio/DaylioImportViewModel.kt` and its screen, strings.xml
- Test: `DaylioImportViewModelTest.kt`

**Interfaces:**
- Consumes: `DaylioProblem.text()` from Task 4.
- Produces: `DaylioImportState.Failed(message: UiText)`, `Mapping.error: UiText?`, `Done.message: UiText?`, and a confirm summary of type `UiText`.

- [ ] **Step 1:** Change the tests to `.english()`. Add `fileProblemsReturnToPicking`, which checks each `aboutTheFile` problem from the importer, and checks that `SLEEP_MISSING` keeps the mapping.
- [ ] **Step 2:** Run `--tests "*DaylioImportViewModelTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement. `FILE_ERRORS` is deleted; the decision becomes `(error as? DaylioRefused)?.problem?.aboutTheFile == true`. The private `plural()` helper is replaced by `<plurals>`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(settings): Daylio import messages from resources`.

### Task 6: Reminders and Suggestions messages

**Files:**
- Modify: `RemindersViewModel.kt`, `SuggestionsViewModel.kt`, their screens, strings.xml
- Test: `RemindersViewModelTest.kt`, `SuggestionsViewModelTest.kt`

**Interfaces:**
- Consumes: `OnDeviceAiException.Reason.text()` from Task 4. `userMessage` stays for journal until PR 3.

- [ ] **Step 1:** Change the tests to `.english()`. Add `everyReasonHasText`, which checks that each `Reason` resolves to today's `userMessage` word for word.
- [ ] **Step 2:** Run `--tests "*RemindersViewModelTest*" --tests "*SuggestionsViewModelTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement. `"Downloading $pct%"` becomes a resource with `%1$d%%`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(settings): reminder and suggestion messages from resources`.

### Task 7: Sweep, docs and full check

- [ ] **Step 1:** Sweep settings commonMain for sentence literals (`grep -rnoE '"[A-Z][^"]{8,}"'`). Expected: only test tags, the `"database error"` fallback and preview data. Ledger anything else as a ruling or fix it.
- [ ] **Step 2:** In CLAUDE.md:
  - UI section: messages from view models are `UiText` (core/ui), resolved by the screen. Settings is done; people and journal are still pending (#110).
  - Export and Daylio sections: name `BackupProblem` and `DaylioProblem`, and say that copy lives in settings.
- [ ] **Step 3:** Run, each separately with `--stop` between:
  - `./gradlew :core:ui:jvmTest :core:data:jvmTest :core:data:testAndroidHostTest :features:settings:jvmTest :features:settings:compileCommonMainKotlinMetadata :core:data:compileCommonMainKotlinMetadata --max-workers=2`
  - `./gradlew lint --max-workers=2`
  - `./gradlew assembleDebug --max-workers=2`

  Expected: BUILD SUCCESSFUL each time.
- [ ] **Step 4:** On the S10, open Data → Import with a non-zip file and Import from Daylio with a non-Daylio file. Expected: the same words as before.
- [ ] **Step 5:** Commit `docs: UiText and problem codes in CLAUDE.md`.
