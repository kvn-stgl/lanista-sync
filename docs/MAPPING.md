# Mapping Lanista → Health Connect

Implemented in `app/src/main/java/gdn/stieglitz/gymsync/sync/Mapper.kt` (pure functions, tested in `MapperTest` and `SyncEngineTest`). Source data model: [API.md](API.md).

## Idempotency

Every record carries `metadata.clientRecordId` and, as `clientRecordVersion`, the time of the sync run. Health Connect then replaces existing records instead of creating duplicates.

| Record | `clientRecordId` |
|---|---|
| Exercise session | `lanista-day-<YYYY-MM-DD>` |
| Distance | `lanista-dist-<set ID>` |
| Body weight | `lanista-weight-<Lanista ID>` |
| Active calories (optional) | `lanista-kcal-<YYYY-MM-DD>` |

## Mapped fields

| Lanista | Health Connect | Rule |
|---|---|---|
| all sets of a day | `ExerciseSessionRecord`, 1 per day, title "Strength training", "Strength and endurance" or "Endurance" in the system language | `EXERCISE_TYPE_STRENGTH_TRAINING`. If all sets are endurance: `EXERCISE_TYPE_OTHER_WORKOUT` without segments |
| set time | `segments[].startTime` | `last_change` if on the same day, else `execution_date` as local time (U2). Segments never overlap |
| set duration | `segments[].endTime` | `training_unit` 1/2/3: amount in s/min/h. For repetitions **45 s assumed**, because Lanista stores no duration |
| `repetitions` with `training_unit = 0` | `segments[].repetitions` | 1:1 |
| exercise name | `segments[].segmentType` | German/English keywords (e.g. "Bankdrücken" → `BENCH_PRESS`, "Kniebeuge" → `SQUAT`), else `WEIGHTLIFTING`. "Rudern" (rows) deliberately stays `WEIGHTLIFTING`, because `ROWING_MACHINE` is an ergometer |
| `weight` with `intensity_unit = 2` (km) | `DistanceRecord` | km × 1000 → m, time range of the set |
| `Measurements.weights[]` | `WeightRecord` | kg 1:1, at 08:00 local time (time unknown), only 0 to 1000 kg |

Title and notes are texts in the system language at the time of writing. A day that did not change is not written again, so after a change of the language (or of these rules) old days keep their texts until "Rewrite whole period" in the settings.

## Not representable

| Lanista | Reason | Handling |
|---|---|---|
| load per set (kg) | `ExerciseSegment` has no weight field | as text in the session notes (max. 1000 characters) |
| heart rate, watts, km/h per set | a single value per set, not a series | in the notes |
| `muscle`, `muscles` | Health Connect has no muscle groups | dropped |
| `round` | meaning unclear (U11) | dropped |

The app lists these per day in the detail view under "Not representable in Health Connect".

## Edits and deletions

- Changes are detected with a per-day fingerprint from the daily overview (`sets|weight|cardio|cardioSeconds|workouts`). Sets are requested only for changed days.
- If a day within the selected period disappears from Lanista, the app deletes its records for that day. Days outside the period stay untouched.
- The app only ever deletes records with its own `clientRecordId`.
- "Rewrite whole period" rewrites every day in the period but keeps the state, so days deleted in Lanista are still removed.
- "Remove own data from Health Connect and reset" (Debug tab) first deletes every record the app wrote, and only then clears state and log.
- Sync runs (automatic, "Sync now", preview) never run at the same time.

## Implausible values

A broken set never stops the whole sync. Affected values are skipped or capped and listed in the day's detail view and in the debug log:

