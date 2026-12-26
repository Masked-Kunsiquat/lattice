# Developers

Lattice is a Kotlin Multiplatform app with a Compose Multiplatform interface. Android is the only app today. The shared code also compiles for the JVM, where most tests run, and for iOS.

## Build it

You need JDK 17 and the Android SDK.

```bash
git clone https://github.com/Masked-Kunsiquat/lattice
cd lattice
./gradlew assembleDebug   # com.lattice.debug: installs beside the real app, with its own data
./gradlew test            # JVM and Android host tests
./gradlew spotlessApply   # format the Kotlin (CI checks it)
```

A debug build can fill itself with an invented journal:

```bash
adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez sample_data true
```

It refuses if the journal already has entries or people.

## Where things are

| Module | Holds |
|---|---|
| `app` | The Android app: start-up, background work, notifications, ML Kit |
| `shared` | `App()` and navigation |
| `core/data` | Database, repositories, backup, search, insights, Daylio import |
| `core/ui` | Theme and shared components |
| `core/ai` | What suggestions ask, and how answers are checked |
| `core/sample` | The invented journal, in debug builds only |
| `features/*` | `journal`, `people`, `insights`, `settings` |

Features don't depend on each other. `shared` joins them.

## Rules that shape the code

- **Local only.** No internet permission and no network library. CI checks the built app.
- **A mention is never contact.** `@sam` in a text writes a mention. Only tapping someone under "Who were you with?" writes contact.
- **Text is the source of truth.** Mentions, places and contexts are worked out from an entry's text, and rebuilt when it's saved.
- **One clock.** Code asks `AppClock` for the time, never the system, so tests can set it.
- **Insights never claims a cause.**

## Read more

- [`CLAUDE.md`](https://github.com/Masked-Kunsiquat/lattice/blob/main/CLAUDE.md): the rules and the build, with a file per topic in [`.claude/rules`](https://github.com/Masked-Kunsiquat/lattice/tree/main/.claude/rules) on how each part works, in detail.
- [Design specs](https://github.com/Masked-Kunsiquat/lattice/tree/main/docs/superpowers/specs) and [plans](https://github.com/Masked-Kunsiquat/lattice/tree/main/docs/superpowers/plans): why features are the way they are.
- [Changelog](https://github.com/Masked-Kunsiquat/lattice/blob/main/CHANGELOG.md) and [open issues](https://github.com/Masked-Kunsiquat/lattice/issues).

## These docs

The pages are Markdown in `docs/site`, built with [Zensical](https://zensical.org). A change to a feature should change its page in the same pull request.

```bash
python -m venv .venv && . .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r docs/requirements.txt
zensical serve
```

There is one version of the docs, for the latest release.
