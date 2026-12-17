# Google Play: one-time setup

What the Play Console asks for Pensum and what to answer. The answers follow from the code. Play's forms change from time to time: check the wording in the console against the facts listed here, not the other way round.

## App

| Field | Value |
|---|---|
| App name | Pensum |
| Package | `gdn.stieglitz.lanistasync` (kept from the first builds; see README) |
| Category | Health & Fitness |
| Default language | German (de-DE), with English (en-US) as a translation |
| Contact website | https://kvn-stgl.github.io/pensum/ |
| Privacy policy | https://kvn-stgl.github.io/pensum/privacy/ |
| App access | Needs a Lanista account. Give review a test account or describe the app as "requires an account with a fitness studio that uses Lanista". |
| Ads | No ads |

## Health Connect declaration

Play asks for a reason per Health Connect permission. Pensum requests:

| Permission | Why the app needs it |
|---|---|
| `WRITE_EXERCISE` | Writes each training day from the user's Lanista diary as one exercise session (sets as segments). This is the app's core function. |
| `WRITE_WEIGHT` | Writes the body weight values the user recorded in Lanista. |
| `WRITE_DISTANCE` | Writes distances of endurance exercises (e.g. rowing, treadmill) recorded in Lanista. |
| `WRITE_ACTIVE_CALORIES_BURNED` | Optional, off by default: writes an estimate of active calories per training day when the user turns it on in the settings. |
| `READ_WEIGHT` | Optional: shows the latest body weight in the overview and uses it for the optional calorie estimate. |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Optional: lets the background sync (every 6 hours) read the body weight for the calorie estimate. Only requested together with the calorie estimate. |

The app reads no other health data. Its in-app privacy notice (`PermissionsRationaleActivity`) is shown by Health Connect from the permission screen.

## Data safety

Facts for the form:

- **No data reaches the developer.** The app has no backend, no analytics, no crash reporting and no ads SDK.
- **Lanista login:** email and password go to Lanista (`mobile.lanista-training.com`) over HTTPS, only to log in. The password is not stored. The app keeps Lanista's login token, encrypted with a key in the Android Keystore.
- **Training data** comes from the user's own Lanista account and is written to Health Connect on the device. It does not leave the device by any other way.
- **Encryption in transit:** yes (HTTPS only).
- **Deletion:** logging out removes the token; uninstalling removes all app data. Data written to Health Connect can be deleted there (or for the app's own records, from the app).
- **Backups:** off (`android:allowBackup="false"`), so the token never ends up in a cloud backup.

Under Play's definitions, data sent to a third party on the user's request to provide the feature they asked for (here: logging in to the user's own Lanista account) may still count as "shared" or "collected". Answer according to the current help text in the console; the facts above do not change.

## Content rating and audience

- Content rating questionnaire: no violence, no user-generated content, no gambling, no location sharing.
- Target audience: 18 and over (a fitness diary for adult studio members; avoids the rules for apps aimed at children).

## Releases

See README, section "Set up releases (once)", for the upload key and the GitHub secrets. Google Play App Signing holds the app signing key; the key in the GitHub secrets is only the upload key.
