---
paths:
  - "core/ai/**"
  - "app/**/ai/**"
  - "features/settings/**/*Suggest*"
---

# Suggestions (Gemini Nano)

`core/ai` holds the contracts (`NanoInitializer`, `DetailSuggester`, `OnDeviceAiException` with a `Reason` code, `NanoSetupProblem`, `DetailPrompt`, grounding of every suggestion against the entry text). The prompt numbers the categories and every reply, structured or plain, names the category by its number (a name may contain `|`); a suggestion with no word tokens passes grounding only if it occurs literally in its sentence. `app/.../ai` holds the only ML Kit code: `MlKitNanoInitializer` (checkStatus, then download progress; model download runs in AICore) and `MlKitDetailSuggester` (Prompt API, `NanoDetailReply`, `GenAiErrors` mapping to `OnDeviceAiException.Reason`), both bound in `AppKoinModule`. The toggle is `SuggestionSettings` (implemented by `ReminderStore`), off by default; "Find details" appears on the entry read view only when it is on. Suggestions only run with Lattice on screen: the read view stops a running search when it is paused (the card then shows the BACKGROUND_BLOCKED message and Try again) and drops a request still waiting then; a request that arrives before it is resumed (the route flag on first open, an edit save) waits for `resumeSuggestions`; turning the setting off stops a search and closes the card. Saved details keep their source entry ("from your entry" on the person page).
