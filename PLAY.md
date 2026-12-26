# Google Play: one-time setup

> **Not in use for now.** Gym Sync is distributed only as a signed APK in the GitHub releases. This page and the Play job in the release workflow (skipped without credentials) are kept for a later Play release. Before that, check Technogym's and Lanista's terms of use and the app name: Play's metadata policy may object to third-party brands (Lanista, Technogym) in the title; then use "Gym Sync" alone. There is also an unrelated project called GymSync, so check for conflicts.

What the Play Console asks for Gym Sync and what to answer. The answers follow from the code. Play's forms change from time to time: check the wording in the console against the facts listed here, not the other way round.

## App

| Field | Value |
|---|---|
| App name | Gym Sync (Lanista, Technogym) (under the launcher icon: Gym Sync) |
| Package | `gdn.stieglitz.gymsync` (0.1 was `gdn.stieglitz.lanistasync`; see README) |
| Category | Health & Fitness |
| Default language | German (de-DE), with English (en-US) as a translation |
| Contact website | https://kvn-stgl.github.io/lanista-sync/ |
| Privacy policy | https://kvn-stgl.github.io/lanista-sync/privacy/ |
| App access | Needs a Lanista or a Technogym (mywellness) account. Give review a test account or describe the app as "requires an account with a fitness studio that uses Lanista or Technogym". |
| Ads | No ads |

## Health Connect declaration

Play asks for a reason per Health Connect permission. Gym Sync requests:

| Permission | Why the app needs it |
|---|---|
| `WRITE_EXERCISE` | Writes the user's trainings from Lanista and Technogym as exercise sessions (sets as segments). This is the app's core function. |
| `WRITE_WEIGHT` | Writes the body weight values the user recorded in Lanista. |
| `WRITE_DISTANCE` | Writes distances of endurance exercises (e.g. rowing, treadmill) recorded by the connected services. |
| `WRITE_ACTIVE_CALORIES_BURNED` | Optional: writes the calories Technogym reports. For Lanista, off by default, an estimate per training day when the user turns it on in the settings. |
| `WRITE_HEART_RATE`, `WRITE_POWER`, `WRITE_SPEED` | Optional, only asked for when Technogym is connected: writes what the cardio machine recorded during the workout. |
| `WRITE_STEPS` | Optional, only with Technogym: writes the step cadence of steppers, treadmills and similar machines (Health Connect has no separate permission for it). |
| `WRITE_ELEVATION_GAINED`, `WRITE_FLOORS_CLIMBED` | Optional, only with Technogym: writes ascent and floors of cardio machines. |
| `READ_WEIGHT` | Optional: shows the latest body weight in the overview and uses it for the optional calorie estimate. |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Optional: lets the background sync (every 6 hours) read the body weight for the calorie estimate. Only requested together with the calorie estimate. |

The app reads no other health data. Its in-app privacy notice (`PermissionsRationaleActivity`) is shown by Health Connect from the permission screen.

## Data safety

Facts for the form:

- **No data reaches the developer.** The app has no backend, no analytics, no crash reporting and no ads SDK.
- **Lanista login:** email and password go to Lanista (`mobile.lanista-training.com`) over HTTPS, only to log in. The password is not stored. The app keeps Lanista's login token, encrypted with a key in the Android Keystore.
- **Technogym login:** email and password go to Technogym (`core.mywellness.com`, `services.mywellness.com`) over HTTPS, only to log in. Because that login lasts one hour, both are stored on the device after explicit consent, encrypted with a key in the Android Keystore.
- **Training data** comes from the user's own accounts at these services and is written to Health Connect on the device. It does not leave the device by any other way.
- **On the device:** the record of transferred trainings also holds the course of heart rate, power and similar values of a cardio machine, for the graph in the training details. It does not leave the device.
- **Installed apps:** the app only checks whether its predecessor (`gdn.stieglitz.lanistasync`) is installed, to avoid duplicate trainings. The result is neither stored nor sent.
- **Encryption in transit:** yes (HTTPS only).
- **Deletion:** disconnecting a service removes its login and, if the user chooses so, the records written for it; uninstalling removes all app data. Data written to Health Connect can be deleted there (or for the app's own records, from the app).
- **Backups:** off (`android:allowBackup="false"`), so token and password never end up in a cloud backup.

Under Play's definitions, data sent to a third party on the user's request to provide the feature they asked for (here: logging in to the user's own Lanista or Technogym account) may still count as "shared" or "collected". Answer according to the current help text in the console; the facts above do not change.

## Content rating and audience

- Content rating questionnaire: no violence, no user-generated content, no gambling, no location sharing.
- Target audience: 18 and over (a fitness diary for adult studio members; avoids the rules for apps aimed at children).

## Releases

See README, section "Set up releases (once)", for the upload key and the GitHub secrets. Google Play App Signing holds the app signing key; the key in the GitHub secrets is only the upload key.

### Automatic upload (once)

1. In the Play Console, create the app and upload the first App Bundle by hand (from the GitHub release of a tag). Play needs this before the API accepts uploads.
2. In Google Cloud, create a service account, give it access to the app in the Play Console (*Users and permissions*, at least "Release to testing tracks" and "Manage store presence"), and create a JSON key.
3. In GitHub, under *Settings → Environments*, create the environment `google-play`. Limit its deployment branches and tags to the tag pattern `v*.*.*`, and add the secret `ANDROID_PUBLISHER_CREDENTIALS` with the content of the JSON key.
4. Optional: the repository variable `PLAY_RELEASE_STATUS`. Leave it unset (draft) while the app has never been published; Play refuses anything else then. Once the app is published, set it to `completed`, so new versions are live on the internal track for testers at once.

From then on, every tag `vX.Y.Z` uploads the signed bundle to the internal track and updates the listing from `app/src/main/play/`. Without the secret the Play job is skipped with a notice. Promotion to closed, open or production testing stays a manual step in the Play Console.