| Case | Handling |
|---|---|
| distance above 1000 km (Health Connect's limit) | distance not transferred, the set stays in the session |
| set duration above 6 h (probably a typo) | capped at 6 h |
| set without any date | day from the overview, 12:00 |
| day still cannot be mapped | day is skipped and retried on the next run; all other days are transferred |

## Calories (optional, off by default)

Lanista provides no energy value. On request the app writes an **estimate** (Settings, "Estimate calories").

| Target | Source | Rule |
|---|---|---|
| `ActiveCaloriesBurnedRecord`, time range = exercise session | body weight: latest `WeightRecord` in Health Connect (any app); duration from the set times | kcal = (MET - 1) × kg × active hours, rounded down |

Deliberately conservative (assumptions, not measurements):
- MET 3.0 for strength training, 5.0 for pure endurance days. The Compendium of Physical Activities lists 3.5 for resistance training with multiple exercises.
- "- 1" subtracts the resting metabolic rate, because the record only holds energy above rest.
- Active time = set durations plus at most 180 s of rest per set.
- No weight, no estimate: records of unchanged days stay; the record of a day changed in Lanista is deleted, because its time range no longer fits.
- Switch off: all `lanista-kcal-*` records are deleted. If write permission is missing, the app remembers the records and deletes them once the permission is back; the rest of the sync runs normally.
- Reading in the background needs `READ_HEALTH_DATA_IN_BACKGROUND`. Without it, the background sync uses the weight last read in the foreground.
- Health Connect only returns data up to 30 days before permission was first granted.
- If a watch writes its own calories for the same time range, they may be counted twice.

# The same training in two services

Implemented in `data/Duplicates.kt` (pure, tested in `DuplicatesTest`) and applied by `SyncEngine`.

- A Lanista day is a duplicate if **more than half of its sets** fall into Technogym sessions **of the same kind** (strength or endurance), with 15 minutes of tolerance on both sides, because Lanista only knows when a set was saved. Cardio on a Technogym machine followed by dumbbells in Lanista is therefore not a duplicate, and neither is a second visit on the same day. The Technogym sessions must also have at least half as many sets: one machine between fifteen sets of dumbbells does not replace them.
- By default only the Technogym workout is in Health Connect (`SourceId.rank`). The Lanista day stays in the app with the status `DUPLICATE`.
- Per training the user can choose Lanista only or both. "Lanista only" leaves out the whole Technogym visit, also its cardio machines, but not another visit on that day of which Lanista has less than half.
- A workout is only left out while its counterpart is in Health Connect. If Technogym cannot be read, nothing changes; if the workout there is deleted or Technogym is disconnected with its data, the Lanista day is written again, also before the sync period.
- Limits: a day is written or left out as a whole, so with two visits on one day the smaller part goes along with the larger.

# Mapping Technogym → Health Connect

Implemented in `sync/TechnogymMapper.kt` (pure functions, tested in `TechnogymTest`). Source data model: [API-TECHNOGYM.md](API-TECHNOGYM.md).

One visit becomes one or more sessions in a row. Each cardio machine is its own session, because Health Connect knows the type only per session; strength exercises that follow each other share one.

| Technogym | Health Connect | `clientRecordId` |
|---|---|---|
| cardio machine or strength block | `ExerciseSessionRecord` | `technogym-session-<idCr>-<n>` |
| `HDistance` | `DistanceRecord` | `technogym-dist-<idCr>-<n>` |
| `Calories` (sum of the session) | `ActiveCaloriesBurnedRecord` | `technogym-kcal-<idCr>-<n>` |
| heart rate series | `HeartRateRecord` | `technogym-hr-<idCr>-<n>` |
| power series | `PowerRecord` | `technogym-power-<idCr>-<n>` |
| speed series, if it matches distance and duration | `SpeedRecord` | `technogym-speed-<idCr>-<n>` |
| steps per minute (stepper, treadmill, elliptical) | `StepsCadenceRecord` | `technogym-spm-<idCr>-<n>` |
| revolutions per minute (bike) | `CyclingPedalingCadenceRecord` | `technogym-rpm-<idCr>-<n>` |
| ascent (`VDistance`) | `ElevationGainedRecord` | `technogym-ascent-<idCr>-<n>` |
| floors | `FloorsClimbedRecord` | `technogym-floors-<idCr>-<n>` |

- **No Health Connect type:** incline, level, stroke rate of a rower, turns of an elliptical, load per set. Average and maximum go into the session notes and the ledger.
- **Graph:** the ledger keeps heart rate, power, cadence, speed, incline and level as up to 120 averages of equal parts of the exercise (the highest reading stays as it is). Parts without a reading, such as a strap without contact, stay empty. Speed only if it fits the average in the summary (converted to miles if needed) or distance and duration. The app does not read them back from Health Connect.
- **Only an average, no series:** goes into the notes. The app does not invent a series from it.
- **Exercise type:** from `equipmentType`: treadmill, stair climber, elliptical, stationary bike, rower, else "other workout".
- **Times:** `doneOn` is the end of an exercise. A cardio machine starts its duration earlier, everything else when the exercise before it ended. A set lasts 45 s (assumption), counted back from the end of the exercise with the recorded rests in between.
- **Permissions:** every type besides session and distance is optional. Without write permission it is left out, and added once the permission is there.
- **No calorie estimate:** the machines report their own.
- **Workouts the server cannot deliver** are skipped and tried again on the next run. If only the log of a cardio machine fails, the workout is written without it and completed on a later run (tried for 7 days).
