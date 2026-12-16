# Lanista interface (as the app uses it)

Reconstructed from the shipped Lanista Android app (package `com.lanista.LanistaPhone`, version 3558.5.42) and checked read-only against a personal account on 2026-12-16. The Lanista app is a Capacitor/React app; the GraphQL documents in `LanistaApi.kt` (`Queries`) match the app's verbatim.

Legend: **[E]** evidence (code or live response), **[A]** assumption.

## Transport

- [E] One endpoint: `POST https://mobile.lanista-training.com/graphql`, body `{operationName, query, variables}`, `Content-Type: application/json`.
- [E] No headers are needed apart from `content-type` and `authorization`.

## Login

- [E] `mutation Login($email, $password, $bu: Int) { login(email, password, bu) { token } }`, without an authorization header. `bu` is only set for some studios (e.g. `95`), otherwise `null`.
- [E] All other requests: header `authorization: Bearer <token>` (lowercase name).
- [E] The token is a JWT with the claims `exp`, `iat`, `resourceId`, `userBu`, `userId` and a lifetime of 600 days.
- [E] There is no refresh. The error messages `invalid token`, `jwt expired` and `USER NOT FOUND` mean: log in again. The app then deletes the token and shows the login screen.

## Operations used (read-only)

| Operation | Purpose |
|---|---|
| `ProtocollTimeline(group: DAY, limit, cursor)` | daily overview, sorted descending, paginated via `nextCursor`/`hasMore` |
| `ProtocollDayDetails(date: "YYYY-MM-DD")` | all sets of one day |
| `Exercise(exerciseId, language)` | exercise name (`name`, `isCardio`) |
| `Measurements` | measurements, of which `weights[]` is used |

The Lanista app also knows `CreateProtocoll`, `CreateProtocollsForDay`, `CreateProtocolls`, `DeleteProtocoll`, `SaveWeight` and `DeleteWeight`. There is no mutation to edit a saved set. This app never writes to Lanista.

## Data model

**TimelineItem**: `key, day, startDate, endDate` (all `YYYY-MM-DD`, identical for `DAY`), `sets, days, workouts, weight` ([A] daily volume, sum of load × repetitions), `cardio, cardioSeconds, muscles[]` (IDs 1 to 14).

**Protocoll** (one set):

| Field | Meaning |
|---|---|
| `id` | ID |
| `formated_date` | `YYYY-MM-DD`, day of the set |
| `execution_date` | epoch ms as a string. Time the set dialog was opened; stays the same across several exercises. Time zone unresolved (U2) |
| `last_change` | epoch ms as a string, time of saving. [A] true UTC |
| `repetitions` + `training_unit` | amount: `0` repetitions, `1` seconds, `2` minutes, `3` hours |
| `weight` + `intensity_unit` | intensity: `0` kg, `1` bpm, `2` km, `3` watts, `4` km/h |
| `exercise_id`, `isEndurance`, `muscle`, `round` | metadata |

**Measurements**: `weights[] {id, value (kg), record_date}`.

## Open questions

| # | Question | Status |
|---|---|---|
| U2 | Time zone of `execution_date` | Contradictory: on one day local time fits, on another true UTC (1 h apart). The app therefore uses `last_change` as the set time if it falls on the same day, else `execution_date` as local time |
| U5 | `cardio`, `cardioSeconds` | Not yet checked with an endurance day |
| U6 | Units of the other measurements | Unknown, not transferred |
| U8 | Rate limits | None observed. The app waits 500 ms between requests and requests details only for changed days |
| U11 | `round` | Was `12` for every set, probably a planned value. Not transferred |
