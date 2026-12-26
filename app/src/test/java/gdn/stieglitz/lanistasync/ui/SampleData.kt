package gdn.stieglitz.lanistasync.ui

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.ExerciseSegment as S
import gdn.stieglitz.lanistasync.data.Issue
import gdn.stieglitz.lanistasync.data.IssueKind
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerMetric
import gdn.stieglitz.lanistasync.data.LedgerSegment
import gdn.stieglitz.lanistasync.data.LedgerSession
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.LedgerWeight
import gdn.stieglitz.lanistasync.data.MetricKind
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.SourceReport
import gdn.stieglitz.lanistasync.data.SyncCounts
import gdn.stieglitz.lanistasync.data.SyncOutcome
import gdn.stieglitz.lanistasync.data.SyncReport
import gdn.stieglitz.lanistasync.data.WeightReading
import java.time.LocalDate
import java.time.ZoneId

/** Made-up training data for screenshot tests and store screenshots. No real person's data. */
object SampleData {
    val today: LocalDate = LocalDate.of(2026, 12, 17)
    private val zone = ZoneId.of("Europe/Berlin")
    val nowMs: Long = today.atTime(18, 30).atZone(zone).toInstant().toEpochMilli()

    // Exercise names as Lanista delivers them (German), segment types from Health Connect
    private val plans = listOf(
        listOf(Triple("Bankdrücken", S.EXERCISE_SEGMENT_TYPE_BENCH_PRESS, 60.0), Triple("Rudern am Kabel", S.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING, 55.0),
            Triple("Schulterdrücken", S.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS, 22.5)),
        listOf(Triple("Kniebeuge", S.EXERCISE_SEGMENT_TYPE_SQUAT, 80.0), Triple("Beinpresse", S.EXERCISE_SEGMENT_TYPE_LEG_PRESS, 140.0),
            Triple("Wadenheben", S.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING, 40.0)),
        listOf(Triple("Latzug", S.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN, 50.0), Triple("Bizepscurls", S.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING, 14.0),
            Triple("Trizepsdrücken", S.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING, 25.0)),
    )

    private val trainingDaysAgo = listOf(0, 2, 4, 7, 9, 11, 14, 16, 18, 21, 23, 25, 28, 31, 35)

    fun day(daysAgo: Int, status: LedgerStatus = LedgerStatus.SYNCED): LedgerDay {
        val date = today.minusDays(daysAgo.toLong())
        val plan = plans[daysAgo % plans.size]
        val start = date.atTime(18, 0).atZone(zone)
        var t = start
        val exercises = plan.mapIndexed { i, (name, segment, kg) ->
            LedgerExercise(
                exerciseId = "ex$i",
                name = name,
                segment = segment,
                sets = (1..3).map { n ->
                    t = t.plusMinutes(3)
                    LedgerSet("$daysAgo-$i-$n", t.toOffsetDateTime().toString(), 12 - n, 0, kg, "kg", null, null, null)
                },
            )
        }
        val end = t.plusMinutes(2)
        val session = LedgerSession(
            clientRecordId = "lanista-day-$date",
            clientRecordVersion = 1,
            type = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            start = start.toOffsetDateTime().toString(),
            end = end.toOffsetDateTime().toString(),
            segments = exercises.flatMap { e ->
                e.sets.map { LedgerSegment(e.segment ?: 0, it.time, it.time, it.count ?: 0) }
            },
            distanceMeters = 0.0,
            distanceRecordIds = emptyList(),
            notes = null,
        )
        return LedgerDay(date.toString(), status, nowMs - daysAgo * 86_400_000L, exercises, session)
    }

    val ledger: Ledger = Ledger(
        days = trainingDaysAgo.associate { ago -> today.minusDays(ago.toLong()).toString() to day(ago) },
        weights = mapOf(
            "w1" to LedgerWeight("w1", today.minusDays(3).toString(), 82.4, LedgerStatus.SYNCED, nowMs, "lanista-weight-w1"),
        ),
        version = Ledger.CURRENT_VERSION,
    )

