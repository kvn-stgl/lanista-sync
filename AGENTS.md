# AGENTS.md

Guide for coding agents (and humans) working on Pensum. For what the app does, see [README.md](README.md); for the Lanista interface and the mapping rules, see [docs/API.md](docs/API.md) and [docs/MAPPING.md](docs/MAPPING.md).

## Build and verify

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # or any JDK 17+
./gradlew lintDebug testDebugUnitTest assembleDebug
```

- Run all three before you call a change done. CI runs the same tasks.
- Lint treats **warnings as errors** (`app/build.gradle.kts`). Fix the cause; do not add suppressions or baseline entries without a reason in a comment.
- Unit tests are plain JVM tests (`app/src/test`). There are no instrumented tests; anything that needs a device must be checked by hand and said so.
- `compileSdk` is 37.2 (`minorApiLevel = 2`), required by Compose 1.13. Do not lower it.

## Language

- **English** for code, comments, KDoc, docs, `AGENTS.md`, CI workflow and step names, scripts, log messages and commit messages.
- **UI text** goes into string resources only, never as literals in Kotlin:
  - `app/src/main/res/values/strings.xml`: English, the default.
  - `app/src/main/res/values-de/strings.xml`: German.
  - Every key must exist in both files (lint `MissingTranslation` fails the build). Use `<plurals>` whenever a number is followed by a word (lint `PluralsCandidate`).
  - In Compose use `stringResource` / `pluralStringResource`; outside Compose pass the string in or format it in the UI.
- **Never persist display text.** The ledger (`data/Ledger.kt`) and the sync report (`SyncReport` in `data/AppStore.kt`) store codes and numbers; `ui/Labels.kt` turns them into text. That way a change of the system language changes every screen, including old entries.
- Debug log messages (`DebugLog`) are developer output: English, not localized.
- Dates and numbers go through `ui/Fmt`, which follows the system locale. Do not hardcode `Locale.GERMANY`.
- Do not use en or em dashes (U+2013, U+2014) anywhere in the repo. Use a comma, colon, parentheses or "to".

## Design

- Colours, type, shapes and spacing live in `ui/theme/`. Use `MaterialTheme.colorScheme`, `MaterialTheme.typography` and `MaterialTheme.spacing`; do not hardcode colours or one-off paddings in screens. `Brand` colours are only for illustrations and fixed brand surfaces.
- The colour scheme in `ui/theme/Color.kt` is generated from the brand colours with material-color-utilities. Regenerate it instead of editing single values.
- Use `SectionCard` and `SectionTitle` from `ui/Components.kt` for grouped content.

## Architecture rules

- `sync/Mapper.kt` is pure: no Android services, no resources, so it stays testable on the JVM.
- `sync/SyncEngine.kt` talks to Lanista and Health Connect only through `LanistaApi` and the `HealthWriter` / `SyncStorage` interfaces; tests replace them with fakes (`SyncEngineTest.kt`).
- All runs share one process-wide mutex; keep new entry points (`run`, `purge`, ...) behind it.
- No DI framework: `AppContainer` in `PensumApp.kt` wires things by hand.

## Data and compatibility

- `clientRecordId` prefixes (`lanista-day-`, `lanista-dist-`, `lanista-weight-`, `lanista-kcal-`) identify the app's own records in Health Connect. Never change them: the app could no longer update or delete what it wrote before.
- The app only ever deletes records whose `clientRecordId` it wrote itself.
- When you change the shape of the ledger, bump `Ledger.CURRENT_VERSION`. The engine then rewrites the sync window once. Give new fields defaults so older files still decode (`ignoreUnknownKeys` is on).
- `SyncState` drives change detection. Changing its fingerprints makes every day look changed once; that is acceptable but deliberate.

## Lanista and privacy

- This app **never writes to Lanista**. Only the read operations listed in `docs/API.md` are allowed.
- Tests must not contact the real server. Use the Ktor `MockEngine` fakes.
- Do not run requests against the live Lanista server from an agent session unless the user asks; keep them few and read-only.
- Never log, print or commit tokens, passwords or API keys. `Redact` in `data/DebugLog.kt` must keep covering anything new that could carry them, with a test.
- Only `android/` is in git. Reverse-engineering notes, captured responses and personal data stay outside the repo.

## Commits

- English, imperative subject line, body explains why.
- Commit or push only when asked.
