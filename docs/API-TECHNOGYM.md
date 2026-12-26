# Technogym interface (mywellness, as the app uses it)

Put together from other projects that read the same interface: the notes and recorded answers of [gymsync](https://github.com/boudewijnbongaerts/gymsync/blob/main/API_NOTES.md) and the Rust client [technogym-rs](https://github.com/StephanMeijer/technogym-rs). **Not yet checked against a real account by this project.** Implemented in `TechnogymApi.kt`, no code was copied.

Legend: **[E]** evidence (recorded answer or working code of another project), **[A]** assumption.

## Transport

- [E] `POST` with a JSON body for everything, also for reading. Login on `https://core.mywellness.com`, data on `https://services.mywellness.com/{facility}/...`, where `{facility}` is the `url` of the gym from the login answer.
- [E] The headers `X-MWAPPS-APPID`, `X-MWAPPS-CLIENT` and `X-MWAPPS-CLIENTVERSION` identify Technogym's web app; without them the server answers `ClientApplicationNotTrusted`.
- [E] Answers are wrapped: `{data, errors, token, expireIn}`. Errors can come with HTTP 200. An unknown workout is an answer without `data`.

## Login

- [E] `/v2/enduser/authentication/login` with `{username, password, keepMeLoggedIn}` returns `token`, `userContext.id` and `facilities[]`. A wrong password is HTTP 401 with `result: UsernameOrPasswordNotValid`.
- [E] `result: MfaRequired` is possible. The app cannot answer a second factor.
- [E] The token lasts one hour. Every answer brings a new one, but there is no refresh after it ran out, so a background sync needs email and password each time.
- [A] The first gym that is not a demo is the right one, and its history also holds workouts from other gyms.

## Operations used (read-only)

| Path | Purpose |
|---|---|
| `Training/User/{userId}/ActivityHistory` | workouts, newest first |
| `Training/User/{userId}/GetPerformedWorkoutSessionByIdCr` | one workout with all exercises and sets |
| `Training/CardioLog/{analyticsId}/Details` | everything a cardio machine recorded, up to once per second |

`ActivityHistory`: technogym-rs sends `startDay`, `endDay` (`yyyyMMdd`) and `justThisType`. gymsync saw a list that ignored its (differently named) period and always held the latest 20. The app copes with both: it asks for 30 days at a time, goes on from the oldest day when a list is full, and deletes nothing older than what the list shows for certain when the server ignores the period.

## Data model

- [E] Workout: `idCr`, `startedOn`, `physicalActivities[]`. Times look like `2025-10-27 09:02:02 +01:00`.
- [E] Exercise: `equipmentType`, `isCardio`, `analyticsId`, `performedPhysicalActivity.doneOn` (its end), `.data.data[]` (summary) and `.data.steps[]` (sets with `IsoReps`, `IsoWeight` in kg, `RestTime` in s). Names are ambiguous: "Press" is both a shoulder and a chest press.
- [E] Summary values: `value` in the base unit (s, m, kg), `displayValue` in the unit shown.
- [E] Cardio log: `analitics.descriptor[]` names the channels, `samples[] = {t, vs[]}` holds their values at second `t`. A row is sent when a value changes and is valid until the next. `hr[]` holds the heart rate; -1 means no contact.

### Channel names

| Channel | Status |
|---|---|
| `Speed`, `Power`, `Rpm`, `Grade`, `Level`, `HDistance`, `VDistance`, `Calories`, `Move`, `RunningCadence`, `RunningPower`, `Incline`, `Resistance` | [E] named by the other projects |
| `Spm`, `StepsPerMinute`, `StepCadence`, `Cadence`, `StrokeRate`, `Floors`, `Hr` | [A] guesses for steppers, ellipticals and rowers |

Names the app does not know are kept in the ledger as `OTHER` with their original name, and the debug log lists the channels of every cardio log.

## Open questions

| No. | Question |
|---|---|
| T1 | Which channels do a stepper (Climb, Step), an elliptical and a rower send? |
| T2 | Is `RunningCadence` counted in steps or in double steps? |
| T3 | Is `Speed` always km/h? The app writes it only if it matches distance and duration within 30 %. |
| T4 | Are `Calories` active or total energy? |
| T5 | Does `ActivityHistory` keep to `startDay`/`endDay`? |
| T6 | How are body measurements read? Not implemented. |
| T7 | Do Technogym's terms of use allow this kind of access? Not checked. |
