# View-model and data-layer messages as string resources (#110)

Short design, approved 2026-12-16. Follows #7, which moved every screen's own text into Compose string resources.

## Why

The messages that view models produce ("Couldn't save that setting.", "Export failed: …"), and the refusals that the data layer writes ("This file isn't a Daylio backup."), are still English strings in Kotlin. Until they move, Lattice can't be translated. The Daylio screen also decides which errors send the owner back to choosing a file by comparing message text.

## Goals

- Every message a screen shows comes from a module's `strings.xml`.
- Counts in these messages use `<plurals>`.
- core/data and core/ai stay free of Compose: they report *what* went wrong as a code, never as copy.
- Tests still read as sentences.

## Non-goals

- New copy. Messages move word for word; the only changes are plurals where code switched on 1.
- Logging and diagnostics (a separate follow-up issue).

## Approach

- **`UiText` (core/ui):** a sealed type with three forms:
  - `Res(StringResource, args)`;
  - `Plural(PluralStringResource, count, args)`;
  - `Raw(String)`.

  An arg may itself be a `UiText`, resolved first, so a sentence can hold counts. The screen resolves the message with `@Composable UiText.text()`; tests and non-UI code use `suspend UiText.resolve()`, built on `getString`.
- **View-model state** carries `UiText` (or `UiText?`) where it carried `String`.
- **Data-layer codes:** `DaylioProblem` and `BackupProblem` enums replace the English constants. `DaylioFormatException`, `BackupFormatException` and `BackupTooLargeException` carry a problem. Daylio refusals that travel in a `DataResult` use `AppError.ValidationError.DaylioRefused(problem)`. Each feature module maps codes to its own strings. `OnDeviceAiException.Reason` already is a code: settings maps it now, and PR 3 drops `userMessage`.
- **Technical detail stays visible.** An exception's own text (an IO failure, a JSON parser's first line) is passed as `UiText.Raw` inside a translated sentence. Lattice has no crash reporting, so this is the only way to learn why an import failed on the phone. What the owner sees doesn't change.
- **Tests** resolve the `UiText` to English and compare text, so the assertions keep their sentences.

Rejected: a sealed message type per view model, with the screen mapping each case. That means more types and the same strings, and the tests would compare cases instead of the words the owner reads.

## Split

1. `UiText`, the Daylio and backup codes, and the settings module.
2. People.
3. Journal, and core/ai's `userMessage` removed.

Each PR stays far under 100 files.
