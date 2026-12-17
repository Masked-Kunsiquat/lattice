# View-model messages to string resources, part 2: people (#110)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** every message a people screen shows comes from `strings.xml`. The refusals that the people-side repositories write become codes.

**Architecture:** this builds on PR 1's `UiText` (#115): the branch `refactor/ui-text-people` stacks on `refactor/ui-text-settings`.
- The people view models carry `UiText?` where they carried `String?`.
- The repositories behind the people screens throw `AppError.ValidationError.Refused(InputProblem)` instead of `InvalidInput("<English>")`.
- `InputProblem.text()` lives in core/ui, so journal can use it in PR 3.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform resources 1.13, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-16-ui-text-design.md` (approved 2026-12-16). This is its "2. People".

## Global Constraints

- Messages move word for word. A count uses `<plurals>`, and every plural form keeps its number.
- core/data stays free of Compose: it reports *what* went wrong as a code, never as copy.
- Compose resources don't unescape `%%`: write a single `%`.
- Tests resolve messages to English (`english()`) and compare sentences.
- Never put a `UiText` in a `SavedStateHandle`.
- Repositories return `DataResult` and rethrow `CancellationException`. A mention is never contact.
- Gradle: one invocation at a time, `--max-workers=2`, `./gradlew --stop` afterwards, and lint never in the same run as `assembleDebug`.

## Review Focus

1. **A refusal still reads as its sentence.** Examples: "There is already a category with that name." on Categories, "A person cannot be linked to themselves." on a person page. The decision now goes through `Refused`, never through message text.
2. **A wrapped refusal is still found.** `refusalText` looks through the cause chain, so it can't hit #118's problem.
3. **No message and no refusal:** each action keeps its own fallback ("Could not save.", "Could not delete.", "Could not archive.", "Could not unarchive.", "Could not snooze.", "Could not unsnooze.").
4. **Journal's "Find details" save:** its text is trimmed and non-blank, so no people refusal reaches it. If one did, it would show "Couldn't save. Please try again." instead of the refusal until PR 3. This is accepted.
5. **The backup check's damaged detail** for an impossible date now ends with the code name ("date 3 is invalid: DAY_NOT_IN_MONTH"). That detail is technical text already, like the reference checks around it.

---

### Task 1: People view-model messages from resources

**Files:**
- Modify: `features/people/src/commonMain/composeResources/values/strings.xml`
- Modify: `features/people/.../PersonViewModel.kt`, `today/TodayViewModel.kt`, `CategoriesScreen.kt`, `LabelsScreen.kt` (their view models), `ManageSupport.kt` (`performStep`)
- Modify: the screens that show these messages (snackbars resolve with `resolve()`, in-place text with `text()`)
- Create: `features/people/src/jvmTest/kotlin/com/lattice/features/people/Resolve.kt`: `fun UiText?.english(): String?`, the same as settings'
- Test: `PersonViewModelTest`, `today/TodayViewModelTest`, `CategoriesContentTest`, `LabelsContentTest`, `page/PersonTestFixtures`

**Interfaces:**
- Consumes: `UiText`, `uiText`, `text()`, `resolve()` from `com.lattice.core.ui.text`
- Produces:
  - `PersonViewModel.message`, `TodayViewModel.message` and the categories and labels view models' `message`: `StateFlow<UiText?>`.
  - `performStep(message: MutableStateFlow<UiText?>, fallback: UiText, onDone, step)`.
  - In this task an `InvalidInput`'s own message is still shown, as `UiText.Raw`. Task 2 replaces it.

- [ ] **Step 1:** In the tests, change each message assertion to compare `.english()`. Add `PersonViewModelTest.archiveFailureSaysWhich`: a failing archive gives "Could not archive." and a failing unarchive gives "Could not unarchive.". Content tests that put a message in state pass `UiText.Raw(...)`.
- [ ] **Step 2:** Run `./gradlew :features:people:jvmTest --max-workers=2`. Expected: the build fails to compile, because `english()` doesn't apply to a `String?`.
- [ ] **Step 3:** Add the strings `people_could_not_save` "Could not save.", `people_could_not_delete` "Could not delete.", `people_could_not_archive` "Could not archive.", `people_could_not_unarchive` "Could not unarchive.", `people_could_not_snooze` "Could not snooze." and `people_could_not_unsnooze` "Could not unsnooze.". Convert the view models and `performStep`, and resolve the messages in the screens.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(people): view-model messages from resources`.

### Task 2: People refusals are codes

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/util/InputProblem.kt`
- Modify: `core/data/.../util/AppError.kt`; `repository/PeopleRepository.kt`, `PersonMemoryRepository.kt`, `RelationshipRepository.kt`, `ReminderRepository.kt`; `reminders/DateMath.kt` (`dateProblem` returns `InputProblem?`); `backup/BackupCodec.kt` (its detail uses `problem.name`)
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/InputProblemText.kt`, and strings in `core/ui/src/commonMain/composeResources/values/strings.xml`
- Create: `features/people/.../text/RefusalText.kt`
- Test: the core/data repository tests and `DateMathTest`; `features/people` `RefusalTextTest`; `PersonViewModelTest`

