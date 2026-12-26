package gdn.stieglitz.lanistasync.sync

import androidx.health.connect.client.records.ExerciseSegment
import gdn.stieglitz.lanistasync.data.IssueKind
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import gdn.stieglitz.lanistasync.data.AuthExpiredException
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.SyncState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.reflect.KClass

/** Synthetic responses in the shape of the live responses from 2026-12-16 (see docs/API.md). */
class FakeLanista {
    val calls = mutableListOf<Pair<String, String>>() // operation, authorization
    var days = mutableMapOf(
        "2026-12-15" to listOf(
            """{"id":"9001","execution_date":"1797355800000","last_change":"1797355920000","formated_date":"2026-12-15","weight":60,"intensity_unit":0,"repetitions":12,"round":12,"training_unit":0,"exercise_id":"1-101","isEndurance":false}""",
            """{"id":"9002","execution_date":"1797355800000","last_change":"1797356040000","formated_date":"2026-12-15","weight":62.5,"intensity_unit":0,"repetitions":12,"round":12,"training_unit":0,"exercise_id":"1-101","isEndurance":false}""",
        ),
        "2026-12-10" to listOf(
            """{"id":"9100","execution_date":"1796882400000","last_change":"1796882500000","formated_date":"2026-12-10","weight":4.2,"intensity_unit":2,"repetitions":20,"round":null,"training_unit":2,"exercise_id":"1-303","isEndurance":true}""",
        ),
    )
    var weights = """[{"id":"w1","value":82.4,"record_date":"2026-12-14"}]"""
    var authExpired = false

    private fun timelineItem(day: String) =
        """{"key":"$day","day":"$day","startDate":"$day","endDate":"$day","sets":${days[day]!!.size},"days":1,"workouts":1,"weight":0,"cardio":0,"cardioSeconds":0,"muscles":[1]}"""

    val client = HttpClient(MockEngine { req ->
        val body = LanistaApi.json.parseToJsonElement((req.body as TextContent).text).jsonObject
        val op = body["operationName"]!!.jsonPrimitive.content
        val vars = body["variables"]!!.jsonObject
        calls += op to (req.headers["authorization"] ?: "")
        val payload = if (authExpired && op != "Login") """{"errors":[{"message":"jwt expired"}]}""" else when (op) {
            "Login" -> """{"data":{"login":{"token":"T"}}}"""
            "ProtocollTimeline" -> if (vars["cursor"] == null) {
                val items = days.keys.sortedDescending().joinToString(",") { timelineItem(it) }
                """{"data":{"protocollTimeline":{"items":[$items],"nextCursor":"c2","hasMore":true}}}"""
            } else {
                """{"data":{"protocollTimeline":{"items":[{"key":"2026-10-01","day":"2026-10-01","sets":3,"muscles":[]}],"nextCursor":"c3","hasMore":true}}}"""
            }
            "ProtocollDayDetails" -> {
                val d = vars["date"]!!.jsonPrimitive.content
                """{"data":{"protocollDayDetails":{"date":"$d","protocolls":[${days[d].orEmpty().joinToString(",")}]}}}"""
            }
            "Exercise" -> {
                val id = vars["exerciseId"]!!.jsonPrimitive.content
                val name = if (id == "1-101") "Bankdrücken" else "Laufband"
                """{"data":{"exercise":{"id":"$id","name":"$name","muscle":1,"isCardio":false}}}"""
            }
            "Measurements" -> """{"data":{"measurements":{"weights":$weights}}}"""
            else -> """{"errors":[{"message":"unbekannt $op"}]}"""
        }
        respond(payload, headers = headersOf(HttpHeaders.ContentType, "application/json"))
    }) { install(ContentNegotiation) { json(LanistaApi.json) } }
}

