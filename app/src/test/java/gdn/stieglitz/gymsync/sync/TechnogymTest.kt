package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.DebugSink
import gdn.stieglitz.gymsync.data.IssueKind
import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.LedgerCurve
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.data.Redact
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.TechnogymApi
import gdn.stieglitz.gymsync.data.TechnogymCardioLog.Reading
import gdn.stieglitz.gymsync.data.TechnogymCredentials
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up answers in the shape described in docs/API-TECHNOGYM.md. */
class FakeTechnogym {
    class Workout(val day: Int, val startedOn: String, val exercises: List<String>)

    val requests = mutableListOf<Pair<String, String>>() // last path segment(s), body
    val tokens = mutableListOf<String?>()
    val workouts = linkedMapOf<Int, Workout>()
    val logs = mutableMapOf<String, String>()
    /** Path part -> status, answered instead of the normal response */
    val failing = mutableMapOf<String, Pair<HttpStatusCode, String>>()
    /** true: like the server described by gymsync, which ignores the period and sends the latest 20 */
    var ignoresPeriod = false
    var login = """{"result":"Success","token":"tok|a+b/0=","userContext":{"id":"u1","firstName":"Secretname"},"facilities":[{"url":"demo","isDemo":true},{"url":"mygym","isDemo":false}]}"""
    var loginStatus = HttpStatusCode.OK
    private var issued = 0

    private fun historyItem(id: Int, w: Workout) = """{"id":"x","type":"WorkoutSession","partitionDate":${w.day},"hour":9,"minute":2,"calories":${100 + w.exercises.size},"idCr":$id}"""

    val client = HttpClient(MockEngine { req ->
        val path = req.url.encodedPath
        val body = (req.body as TextContent).text
        requests += path to body
        tokens += req.headers["Authorization"]
        failing.entries.firstOrNull { it.key in path }?.let { return@MockEngine respond(it.value.second, it.value.first) }
        fun number(name: String) = Regex(""""$name":(\d+)""").find(body)!!.groupValues[1].toInt()
        fun ok(data: String) = """{"data":$data,"token":"tok${++issued}","expireIn":3600}"""
        when {
            path.endsWith("/login") -> respond(login, loginStatus)
            path.endsWith("/ActivityHistory") -> {
                val range = number("startDay")..number("endDay")
                val items = workouts.entries.filter { ignoresPeriod || it.value.day in range }.sortedByDescending { it.value.day }.take(20)
                respond(ok("""{"items":[${items.joinToString(",") { historyItem(it.key, it.value) }}]}"""))
            }
            path.endsWith("/GetPerformedWorkoutSessionByIdCr") -> workouts[number("idCr")].let { w ->
                respond(if (w == null) """{"token":"t"}""" else ok("""{"idCr":${number("idCr")},"startedOn":"${w.startedOn}","displayName":"Free training","physicalActivities":[${w.exercises.joinToString(",")}]}"""))
            }
            path.contains("/CardioLog/") -> respond(logs[path.split("/").dropLast(1).last()]?.let(::ok) ?: """{"token":"t"}""")
            else -> respond("", HttpStatusCode.NotFound)
        }
    })