**Interfaces:**
- Produces:
  - `enum class InputProblem`. Every entry is listed below with its exact English, which goes to core/ui `strings.xml` as `input_<entry in lowercase>`:
    - **PeopleRepository:** NAME_BLANK "Name is blank", HANDLE_BLANK "Handle is blank", HANDLE_INVALID "Handle may contain only letters, digits and _".
    - **Categories:** CATEGORY_NAME_BLANK "Give the category a name.", CATEGORY_BUILTIN "A built-in category can be hidden but not deleted.", CATEGORY_TAKEN "There is already a category with that name.".
    - **Details and gifts:** DETAIL_BLANK "Write something to remember.", GIFT_BLANK "Write the gift idea.", GIFT_IDEA_HAS_DATES "A gift idea has no dates yet.", GIFT_BOUGHT_HAS_GIVEN "A bought gift has no given date yet.", GIFT_GIVEN_BEFORE_BOUGHT "The given date is before the bought date.".
    - **Dates:** DATE_LABEL_BLANK "Give the date a label.", MONTH_RANGE "The month must be between 1 and 12.", DAY_NOT_IN_MONTH "That day doesn't exist in that month.", YEAR_INVALID "That year isn't valid.", DATE_NEEDS_YEAR "A date that doesn't repeat needs a year.", HEADS_UP_RANGE "The heads-up must be between 0 and 30 days.".
    - **Labels and links:** LABEL_NAME_BLANK "Give the label a name.", LABEL_BUILTIN "A built-in label cannot be deleted.", LABEL_TAKEN "There is already a label with that name.", LINK_TO_SELF "A person cannot be linked to themselves.", ALREADY_LINKED "These two are already linked.", NOT_IN_LINK "That person is not part of this link.", CONNECTION_BLANK "Say how they are connected.".
    - **Reminders:** STAY_IN_TOUCH_RANGE "Stay in touch must be between 1 and 52 weeks.", SNOOZE_TOO_SHORT "Snooze for at least one day".
  - `AppError.ValidationError.Refused(val problem: InputProblem)`, whose `message` is `problem.name`.
  - `fun InputProblem.text(): UiText` (core/ui).
  - `internal fun Throwable.refusalText(fallback: UiText): UiText` (people). It walks the cause chain for a `Refused` and gives its `problem.text()`; otherwise it gives `fallback`.
  - `InvalidInput` stays, for journal, trackers and photos, until PR 3.

- [ ] **Step 1:** Write the failing tests:
  - Repository tests assert the code, e.g. `assertEquals(InputProblem.CATEGORY_TAKEN, (r.throwable as AppError.ValidationError.Refused).problem)`, wherever they asserted `InvalidInput`.
  - `DateMathTest` asserts `InputProblem` values.
  - `RefusalTextTest.everyProblemHasText`: every entry resolves to a non-blank sentence different from its name.
  - `RefusalTextTest.aWrappedRefusalIsFound`: `AppError.DatabaseError.QueryError(Refused(LINK_TO_SELF))` gives "A person cannot be linked to themselves.".
  - `PersonViewModelTest`: linking to self still shows that sentence.
- [ ] **Step 2:** Run `./gradlew :core:data:jvmTest :features:people:jvmTest --max-workers=2`. Expected: the build fails to compile, because `InputProblem` doesn't exist yet.
- [ ] **Step 3:** Implement the code above. The `required(value, message)` helpers take an `InputProblem` instead of a message. The people view models' failure paths use `throwable.refusalText(fallback)`.
- [ ] **Step 4:** Run the same command. Expected: PASS. Then run `:core:ui:jvmTest :core:data:testAndroidHostTest :core:data:compileCommonMainKotlinMetadata :core:ui:compileCommonMainKotlinMetadata :features:people:compileCommonMainKotlinMetadata`. Expected: PASS.
- [ ] **Step 5:** Commit `refactor(data): people refusals are codes`.

### Task 3: Sweep, docs, full check

- [ ] **Step 1:** Grep `features/people/src/commonMain` for user-facing English literals left in Kotlin. Expected: only KDoc, test tags and formatting patterns.
- [ ] **Step 2:** In CLAUDE.md's UI section, add `InputProblem` and `Refused` (worded in core/ui), and change "people and journal view models" to "journal view models".
- [ ] **Step 3:** Run the checks:
  - the tests: `test :core:data:testAndroidHostTest :core:data:jvmTest :core:ui:jvmTest :features:people:jvmTest :features:journal:jvmTest :features:settings:jvmTest` plus the common metadata compiles;
  - then `lint`;
  - then `assembleDebug`;
  - then the no-network-permission check.

  Expected: all pass.
- [ ] **Step 4:** On the S10 debug build, open Settings → People: Categories and add a category with an existing name. Expected: "There is already a category with that name.".
- [ ] **Step 5:** Commit `docs: people messages and refusal codes`.