/** [token], [state] and [names] are Lanista's; other sources have their own maps. */
class FakeStorage : SyncStorage {
    val tokens = mutableMapOf(SourceId.LANISTA to "T")
    val states = mutableMapOf<SourceId, SyncState>()
    val allNames = mutableMapOf<SourceId, Map<String, String>>()
    val token get() = tokens[SourceId.LANISTA]
    val state get() = states[SourceId.LANISTA] ?: SyncState()
    val names get() = allNames[SourceId.LANISTA].orEmpty()
    val choices = mutableMapOf<String, gdn.stieglitz.lanistasync.data.DuplicateChoice>()
    override suspend fun duplicateChoices() = choices
    override suspend fun token(source: SourceId) = tokens[source]
    override suspend fun clearToken(source: SourceId) { tokens.remove(source) }
    override suspend fun syncState(source: SourceId) = states[source] ?: SyncState()
    /** Stops the run at the n-th save of holdDuplicates (marker, ledger, state), as if the app was closed; 0 = never */
    var stopAtDuplicateSave = 0
    private fun stopIf(save: Int, isIt: Boolean) {
        if (isIt && stopAtDuplicateSave == save) throw kotlinx.coroutines.CancellationException("closed")
    }
    override suspend fun saveSyncState(source: SourceId, state: SyncState) {
        stopIf(1, state.days.any { it.value == "deleting" })
        stopIf(3, (state.held - syncState(source).held.keys).isNotEmpty())
        states[source] = state
    }
    override suspend fun exerciseNames(source: SourceId) = allNames[source].orEmpty()
    override suspend fun saveExerciseNames(source: SourceId, names: Map<String, String>) { allNames[source] = names }
    var ledger = Ledger()
    override suspend fun ledger() = ledger
    override suspend fun saveLedger(ledger: Ledger) {
        stopIf(2, ledger.days.any { (id, d) -> d.status == LedgerStatus.DUPLICATE && this.ledger.days[id]?.status == LedgerStatus.SYNCED })
        this.ledger = ledger
    }
}

class FakeHealth : HealthWriter {
    /** Types without write permission; delete/upsert on them throws a SecurityException like Health Connect */
    val denied = mutableSetOf<KClass<out Record>>()
    /** If set, upsert waits for it (for the concurrency test) */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Completed as soon as upsert waits at the gate */
    val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
    /** Sessions in order: written (true) or deleted (false) */
    val log = mutableListOf<Pair<String, Boolean>>()
    val upserted = mutableListOf<Record>()
    val deleted = mutableListOf<Pair<KClass<out Record>, String>>()
    override suspend fun upsert(records: List<Record>) {
        gate?.let { entered.complete(Unit); it.await() }
        records.firstOrNull { it::class in denied }?.let { throw SecurityException("kein Schreibrecht: ${it::class.simpleName}") }
        upserted += records
        records.filterIsInstance<ExerciseSessionRecord>().forEach { log += it.metadata.clientRecordId!! to true }
    }
    override suspend fun delete(type: KClass<out Record>, clientRecordIds: List<String>) {
        if (type in denied) throw SecurityException("kein Schreibrecht: ${type.simpleName}")
        clientRecordIds.forEach { deleted += type to it }
        if (type == ExerciseSessionRecord::class) clientRecordIds.forEach { log += it to false }
    }
    override suspend fun canWrite(type: KClass<out Record>) = type !in denied
}