    companion object {
        fun props(vararg p: Pair<String, Number>) = p.joinToString(",") { (n, v) -> """{"physicalProperty":"$n","value":$v,"displayValue":$v,"unitOfMeasureShortString":"u"}""" }

        fun cardio(type: String, doneOn: String, analytics: String, vararg p: Pair<String, Number>, name: String = type) =
            """{"physicalActivityName":"$name","equipmentName":"$name","equipmentType":"$type","isCardio":true,"analyticsId":"$analytics","performedPhysicalActivity":{"id":"p-$analytics","doneOn":"$doneOn","data":{"data":[${props(*p)}],"steps":[]}}}"""

        fun strength(name: String, type: String, doneOn: String, vararg sets: Triple<Int, Double, Int>) =
            """{"physicalActivityName":"$name","equipmentType":"$type","isCardio":false,"performedPhysicalActivity":{"id":"p-$type","doneOn":"$doneOn","data":{"data":[${props("Calories" to 35)}],"steps":[${sets.joinToString(",") { """{"data":[${props("IsoReps" to it.first, "IsoWeight" to it.second, "RestTime" to it.third)}]}""" }}]}}}"""

        /** One sample per row: time, then one value per channel */
        fun log(channels: List<String>, rows: List<List<Number?>>, hr: List<Pair<Int, Int>> = emptyList()) =
            """{"equipmentType":"X","data":[],"analitics":{"descriptor":[${channels.mapIndexed { i, c -> """{"i":$i,"pr":{"name":"$c"}}""" }.joinToString(",")}],""" +
                """"samples":[${rows.joinToString(",") { """{"t":${it[0]},"vs":[${it.drop(1).joinToString(",")}]}""" }}],"hr":[${hr.joinToString(",") { """{"t":${it.first},"hr":${it.second}}""" }}]}}"""
    }
}