    /** A visit in Technogym: the stair climber, and with [strength] also a machine with weights */
    fun technogym(daysAgo: Int, strength: Boolean = false, status: LedgerStatus = LedgerStatus.SYNCED): LedgerDay {
        val date = today.minusDays(daysAgo.toLong())
        fun at(h: Int, m: Int) = date.atTime(h, m).atZone(zone).toOffsetDateTime().toString()
        fun session(n: Int, type: Int, from: String, to: String, km: Double, notes: String?, segments: List<LedgerSegment> = emptyList()) = LedgerSession(
            "technogym-session-$daysAgo-$n", 1, type, from, to, segments, km * 1000, emptyList(), notes, endurance = segments.isEmpty())
        val stairs = LedgerExercise("stairs", "Excite Climb", sets = listOf(LedgerSet("stairs", at(17, 10), 25, 2, 1.8, "km", null, null, null)), metrics = listOf(
            LedgerMetric(MetricKind.POWER, "W", 142.4, 210.0),
            LedgerMetric(MetricKind.HEART_RATE, "bpm", 138.2, 161.0),
            LedgerMetric(MetricKind.CADENCE, "spm", 84.6, 102.0),
            LedgerMetric(MetricKind.LEVEL, "", 9.4, 12.0),
            LedgerMetric(MetricKind.ASCENT, "m", total = 186.0),
            LedgerMetric(MetricKind.FLOORS, total = 62.0),
            LedgerMetric(MetricKind.ENERGY, total = 287.0),
        ))
        val climb = session(1, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE, at(17, 10), at(17, 35), 1.8, "Excite Climb: Ø 142 W / max. 210 W, Level Ø 9.4 / max. 12")
        val press = LedgerExercise("press", "Leg Press", S.EXERCISE_SEGMENT_TYPE_LEG_PRESS,
            (0..2).map { LedgerSet("press-$it", at(17, 40 + 3 * it), 12, 0, 90.0, "kg", null, null, null) })
        val weights = session(2, ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, at(17, 40), at(17, 48), 0.0, null,
            press.sets.map { LedgerSegment(S.EXERCISE_SEGMENT_TYPE_LEG_PRESS, it.time, it.time, 12) })
        return LedgerDay(date.toString(), status, nowMs, listOfNotNull(stairs, press.takeIf { strength }), climb,
            issues = listOf(Issue(IssueKind.MACHINE_VALUES_IN_NOTES)), moreSessions = listOfNotNull(weights.takeIf { strength }),
            source = SourceId.TECHNOGYM, key = "t$daysAgo")
    }

    /** With both services: a duplicate, a visit with both kinds and one on the stair climber only */
    val bothLedger: Ledger = ledger.copy(days = ledger.days +
        listOf(technogym(0, strength = true), day(0, LedgerStatus.DUPLICATE), technogym(1)).associateBy { it.id })

    val report = SyncReport(
        finishedAtEpochMs = nowMs - 12 * 60_000L,
        ok = true,
        outcome = SyncOutcome.SUCCESS,
        counts = SyncCounts(daysWritten = 1, daysDeleted = 0, daysUnchanged = 14, weightsWritten = 0, weightsDeleted = 0, daysSkipped = 0),
    )

    val services = mapOf(
        SourceId.LANISTA to ServiceUi(ServiceState.CONNECTED, SourceReport(SourceId.LANISTA, SyncOutcome.SUCCESS, report.counts), report.finishedAtEpochMs),
        SourceId.TECHNOGYM to ServiceUi(),
    )

    val weight = WeightReading(81.9, nowMs - 9 * 3_600_000L, "com.example.scale", nowMs)

    /** The overview after a normal sync; [ready] false means Health Connect permissions are missing. */
    fun overview(running: Boolean = false, ready: Boolean = true) = OverviewUi(
        availability = gdn.stieglitz.lanistasync.sync.HealthConnectGateway.Availability.AVAILABLE,
        permissionsOk = ready,
        report = report,
        running = running,
        nextAutoSyncMs = nowMs + 5 * 3_600_000L,
        ledger = ledger,
        windowDays = 30,
        weight = WeightTile.FromHealthConnect(weight),
        today = today,
        nowMs = nowMs,
    )
}