class SyncEngineTest {
    private val lanista = FakeLanista()
    private val storage = FakeStorage()
    private val health = FakeHealth()
    private val clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneId.of("UTC"))
    private val engine = SyncEngine(listOf(LanistaSource(LanistaApi(lanista.client, pauseMillis = 0), storage, "DE")), storage, health,
        ZoneId.of("Europe/Berlin"), clock)

    /** One run with Lanista only; an error of the source fails the test instead of hiding in the result. */
    private suspend fun sync(windowDays: Int, force: Boolean = false, dryRun: Boolean = false, calories: CalorieMode = CalorieMode.Off): SyncResult {
        val r = engine.run(windowDays, force, dryRun, calories)
        r.error?.let { throw it }
        return r.total!!
    }

    @Test fun `first sync writes sessions, distance and weight with bearer token`() = runTest {
        val r = sync(windowDays = 30)
        assertEquals(2, r.daysWritten)
        assertEquals(1, r.weightsWritten)
        assertEquals(2, health.upserted.filterIsInstance<ExerciseSessionRecord>().size)
        assertEquals(1, health.upserted.filterIsInstance<DistanceRecord>().size)
        assertEquals(1, health.upserted.filterIsInstance<WeightRecord>().size)
        assertTrue(lanista.calls.all { it.second == "Bearer T" })
        // page 2 ends before the window: exactly 2 timeline requests
        assertEquals(2, lanista.calls.count { it.first == "ProtocollTimeline" })
        assertEquals(mapOf("1-101" to "Bankdrücken", "1-303" to "Laufband"), storage.names)
    }

    @Test fun `second sync without changes only reads the overview`() = runTest {
        sync(30)
        health.upserted.clear(); lanista.calls.clear()
        val r = sync(30)
        assertEquals(0, r.daysWritten)
        assertEquals(2, r.daysUnchanged)
        assertTrue(health.upserted.isEmpty())
        assertEquals(listOf("ProtocollTimeline", "ProtocollTimeline", "Measurements"), lanista.calls.map { it.first })
    }

    @Test fun `deleted day and weight in Lanista are deleted in Health Connect`() = runTest {
        sync(30)
        lanista.days.remove("2026-12-10")
        lanista.weights = "[]"
        val r = sync(30)
        assertEquals(1, r.daysDeleted)
        assertTrue(health.deleted.contains(ExerciseSessionRecord::class to "lanista-day-2026-12-10"))
        assertTrue(health.deleted.contains(DistanceRecord::class to "lanista-dist-9100"))
        assertTrue(health.deleted.contains(WeightRecord::class to "lanista-weight-w1"))
        assertTrue("2026-12-10" !in storage.state.days)
    }

    @Test fun `days outside the window are left alone`() = runTest {
        sync(30)
        health.deleted.clear()
        sync(windowDays = 3) // Dec 14 to 16: Dec 10 drops out but must not be deleted
        assertTrue(health.deleted.isEmpty())
        assertTrue("2026-12-10" in storage.state.days)
    }

    @Test fun `expired token logs out`() = runTest {
        lanista.authExpired = true
        runCatching { sync(30) }.exceptionOrNull().let { assertTrue(it is AuthExpiredException) }
        assertNull(storage.token)
    }

    @Test fun `login sends no authorization header`() = runTest {
        val token = LanistaApi(lanista.client, pauseMillis = 0).login("a@b.c", "x")
        assertEquals("T", token)
        assertEquals("Login" to "", lanista.calls.single())
    }
    @Test fun `sync fills the ledger with both sides`() = runTest {
        sync(30)
        val day = storage.ledger.days.getValue("2026-12-15")
        assertEquals(LedgerStatus.SYNCED, day.status)
        assertEquals("Bankdrücken", day.exercises.single().name)
        assertEquals(ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS, day.exercises.single().segment)
        assertEquals(0, day.exercises.single().sets.first().trainingUnit)
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, day.hc!!.type)
        assertEquals(2, day.exercises.sumOf { it.sets.size })
        assertEquals(12 * 60.0 + 12 * 62.5, day.exercises.sumOf { it.volumeKg }, 0.001)
        assertEquals("lanista-day-2026-12-15", day.hc.clientRecordId)
        assertEquals(2, day.hc.segments.size)
        assertTrue(day.issues.any { it.kind == IssueKind.LOAD_IN_NOTES })
        assertEquals(Ledger.CURRENT_VERSION, storage.ledger.version)
        val cardio = storage.ledger.days.getValue("2026-12-10")
        assertEquals(4200.0, cardio.hc!!.distanceMeters, 0.001)
        assertEquals(LedgerStatus.SYNCED, storage.ledger.weights.getValue("w1").status)
    }

    @Test fun `deleted day stays in ledger marked as deleted`() = runTest {
        sync(30)
        lanista.days.remove("2026-12-10")
        sync(30)
        assertEquals(LedgerStatus.DELETED, storage.ledger.days.getValue("2026-12-10").status)
    }

    @Test fun `dry run reads everything but writes nothing`() = runTest {
        val r = sync(30, dryRun = true)
        assertTrue(health.upserted.isEmpty())
        assertTrue(health.deleted.isEmpty())
        assertEquals(SyncState(), storage.state)
        assertEquals(Ledger(), storage.ledger)
        assertEquals(2, r.preview!!.days.size)
        assertTrue(r.preview.days.values.all { it.status == LedgerStatus.PREVIEW })
        assertEquals("T", storage.token)
    }

    @Test fun `dry run after sync still shows all days`() = runTest {
        sync(30)
        val r = sync(30, dryRun = true)
        assertEquals(2, r.preview!!.days.size)
    }

    @Test fun `debug log never contains token or password`() = runTest {
        val log = mutableListOf<String>()
        val sink = object : gdn.stieglitz.lanistasync.data.DebugSink {
            override fun log(category: gdn.stieglitz.lanistasync.data.DebugCategory, message: String, detail: String?, error: Boolean) {
                log += message + "\n" + (detail ?: "")
            }
        }
        val api = LanistaApi(lanista.client, pauseMillis = 0, debug = sink)
        api.login("a@b.c", "geheim123")
        assertNull(SyncEngine(listOf(LanistaSource(api, storage, "DE")), storage, health, ZoneId.of("Europe/Berlin"), clock, sink).run(30).error)
        assertTrue(log.isNotEmpty())
        assertTrue(log.none { "geheim123" in it })
        assertTrue(log.none { "\"token\":\"T\"" in it })
    }

    @Test fun `jwt claims are decoded without signature`() {
        // {"userId":7,"exp":1}
        val claims = LanistaApi.jwtClaims("eyJhbGciOiJIUzI1NiJ9.eyJ1c2VySWQiOjcsImV4cCI6MX0.c2ln")
        assertEquals("7", claims["userId"])
        assertEquals("1", claims["exp"])
    }
    private val w = gdn.stieglitz.lanistasync.data.WeightReading(82.4, 0L, "com.example.scale", 0L)

    @Test fun `calories are conservative - active time caps rests and result is floored`() {
        // 2 sets of 45 s, 75 s rest: 165 s active; (3.0 - 1) x 82.4 kg x 165/3600 h = 7.55 -> 7
        assertEquals(7.0, Mapper.estimateCalories(165, endurance = false, weightKg = 82.4)!!.kcal, 0.0)
        assertEquals(Mapper.MET_STRENGTH, Mapper.estimateCalories(165, false, 82.4)!!.met, 0.0)
        assertNull(Mapper.estimateCalories(0, false, 82.4))
        assertNull(Mapper.estimateCalories(600, false, 5.0)) // implausible weight
    }

    @Test fun `long gap between sets counts at most three minutes`() {
        val p1 = """{"id":"1","last_change":"1797355920000","formated_date":"2026-12-15","weight":60,"intensity_unit":0,"repetitions":10,"training_unit":0,"exercise_id":"x"}"""
        val p2 = """{"id":"2","last_change":"1797363120000","formated_date":"2026-12-15","weight":60,"intensity_unit":0,"repetitions":10,"training_unit":0,"exercise_id":"x"}"""
        val sets = listOf(p1, p2).map { LanistaApi.json.decodeFromString<gdn.stieglitz.lanistasync.data.Protocoll>(it) }
        val r = Mapper.mapDay("2026-12-15", sets, emptyMap(), ZoneId.of("Europe/Berlin"), 1)!!
        assertEquals(45 + 45 + Mapper.MAX_COUNTED_REST_SECONDS, r.activeSeconds) // 2 h apart, only 180 s counted
    }

    @Test fun `calories on writes one record per day with the estimate in the ledger`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        val kcal = health.upserted.filterIsInstance<ActiveCaloriesBurnedRecord>()
        assertEquals(setOf("lanista-kcal-2026-12-15", "lanista-kcal-2026-12-10"), kcal.map { it.metadata.clientRecordId }.toSet())
        assertEquals(7.0, storage.ledger.days.getValue("2026-12-15").calories!!.kcal, 0.0)
        // endurance: 20 min, (5.0 - 1) x 82.4 x 1/3 h = 109.87 -> 109
        assertEquals(109.0, storage.ledger.days.getValue("2026-12-10").calories!!.kcal, 0.0)
        assertEquals("com.example.scale", storage.ledger.days.getValue("2026-12-10").calories!!.weight.source)
    }

    @Test fun `switching calories on later needs no extra Lanista requests`() = runTest {
        sync(30)
        health.upserted.clear(); lanista.calls.clear()
        sync(30, calories = CalorieMode.On(w))
        assertEquals(listOf("ProtocollTimeline", "ProtocollTimeline", "Measurements"), lanista.calls.map { it.first })
        assertEquals(2, health.upserted.filterIsInstance<ActiveCaloriesBurnedRecord>().size)
        assertEquals(2, health.upserted.size)
        // again: nothing new
        health.upserted.clear()
        sync(30, calories = CalorieMode.On(w))
        assertTrue(health.upserted.isEmpty())
    }

    @Test fun `switching calories off deletes our calorie records`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        sync(30, calories = CalorieMode.Off)
        assertTrue(health.deleted.contains(ActiveCaloriesBurnedRecord::class to "lanista-kcal-2026-12-15"))
        assertTrue(health.deleted.contains(ActiveCaloriesBurnedRecord::class to "lanista-kcal-2026-12-10"))
        assertTrue(storage.state.calories.isEmpty())
        assertNull(storage.ledger.days.getValue("2026-12-15").calories)
    }

    @Test fun `calories on without weight writes and deletes nothing`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        health.upserted.clear(); health.deleted.clear()
        sync(30, force = true, calories = CalorieMode.On(null))
        assertTrue(health.upserted.none { it is ActiveCaloriesBurnedRecord })
        assertTrue(health.deleted.isEmpty())
        assertEquals(2, storage.state.calories.size)
    }
    // ---- Code review findings ----

    @Test fun `forced sync without state reset still deletes days removed in Lanista`() = runTest {
        sync(30)
        lanista.days.remove("2026-12-10")
        sync(30, force = true)
        assertTrue(health.deleted.contains(ExerciseSessionRecord::class to "lanista-day-2026-12-10"))
        assertTrue("2026-12-10" !in storage.state.days)
    }

    @Test fun `purge removes every own record and clears state and ledger`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        val n = engine.purge()
        assertEquals(2 + 1 + 1 + 2, n) // 2 days, 1 distance, 1 weight, 2 calorie records
        assertTrue(health.deleted.contains(ExerciseSessionRecord::class to "lanista-day-2026-12-15"))
        assertTrue(health.deleted.contains(DistanceRecord::class to "lanista-dist-9100"))
        assertTrue(health.deleted.contains(WeightRecord::class to "lanista-weight-w1"))
        assertTrue(health.deleted.contains(ActiveCaloriesBurnedRecord::class to "lanista-kcal-2026-12-10"))
        assertEquals(SyncState(), storage.state)
        assertEquals(Ledger(), storage.ledger)
    }

    @Test fun `redaction survives escaped quotes and backslashes`() {
        val red = gdn.stieglitz.lanistasync.data.Redact.text("""{"email":"a@b.c","password":"ab\"GEHEIM\\","bu":null}""")
        assertTrue(red, "GEHEIM" !in red)
        assertTrue(red, "\"bu\":null" in red) // the rest stays readable
        val tok = gdn.stieglitz.lanistasync.data.Redact.text("""{"data":{"login":{"token":"T\"OKEN"}}}""")
        assertTrue(tok, "OKEN" !in tok)
    }

    @Test fun `login variables are never logged`() = runTest {
        val log = mutableListOf<String>()
        val sink = object : gdn.stieglitz.lanistasync.data.DebugSink {
            override fun log(category: gdn.stieglitz.lanistasync.data.DebugCategory, message: String, detail: String?, error: Boolean) {
                log += message + "\n" + (detail ?: "")
            }
        }
        LanistaApi(lanista.client, pauseMillis = 0, debug = sink).login("person@example.org", "x\"GEHEIM")
        assertTrue(log.none { "GEHEIM" in it || "person@example.org" in it })
    }

    @Test fun `calories off without write permission keeps records and does not fail`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        health.denied += ActiveCaloriesBurnedRecord::class
        health.deleted.clear()
        sync(30, calories = CalorieMode.Off) // must not throw
        assertTrue(health.deleted.none { it.first == ActiveCaloriesBurnedRecord::class })
        assertEquals(2, storage.state.calories.size) // remembered for later
        health.denied.clear()
        sync(30, calories = CalorieMode.Off)
        assertEquals(2, health.deleted.count { it.first == ActiveCaloriesBurnedRecord::class })
        assertTrue(storage.state.calories.isEmpty())
    }

    @Test fun `changed day without weight drops its stale calorie record`() = runTest {
        sync(30, calories = CalorieMode.On(w))
        lanista.days["2026-12-15"] = lanista.days.getValue("2026-12-15") +
            """{"id":"9003","execution_date":"1797355800000","last_change":"1797356160000","formated_date":"2026-12-15","weight":65,"intensity_unit":0,"repetitions":10,"round":12,"training_unit":0,"exercise_id":"1-101","isEndurance":false}"""
        health.deleted.clear()
        sync(30, calories = CalorieMode.On(null))
        assertEquals(listOf(ActiveCaloriesBurnedRecord::class to "lanista-kcal-2026-12-15"), health.deleted)
        assertEquals(setOf("2026-12-10"), storage.state.calories.keys) // the unchanged day keeps its record
        assertNull(storage.ledger.days.getValue("2026-12-15").calories)
    }

    @Test fun `implausible distance is skipped and everything else still syncs`() = runTest {
        lanista.days["2026-12-10"] = listOf(
            """{"id":"9100","execution_date":"1796882400000","last_change":"1796882500000","formated_date":"2026-12-10","weight":5000,"intensity_unit":2,"repetitions":20,"training_unit":2,"exercise_id":"1-303","isEndurance":true}""",
        )
        val r = sync(30)
        assertEquals(2, r.daysWritten)
        assertTrue(health.upserted.none { it is DistanceRecord })
        assertEquals(1, health.upserted.filterIsInstance<WeightRecord>().size)
        assertTrue(storage.ledger.days.getValue("2026-12-10").issues.any {
            it.kind == IssueKind.DISTANCE_IMPLAUSIBLE && it.setId == "9100" && "5000" in it.value.orEmpty()
        })
    }

    @Test fun `ledger from 0_1 makes the next run rewrite the window once`() = runTest {
        sync(30)
        storage.ledger = storage.ledger.copy(version = 1)
        health.upserted.clear()
        sync(30)
        assertTrue("unchanged days are rewritten", health.upserted.any { it is ExerciseSessionRecord })
        assertEquals(Ledger.CURRENT_VERSION, storage.ledger.version)
        health.upserted.clear()
        sync(30)
        assertTrue(health.upserted.isEmpty())
    }

    @Test fun `a preview does not trigger the ledger rewrite`() = runTest {
        sync(30)
        storage.ledger = storage.ledger.copy(version = 1)
        sync(30, dryRun = true)
        assertEquals(1, storage.ledger.version)
    }

    @Test fun `set without any date falls back to the timeline day`() {
        val p = LanistaApi.json.decodeFromString<gdn.stieglitz.lanistasync.data.Protocoll>(
            """{"id":"1","weight":60,"intensity_unit":0,"repetitions":10,"training_unit":0,"exercise_id":"x"}""")
        val r = Mapper.mapDay("2026-12-15", listOf(p), emptyMap(), ZoneId.of("Europe/Berlin"), 1)!!
        assertEquals(Instant.parse("2026-12-15T11:00:00Z"), r.session.startTime) // 12:00 in Berlin
    }

    @Test fun `absurd set duration is capped`() {
        val p = LanistaApi.json.decodeFromString<gdn.stieglitz.lanistasync.data.Protocoll>(
            """{"id":"1","formated_date":"2026-12-15","weight":0,"intensity_unit":0,"repetitions":1000,"training_unit":3,"exercise_id":"x","isEndurance":true}""")
        val r = Mapper.mapDay("2026-12-15", listOf(p), emptyMap(), ZoneId.of("Europe/Berlin"), 1)!!
        assertEquals(Mapper.MAX_SET_SECONDS, java.time.Duration.between(r.session.startTime, r.session.endTime).seconds)
        val issue = r.warnings.single()
        assertEquals(IssueKind.DURATION_CAPPED, issue.kind)
        assertEquals("1000 h", issue.value)
    }

    @Test fun `concurrent runs are serialized`() = runTest {
        sync(30) // initial state
        lanista.days.remove("2026-12-10")
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        health.gate = gate
        lanista.days["2026-12-15"] = lanista.days.getValue("2026-12-15").take(1) // day changed -> upsert waits
        lanista.calls.clear()
        val first = async(kotlinx.coroutines.Dispatchers.Default) { sync(30) }
        health.entered.await() // first run is now stuck writing and holds the lock
        val callsWhileBlocked = lanista.calls.size
        val second = async(kotlinx.coroutines.Dispatchers.Default) { sync(30) }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        assertEquals("second run must not start before the first finishes", callsWhileBlocked, lanista.calls.size)
        health.gate = null
        gate.complete(Unit)
        first.await(); second.await()
        assertTrue("2026-12-10" !in storage.state.days)
        assertTrue(lanista.calls.size > callsWhileBlocked)
    }
}