class TechnogymTest {
    private val server = FakeTechnogym()
    private val health = FakeHealth()
    private val storage = FakeStorage().apply {
        tokens.clear()
        tokens[SourceId.TECHNOGYM] = LanistaApi.json.encodeToString(TechnogymCredentials("me@example.org", "p\"w"))
    }
    private val logged = StringBuilder()
    private val debug = object : DebugSink {
        override fun log(category: DebugCategory, message: String, detail: String?, error: Boolean) { logged.append(message).append('\n').append(detail).append('\n') }
    }
    private val api = TechnogymApi(server.client, pauseMillis = 0, debug = debug)
    private val engine = SyncEngine(listOf(TechnogymSource(api, storage)), storage, health, ZoneId.of("Europe/Berlin"),
        Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneId.of("UTC")), debug)
    private inline fun <reified T : Record> written() = health.upserted.filterIsInstance<T>()
    private val state get() = storage.states.getValue(SourceId.TECHNOGYM)

    private fun stepper() {
        server.workouts[7] = FakeTechnogym.Workout(20261215, "2026-12-15 09:00:00 +01:00", listOf(
            FakeTechnogym.cardio("Climb", "2026-12-15 09:10:00 +01:00", "a1", "Duration" to 600, "Calories" to 120, "AvgPower" to 150, "AvgHr" to 130, "MaxHr" to 150, "Oddity" to 7),
        ))
        server.logs["a1"] = FakeTechnogym.log(listOf("Spm", "Power", "Level", "Floors", "VDistance"),
            listOf(listOf(0, 60, 100, 5, 0, 0), listOf(300, 90, 200, 9, 20, 60), listOf(599, 90, 200, 9, 41, 123)),
            hr = listOf(1 to 110, 2 to -1, 300 to 150))
    }

    @Test fun `a stepper brings heart rate, power, steps per minute, ascent and floors`() = runTest {
        stepper()
        assertNull(engine.run(30).error)
        val session = written<ExerciseSessionRecord>().single()
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE, session.exerciseType)
        assertEquals("technogym-session-7-1", session.metadata.clientRecordId)
        assertEquals(Instant.parse("2026-12-15T08:00:00Z"), session.startTime)
        assertEquals(Instant.parse("2026-12-15T08:10:00Z"), session.endTime)
        assertEquals(listOf(110L, 150L), written<HeartRateRecord>().single().samples.map { it.beatsPerMinute })
        assertEquals(session.startTime.plusSeconds(300), written<HeartRateRecord>().single().samples[1].time)
        assertEquals(listOf(100.0, 200.0, 200.0), written<PowerRecord>().single().samples.map { it.power.inWatts })
        assertEquals(listOf(60.0, 90.0, 90.0), written<StepsCadenceRecord>().single().samples.map { it.rate })
        assertEquals(123.0, written<ElevationGainedRecord>().single().elevation.inMeters, 0.01)
        assertEquals(41.0, written<FloorsClimbedRecord>().single().floors, 0.01)
        assertEquals(120.0, written<ActiveCaloriesBurnedRecord>().single().energy.inKilocalories, 0.01)

        val entry = storage.ledger.days.getValue("TECHNOGYM/7")
        val metrics = entry.exercises.single().metrics.associateBy { it.kind }
        assertEquals("spm", metrics.getValue(MetricKind.CADENCE).unit)
        assertEquals(7.0, metrics.getValue(MetricKind.LEVEL).avg!!, 0.05)
        assertEquals("Oddity", metrics.getValue(MetricKind.OTHER).name)
        assertTrue(entry.issues.any { it.kind == IssueKind.MACHINE_VALUES_IN_NOTES })
        assertTrue(session.notes!!, "Level" in session.notes!!)
    }

    @Test fun `treadmill speed is written only if it matches the distance, incline goes into the notes`() = runTest {
        fun run(meters: Int) = FakeTechnogym.Workout(20261215, "2026-12-15 09:00:00 +01:00", listOf(
            FakeTechnogym.cardio("Run", "2026-12-15 10:00:00 +01:00", "a1", "Duration" to 3600, "HDistance" to meters)))
        server.logs["a1"] = FakeTechnogym.log(listOf("Speed", "Grade"), listOf(listOf(0, 10, 0), listOf(1800, 10, 4)))
        server.workouts[1] = run(10_000)
        engine.run(30)
        val session = written<ExerciseSessionRecord>().single()
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL, session.exerciseType)
        assertEquals(10.0, written<SpeedRecord>().single().samples.first().speed.inKilometersPerHour, 0.01)
        assertEquals(10_000.0, written<DistanceRecord>().single().distance.inMeters, 0.1)
        assertTrue(session.notes!!, "2 % / max. 4 %" in session.notes!!)

        health.upserted.clear()
        server.workouts[1] = run(2_800) // as if the channel were in m/s
        engine.run(30, force = true)
        assertTrue(written<SpeedRecord>().isEmpty())
        assertTrue(storage.ledger.days.getValue("TECHNOGYM/1").issues.any { it.kind == IssueKind.SPEED_IMPLAUSIBLE })
        assertTrue(health.deleted.any { it.first == SpeedRecord::class && it.second == "technogym-speed-1-1" })
    }

    @Test fun `bike and strength in one visit become two sessions that do not overlap`() = runTest {
        server.workouts[3] = FakeTechnogym.Workout(20261215, "2026-12-15 09:02:02 +01:00", listOf(
            FakeTechnogym.cardio("UprightBike", "2026-12-15 09:22:02 +01:00", "a1", "Duration" to 1200),
            FakeTechnogym.strength("Press", "SelectorizedShoulderPress", "2026-12-15 09:29:41 +01:00", Triple(12, 54.76, 65), Triple(10, 54.76, 58)),
            FakeTechnogym.strength("Leg press", "SelectorizedLegPress", "2026-12-15 09:35:00 +01:00", Triple(13, 220.0, 49)),
        ))
        server.logs["a1"] = FakeTechnogym.log(listOf("Rpm"), listOf(listOf(0, 89)))
        engine.run(30)
        val (bike, strength) = written<ExerciseSessionRecord>().sortedBy { it.startTime }
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY, bike.exerciseType)
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, strength.exerciseType)
        assertEquals(bike.endTime, strength.startTime)
        assertEquals(1, written<CyclingPedalingCadenceRecord>().size)
        assertEquals(listOf(ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS, ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS,
            ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS), strength.segments.map { it.segmentType })
        assertEquals(listOf(12, 10, 13), strength.segments.map { it.repetitions })
        assertTrue(strength.segments.zipWithNext().all { (a, b) -> a.endTime <= b.startTime })
        assertEquals(1, storage.ledger.days.getValue("TECHNOGYM/3").moreSessions.size)

        // Only the bike is left: the second session has to go
        server.workouts[3] = FakeTechnogym.Workout(20261215, "2026-12-15 09:02:02 +01:00", server.workouts.getValue(3).exercises.take(1))
        engine.run(30)
        assertTrue(health.deleted.toString(), health.deleted.contains(ExerciseSessionRecord::class to "technogym-session-3-2"))
        assertFalse(health.deleted.contains(ExerciseSessionRecord::class to "technogym-session-3-1"))
    }

    @Test fun `series without permission are left out and do not stop the sync`() = runTest {
        stepper()
        health.denied += setOf(HeartRateRecord::class, PowerRecord::class)
        assertNull(engine.run(30).error)
        assertEquals(1, written<ExerciseSessionRecord>().size)
        assertEquals(1, written<StepsCadenceRecord>().size)
        assertFalse(state.extras.getValue("7").any { it.startsWith("heartRate") || it.startsWith("power") })
    }

    @Test fun `deleted workouts and a reset remove every record`() = runTest {
        stepper()
        engine.run(30)
        val all = health.upserted.map { it::class to it.metadata.clientRecordId }.toSet()
        server.workouts.clear()
        engine.run(30)
        assertEquals(all, health.deleted.toSet())
        assertTrue(state.extras.isEmpty() && state.days.isEmpty())

        health.deleted.clear()
        stepper()
        engine.run(30)
        assertEquals(all.size, engine.purge())
        assertEquals(all, health.deleted.toSet())
    }

    @Test fun `a full list that ignores the period does not delete older workouts`() = runTest {
        server.ignoresPeriod = true
        fun workout(day: Int) = FakeTechnogym.Workout(day, "2026-12-01 09:00:00 +01:00", listOf(
            FakeTechnogym.strength("Leg press", "SelectorizedLegPress", "2026-12-01 09:10:00 +01:00", Triple(10, 100.0, 60))))
        for (i in 1..12) server.workouts[i] = workout(20261200 + i)
        engine.run(90)
        for (i in 21..36) server.workouts[i] = workout(20261200 + minOf(i - 20, 16))
        health.deleted.clear()
        assertNull(engine.run(90).error)
        assertTrue("deleted ${health.deleted}", health.deleted.isEmpty())
    }

    @Test fun `long periods are asked for in parts`() = runTest {
        server.workouts[1] = FakeTechnogym.Workout(20261005, "2026-10-05 09:00:00 +02:00", listOf(
            FakeTechnogym.strength("Leg press", "SelectorizedLegPress", "2026-10-05 09:10:00 +02:00", Triple(10, 100.0, 60))))
        engine.run(90)
        assertEquals(3, server.requests.count { "ActivityHistory" in it.first })
        assertEquals(1, written<ExerciseSessionRecord>().size)
    }

    @Test fun `more workouts in a month than fit into one answer are all found`() = runTest {
        for (i in 1..28) server.workouts[i] = FakeTechnogym.Workout(20261100 + i, "2026-11-01 09:00:00 +01:00", listOf(
            FakeTechnogym.strength("Leg press", "SelectorizedLegPress", "2026-11-01 09:10:00 +01:00", Triple(10, 100.0, 60))))
        engine.run(90)
        assertEquals(28, state.days.size)
        engine.run(90)
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `readings keep their time if the machine started before the visit`() = runTest {
        stepper()
        val w = server.workouts.getValue(7)
        server.workouts[7] = FakeTechnogym.Workout(w.day, "2026-12-15 09:04:00 +01:00", w.exercises)
        engine.run(30)
        val power = written<PowerRecord>().single()
        assertEquals(Instant.parse("2026-12-15T08:04:00Z"), power.startTime)
        assertEquals(listOf("2026-12-15T08:05:00Z", "2026-12-15T08:09:59Z").map(Instant::parse), power.samples.map { it.time })
    }

    @Test fun `a performed exercise without a time is skipped, not deleted`() = runTest {
        stepper()
        engine.run(30)
        val w = server.workouts.getValue(7)
        server.workouts[7] = FakeTechnogym.Workout(w.day, w.startedOn, w.exercises.map { it.replace("doneOn", "finished") })
        assertEquals(1, engine.run(30, force = true).total!!.daysSkipped)
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `a permission granted later adds what was left out`() = runTest {
        stepper()
        health.denied += PowerRecord::class
        engine.run(30)
        assertEquals(0, engine.run(30).total!!.daysWritten)
        health.denied.clear()
        engine.run(30)
        assertEquals(1, written<PowerRecord>().size)
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `a rejection without a JSON body is recognised`() = runTest {
        stepper()
        server.failing["CardioLog"] = HttpStatusCode.Unauthorized to ""
        assertTrue(engine.run(30).error is IOException)
        server.failing["/login"] = HttpStatusCode.Unauthorized to "<html>"
        assertTrue(engine.run(30).error is AuthExpiredException)
    }

    @Test fun `an unreadable stored login never shows its content`() = runTest {
        storage.tokens[SourceId.TECHNOGYM] = """{"email":"me@example.org","password":"hunter2""""
        val e = engine.run(30).error!!
        assertTrue(e is AuthExpiredException)
        assertFalse("hunter2" in logged.toString() + e.stackTraceToString())
    }

    @Test fun `a workout the server cannot deliver is skipped and retried, the rest is transferred`() = runTest {
        stepper()
        server.workouts[8] = FakeTechnogym.Workout(20261214, "2026-12-14 09:00:00 +01:00", listOf(
            FakeTechnogym.strength("Leg press", "SelectorizedLegPress", "2026-12-14 09:10:00 +01:00", Triple(10, 100.0, 60))))
        server.failing["ActivityHistory"] = HttpStatusCode.OK to """{"data":{"items":[{"type":"WorkoutSession","partitionDate":20261215,"idCr":99},{"type":"WorkoutSession","partitionDate":20261214,"idCr":8}]}}"""
        val r = engine.run(30)
        assertNull(r.error)
        assertEquals(1, r.total!!.daysSkipped)
        assertEquals(setOf("8"), state.days.keys)
        server.failing.clear()
        engine.run(30)
        assertEquals(setOf("7", "8"), state.days.keys)
    }

    @Test fun `a failed cardio log is fetched again on the next run`() = runTest {
        stepper()
        for (status in listOf(HttpStatusCode.InternalServerError, HttpStatusCode.NotFound)) {
            server.failing["CardioLog"] = status to """{"errors":[{"type":"x"}]}"""
            assertEquals(1, engine.run(30).total!!.daysWritten)
            assertTrue(written<PowerRecord>().isEmpty())
        }
        server.failing.clear()
        engine.run(30)
        assertEquals(1, written<PowerRecord>().size)
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `a machine without a log is transferred from its summary`() = runTest {
        stepper()
        server.logs.clear()
        assertNull(engine.run(30).error)
        assertTrue(written<PowerRecord>().isEmpty())
        assertTrue("150 W" in written<ExerciseSessionRecord>().single().notes!!)
    }

    @Test fun `a rejected session ends the run, keeps the login and does not lose series`() = runTest {
        stepper()
        server.failing["CardioLog"] = HttpStatusCode.OK to """{"errors":[{"field":"TokenNotValid"}]}"""
        assertTrue(engine.run(30).error is IOException)
        assertNotNull(storage.tokens[SourceId.TECHNOGYM])
        assertTrue(SourceId.TECHNOGYM !in storage.states)
    }

    @Test fun `an answer without data deletes nothing`() = runTest {
        stepper()
        engine.run(30)
        server.failing["ActivityHistory"] = HttpStatusCode.OK to """{"token":"x"}"""
        assertNotNull(engine.run(30).error)
        server.failing["ActivityHistory"] = HttpStatusCode.OK to """{"data":{}}"""
        assertNotNull(engine.run(30).error)
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `wrong password and second factor log out`() = runTest {
        for ((status, body) in listOf(
            HttpStatusCode.Unauthorized to """{"result":"UsernameOrPasswordNotValid"}""",
            HttpStatusCode.OK to """{"result":"MfaRequired"}""",
        )) {
            storage.tokens[SourceId.TECHNOGYM] = LanistaApi.json.encodeToString(TechnogymCredentials("a", "b"))
            server.loginStatus = status; server.login = body
            assertTrue(engine.run(30).error is AuthExpiredException)
            assertNull(storage.tokens[SourceId.TECHNOGYM])
        }
    }

    @Test fun `every answer renews the token, demo gyms are ignored`() = runTest {
        stepper()
        engine.run(30)
        assertEquals(listOf(null, "Bearer tok|a+b/0=", "Bearer tok1", "Bearer tok2"), server.tokens)
        assertTrue(server.requests.drop(1).all { it.first.startsWith("/mygym/Training/") })
    }

    @Test fun `neither credentials, tokens nor names reach the log`() = runTest {
        stepper()
        engine.run(30)
        val log = logged.toString()
        listOf("me@example.org", "p\\\"w", "p\"w", "tok|a", "tok1", "Secretname").forEach { assertFalse(it, it in log) }
        assertEquals("Bearer REDACTED", Redact.text("Bearer ab|c+d/e=="))
        assertFalse("p\"w" in TechnogymCredentials("me", "p\"w").toString())
    }

    @Test fun `curves are stored with the metrics and break where the strap lost contact`() = runTest {
        stepper()
        engine.run(30)
        val metrics = storage.ledger.days.getValue("TECHNOGYM/7").exercises.single().metrics.associateBy { it.kind }
        val power = metrics.getValue(MetricKind.POWER).curve!!
        assertEquals(600L, power.seconds)
        assertEquals(List(60) { 100.0 } + List(60) { 200.0 }, power.values)
        val hr = metrics.getValue(MetricKind.HEART_RATE).curve!!.values
        assertEquals(110.0, hr.first()!!, 0.0)
        assertTrue(hr.subList(1, 60).all { it == null })
        assertTrue(hr.drop(60).all { it == 150.0 })
        assertNull(metrics.getValue(MetricKind.OTHER).curve)
        // The curve survives the file
        val ledger = LanistaApi.json.decodeFromString<Ledger>(LanistaApi.json.encodeToString(storage.ledger))
        assertEquals(storage.ledger, ledger)
    }

    @Test fun `a curve keeps the peak and leaves out implausible readings`() {
        val r = (0 until 1200).map { Reading(it.toDouble(), if (it == 605) 400.0 else if (it in 300..329) 65535.0 else 100.0) }
        val c = TechnogymMapper.curve(r, 1200, 0.0..3000.0, emptyList())!!.values
        assertEquals(120, c.size)
        assertEquals(400.0, c[60]!!, 0.0)
        assertEquals(listOf(100.0, null, null, null, 100.0), c.subList(29, 34))
        assertNull("one reading is no course", TechnogymMapper.curve(r.take(1), 1200, null, emptyList()))
        assertEquals("one point per second at most", 5, TechnogymMapper.curve(r, 5, null, emptyList())!!.values.size)
    }

    @Test fun `after the update workouts are written once more to get their curves`() = runTest {
        stepper()
        engine.run(30)
        val old = storage.ledger.days.mapValues { (_, d) -> d.copy(exercises = d.exercises.map { e -> e.copy(metrics = e.metrics.map { it.copy(curve = null) }) }) }
        storage.ledger = Ledger(old, version = 2)
        assertEquals(1, engine.run(30).total!!.daysWritten)
        assertNotNull(storage.ledger.days.getValue("TECHNOGYM/7").exercises.single().metrics.first { it.kind == MetricKind.POWER }.curve)
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `what fails during the update is tried again, and nothing gets lost meanwhile`() = runTest {
        stepper()
        for ((path, day) in listOf("GetPerformedWorkoutSessionByIdCr" to 20261215, "CardioLog" to 20261201)) {
            storage.ledger = Ledger(); storage.states.clear(); server.failing.clear()
            // Older than the days on which a missing log is tried again anyway
            server.workouts[7] = FakeTechnogym.Workout(day, "2026-12-15 09:00:00 +01:00", server.workouts.getValue(7).exercises)
            engine.run(30)
            val before = storage.ledger.days
            storage.ledger = Ledger(before, version = 2)
            server.failing[path] = HttpStatusCode.InternalServerError to ""
            assertEquals(path, 0, engine.run(30).total!!.daysWritten)
            assertEquals(path, before, storage.ledger.days)
            server.failing.clear()
            assertEquals(path, 1, engine.run(30).total!!.daysWritten)
            assertEquals(path, 0, engine.run(30).total!!.daysWritten)
        }
    }

    @Test fun `the speed curve has the unit of the summary or is left out`() = runTest {
        server.logs["a1"] = FakeTechnogym.log(listOf("Speed"), listOf(listOf(0, 10), listOf(1800, 10)))
        suspend fun curve(vararg p: Pair<String, Number>): LedgerCurve? {
            server.workouts[1] = FakeTechnogym.Workout(20261215, "2026-12-15 09:00:00 +01:00", listOf(
                FakeTechnogym.cardio("Run", "2026-12-15 10:00:00 +01:00", "a1", "Duration" to 3600, *p)))
            engine.run(30, force = true)
            return storage.ledger.days.getValue("TECHNOGYM/1").exercises.single().metrics.single { it.kind == MetricKind.SPEED }.curve
        }
        assertEquals(10.0, curve("AvgSpeed" to 10.1)!!.values.first()!!, 0.0)
        assertEquals("miles", 6.2, curve("AvgSpeed" to 6.2)!!.values.first()!!, 0.0)
        assertNull("metres per second", curve("AvgSpeed" to 36))
        assertNotNull(curve("HDistance" to 10_000))
        assertNull(curve("HDistance" to 2_800))
        assertNull("nothing to compare with", curve())
    }

    @Test fun `heart rate from the channel is not cut by the unusable list`() = runTest {
        stepper()
        server.logs["a1"] = FakeTechnogym.log(listOf("Hr", "Power"), listOf(listOf(0, 120, 100), listOf(300, 130, 65535)), hr = (0..599 step 5).map { it to -1 })
        engine.run(30)
        val metrics = storage.ledger.days.getValue("TECHNOGYM/7").exercises.single().metrics.associateBy { it.kind }
        assertEquals(List(60) { 120.0 } + List(60) { 130.0 }, metrics.getValue(MetricKind.HEART_RATE).curve!!.values)
        assertEquals("not the faulty reading", 100.0, metrics.getValue(MetricKind.POWER).max!!, 0.0)
    }

    @Test fun `Lanista has no curves and is not rewritten for them`() {
        val days = SourceId.entries.map { LedgerDay("2026-12-15", LedgerStatus.SYNCED, 0, emptyList(), source = it) }.associateBy { it.id }
        assertEquals(setOf(SourceId.TECHNOGYM), Ledger(days, version = 2).outdatedSources())
        assertEquals(SourceId.entries.toSet(), Ledger(days, version = 1).outdatedSources())
    }

    @Test fun `averages are weighted by time and ignore standstill`() {
        val r = listOf(Reading(0.0, 100.0), Reading(10.0, 200.0), Reading(40.0, 0.0))
        assertEquals(175.0, TechnogymMapper.average(r, 60, zeroCounts = false)!!, 0.01)
        assertEquals(700.0 / 6.0, TechnogymMapper.average(r, 60, zeroCounts = true)!!, 0.01)
        assertNull(TechnogymMapper.average(emptyList(), 60, zeroCounts = true))
    }

    @Test fun `large series are split over several Health Connect calls`() = runTest {
        stepper()
        engine.run(30)
        val power = written<PowerRecord>().single()
        val big = PowerRecord(power.startTime, null, power.endTime, null, List(3000) { power.samples[0] }, power.metadata)
        assertEquals(listOf(1, 1, 1), HealthConnectGateway.chunks(listOf(big, big, big)).map { it.size })
        assertEquals(listOf(500, 100), HealthConnectGateway.chunks(List(600) { written<DistanceRecord>().firstOrNull() ?: written<ExerciseSessionRecord>().single() }).map { it.size })
    }
}
