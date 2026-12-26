<p align="center">
  <img src="docs/logo.svg" width="112" height="112" alt="Gym Sync logo">
</p>

<h1 align="center">Gym Sync (Lanista, Technogym)</h1>

<p align="center">
  <a href="https://github.com/kvn-stgl/lanista-sync/releases/latest">Download the latest release</a>
  ·
  <a href="https://kvn-stgl.github.io/lanista-sync/">Website</a>
</p>

**Your gym trainings in Health Connect.** Android app that copies your own trainings from **Lanista** and **Technogym** to **Health Connect**. From there, Google Fit, Fitbit, Samsung Health and other apps can read them.

> Formerly **Lanista Sync**. Coming from there? See [Moving from Lanista Sync](#moving-from-lanista-sync).

> Unofficial personal project, not affiliated with Lanista or Technogym. The app uses the same interfaces as their apps, and only for your own accounts. If one of them changes its app, the sync may break without warning.

> Status: v0.2, available as a signed APK on [GitHub Releases](https://github.com/kvn-stgl/lanista-sync/releases/latest). See [CHANGELOG.md](CHANGELOG.md).

<p>
  <img src="app/src/test/screenshots/overview_light.png" width="240" alt="Overview with sync status and recent trainings">
  <img src="app/src/test/screenshots/trainings_both.png" width="240" alt="Trainings of both services">
  <img src="app/src/test/screenshots/day_technogym.png" width="240" alt="Details of a training with the values of a cardio machine">
  <img src="app/src/test/screenshots/settings.png" width="240" alt="Settings">
</p>

## Features

- **Two services, each optional:** Lanista and Technogym (Technogym not yet tested with a real account).
- **No duplicates:** a training that both services have is transferred once, from Technogym unless you choose otherwise for that training.
- **Automatic sync** every 6 hours, only with a network connection, plus a "Sync now" button.
- **Strength** as exercise sessions in Health Connect (from Lanista one per training day): strength training with one segment per set (exercise type, repetitions), distances, body weight. Whatever Health Connect cannot represent (e.g. the load per set in kg) goes into the session notes as text.
- **Transparent:** for every training the app shows what came from the service, how it is stored in Health Connect, and what could not be transferred.
- **Body weight** in the overview: the latest value in Health Connect, whichever app wrote it (scale, Fitbit, ...).
- **Preview (dry run):** shows what would be transferred without writing anything.
- **Cardio machines** (Technogym): heart rate, power, cadence, speed, ascent, floors and calories, each session on its own.
- **Edits and deletions** in the services are carried over.
- **Optional: estimated active calories** for Lanista (off by default, deliberately conservative). Body weight comes from Health Connect. See [docs/MAPPING.md](docs/MAPPING.md#calories-optional-off-by-default).
- **Developer mode** (tap the version in the settings seven times): log of all requests (redacted), sync decisions, raw data, token claims.
- **German and English UI**, following the system language.

## Requirements

| | Version |
|---|---|
| Android on the device | 9 (API 28) or later, with Health Connect |
| JDK for building | 17 or later (tested with JetBrains Runtime 25 from Android Studio) |
| Android SDK | platform `android-37.2` (`compileSdk` 37.2, required by Compose 1.13) |

The Gradle wrapper (Gradle 9.9.4) downloads everything else.

## Build and install

```bash
# once, if the platform is missing
sdkmanager "platforms;android-37.2"

./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android Studio creates `local.properties` with `sdk.dir=...`. Without Android Studio, the `ANDROID_HOME` environment variable is enough.

## Usage

1. The setup guide asks for each service (Lanista, Technogym) whether you want to connect it. The Lanista studio ID is only needed for some studios (e.g. `95`). Services can be connected and disconnected later under "Settings".
2. Grant the Health Connect permissions. The app needs write access for exercise and distance; optional are body weight for Lanista, and for Technogym heart rate, power, speed, steps, ascent, floors and calories. It reads only body weight, for the overview tile and the optional calorie estimate.
3. Optionally load the preview in the settings, then sync.
4. Choose the period under "Settings" (7, 30 or 90 days, or 1 year). Older days in Health Connect stay untouched.

## Moving from Lanista Sync

Since 0.2 the app has a new package name (`gdn.stieglitz.gymsync`), so Android installs it next to Lanista Sync instead of updating it. Gym Sync cannot change what Lanista Sync wrote to Health Connect: without the first step, trainings are in there twice.

1. In Health Connect, check that Lanista Sync still has all its write permissions. Without them it cannot delete its records.
2. In Lanista Sync 0.1.1, tap the version in the settings seven times, open the "Debug" tab, then "Actions", and tap "Remove own data from Health Connect and reset". Trainings from other apps stay.
3. The app shows no result there, so look at "Log" in the same tab: it must say "Reset: deleted ... own records", without "kept ... calorie records". If it says "Reset failed", allow the missing permission and repeat step 2.
4. Uninstall Lanista Sync right away, before its next automatic sync writes the trainings again.
5. Install Gym Sync, connect your services and choose the period in the settings. It reaches back up to 1 year; older trainings are not transferred again.

If Gym Sync is already installed, that is fine: it does not sync until Lanista Sync is gone. Still remove the data first.

If Lanista Sync is already uninstalled, delete its data in Health Connect under the app's entry.

## Privacy

- The Lanista password is sent only to log in and is never stored.
- A Technogym login lasts one hour, so email and password are stored after you agree, encrypted like the Lanista token. Disconnecting deletes them.
- The Lanista login token is stored encrypted with a key in the Android Keystore (AES-256-GCM).
- Data only flows between the connected services and Health Connect on the device. There are no servers of our own, no analytics and no ads.
- The debug log redacts the token, `Bearer` values and password fields before anything is stored or shared.
- `allowBackup` is off.

## Structure

```
app/src/main/java/gdn/stieglitz/gymsync/
├── data/        LanistaApi (GraphQL via Ktor), AppStore (DataStore + Keystore),
│                Ledger (what was transferred), DebugLog
├── sync/        TrainingSource (one per service: LanistaSource, TechnogymSource), Mapper and
│                TechnogymMapper (to Health Connect, pure functions), SyncEngine, SyncWorker (WorkManager),
│                HealthConnectGateway
└── ui/          Jetpack Compose, Material 3: Overview, Trainings, Settings, Debug
```

Stack: Kotlin 2.5, AGP 9.5 (built-in Kotlin), Compose BOM 2026.12, Health Connect 1.1, WorkManager 2.12, DataStore 1.3, Ktor 3.6, kotlinx.serialization. Versions live in [gradle/libs.versions.toml](gradle/libs.versions.toml).

No DI framework: `AppContainer` in `GymSyncApp.kt` wires the dependencies by hand.

UI text lives in `app/src/main/res/values/strings.xml` (English, the default) and `values-de/strings.xml` (German). Lint fails the build if a string is missing in either.

## Tests

```bash
./gradlew lintDebug testDebugUnitTest
```

Screenshot tests render the screens with made-up sample data (light, dark, German) and compare them with the reference images in `app/src/test/screenshots`:

```bash
./gradlew verifyRoborazziDebug   # compare (CI)
./gradlew recordRoborazziDebug   # after an intended UI change: update the references
```

JVM unit tests for the mapping and the sync engine against a simulated Lanista (Ktor `MockEngine`) and a simulated Health Connect. No requests go to real servers. Covered among others: change detection, deletions, time window, expired token, preview without writes, calorie estimate, and that the password and token never end up in the log.

## CI and release (GitHub Actions)

| Workflow | Trigger | What happens |
|---|---|---|
| [CI](.github/workflows/ci.yml) | push to `main`, pull requests, manual | Gradle wrapper validation, Android lint (warnings are errors), unit and screenshot tests with a summary in the run, debug APK build; the APK is kept as an artifact (3 days) only for manual runs |
| [Release](.github/workflows/release.yml) | tag `vX.Y.Z` | lint, tests, signed release APK and App Bundle shrunk with R8, signature checks, GitHub release with APK, AAB and SHA-256, upload of the bundle and listing to the Google Play internal track (see [PLAY.md](PLAY.md); skipped while no Play credentials are set: for now the app is distributed on GitHub only). Building and publishing are separate jobs: only the publish job may write to the repo, and it never sees the signing secrets. The release fails if `app/src/main/play/release-notes` is unchanged since the last tag. |
| [Dependabot](.github/dependabot.yml) | weekly | grouped update PRs for Gradle dependencies and actions |

The shared setup (JDK 21, Android SDK with platform 37.2, Gradle cache) lives in [.github/actions/setup](.github/actions/setup/action.yml).

### Set up releases (once)

1. Create a keystore and **keep it safe**. For Google Play it is the *upload key*: Play App Signing keeps the actual app signing key, and a lost upload key can be reset through Play support. For APKs installed from GitHub it is the signing key itself; if it is lost, those installs can no longer be updated:
   ```bash
   keytool -genkeypair -keystore release.jks -alias lanista-sync \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Under *Settings → Secrets and variables → Actions*, add four repository secrets:

   | Secret | Content |
   |---|---|
   | `SIGNING_KEYSTORE_BASE64` | output of `base64 -i release.jks` |
   | `SIGNING_STORE_PASSWORD` | keystore password |
   | `SIGNING_KEY_ALIAS` | `lanista-sync` (or the alias of your keystore) |
   | `SIGNING_KEY_PASSWORD` | key password |

3. Trigger a release:
   ```bash
   git tag v0.2.0 && git push origin v0.2.0
   ```
   `versionName` becomes `0.2.0`, `versionCode` becomes `X*10000 + Y*100 + Z` (here 200). Each part must be between 0 and 99, so version codes stay unique and increasing.

Locally, without these environment variables, `./gradlew assembleRelease` produces an unsigned release APK. With `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` set, it is signed.

## Documentation

- [docs/API.md](docs/API.md): the Lanista interface used, data model, open questions.
- [docs/API-TECHNOGYM.md](docs/API-TECHNOGYM.md): the Technogym interface used.
- [docs/MAPPING.md](docs/MAPPING.md): how Lanista and Technogym data is mapped to Health Connect.
- [AGENTS.md](AGENTS.md): conventions for coding agents and contributors.
- [CHANGELOG.md](CHANGELOG.md): what changed in each version.
- [PLAY.md](PLAY.md): Google Play Console setup, kept for later (the app is on GitHub only for now).
- [docs/PRIVACY.md](docs/PRIVACY.md) and [docs/PRIVACY.de.md](docs/PRIVACY.de.md): the privacy policy, published on the website.

## Website and store graphics

The project site at https://kvn-stgl.github.io/lanista-sync/ is served by GitHub Pages from `docs/` on `main` (German at the root, English under `en/`, privacy policy at `privacy/` and `privacy/de/`).

- `scripts/site.py` writes `docs/index.html` and `docs/en/index.html` from one template; the texts of both languages live there. Set `PLAY_LIVE = True` once the Play listing is public.
- `StoreListingTest` renders the Google Play graphics (icon, feature graphic, phone screenshots in German and English) from the real screens into `app/src/main/play/`. `./gradlew recordRoborazziDebug` updates them; CI fails when a screen changed and they are out of date.
- `scripts/site-images.sh` turns those graphics into the WebP images of the site (needs `cwebp`).
- The texts of the listing (title, short and full description, in `de-DE` and `en-US`) and the release notes of the next version live in `app/src/main/play/` as well. [Gradle Play Publisher](https://github.com/Triple-T/gradle-play-publisher) uploads them with the App Bundle in the release workflow.

```bash
./gradlew recordRoborazziDebug && scripts/site-images.sh && python3 scripts/site.py
```

## Artwork

The app icon and the illustrations (`app/src/main/res/drawable/ic_launcher_*.xml`, `ill_*.xml`) are generated by [tools/gen_art.py](tools/gen_art.py), which also writes SVG versions for the homepage and the store:

```bash
python3 tools/gen_art.py app/src/main/res build/art
python3 tools/gen_anim.py app/src/main/res
```

[tools/gen_anim.py](tools/gen_anim.py) writes the animated versions (`avd_*.xml`), which animate the named groups and paths of those drawables. Change the scenes in the scripts and regenerate; do not edit the generated XML by hand. The app plays them with `AnimatedIllustration` (`ui/Animated.kt`); with system animations off they show the finished picture.

## Known limitations

- Set times are derived. Lanista stores no set duration, and the time zone of `execution_date` is unresolved (see [docs/API.md](docs/API.md#open-questions)).
- Technogym has not been tested with a real account yet.
- Endurance data from Lanista (heart rate, watts, pace) and measurements other than weight have not been tested with real data yet.
- The release APK is shrunk with R8. Building and signing are verified, but it has not been tried on a device yet. If something is missing, keep rules belong in `app/proguard-rules.pro`.
- Exercise names come from Lanista in German; segment type labels and the session notes are German regardless of the UI language.

## License

[MIT](LICENSE). The bundled typeface [Manrope](https://github.com/googlefonts/manrope) is licensed under the SIL Open Font License 1.1 (`app/src/main/assets/licenses/manrope-OFL.txt`). "Lanista" and "Technogym" are names of their respective owners; this project is not affiliated with them.
