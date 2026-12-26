package gdn.stieglitz.gymsync.sync

import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.SourceId
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * A service the app reads trainings from. Everything that differs between services lives behind
 * this interface; [SyncEngine] does the rest (change detection, writing, deleting, calories).
 *
 * The record IDs identify our own records in Health Connect and must never change, see AGENTS.md.
 */
interface TrainingSource {
    val id: SourceId

    /** null if the user is not logged in to this service */
    suspend fun connect(): SourceSession?

    /** Called when the service rejected the login ([gdn.stieglitz.gymsync.data.AuthExpiredException]) */
    suspend fun logout()

    fun sessionId(key: String): String
    fun calorieId(key: String): String
    fun weightId(id: String): String
}

/** One logged-in run against a service. */
interface SourceSession {
    /** Successful requests so far */
    val requests: Int

    suspend fun overview(start: LocalDate, end: LocalDate): SourceOverview
    suspend fun fetch(item: OverviewItem): RawWorkout
    suspend fun weights(): List<SourceWeight>
}

/**
 * What the service lists for the requested period.
 *
 * A workout that is missing here is deleted from Health Connect, but only from [coveredFrom] on.
 * If older workouts could not be listed, [coveredFrom] must say so. If the answer cannot be
 * understood, throw: an empty list means "the user deleted everything".
 */
data class SourceOverview(val items: List<OverviewItem>, val coveredFrom: LocalDate)

/** @property key identifies the workout within its source: the day for Lanista, else an ID of the service */
data class OverviewItem(
    val key: String,
    /** YYYY-MM-DD */
    val day: String,
    /** Changes whenever the workout changes; the details are only fetched then */
    val signature: String,
)

/**
 * A fetched workout. Mapping is a separate step, so the engine can skip a workout with broken
 * data (IllegalArgumentException, IllegalStateException) without hiding errors from the network.
 */
fun interface RawWorkout {
    /** null if the workout is empty */
    fun map(zone: ZoneId, now: Long): MappedWorkout?
}

/** Both sides of a workout: the records for Health Connect and the entry for the ledger. */
data class MappedWorkout(
    val records: DayRecords,
    val entry: LedgerDay,
    /** Part of the data could not be read this time: written as it is and fetched again on the next run */
    val incomplete: Boolean = false,
    /** Part of the data could not be read, even if it is not worth trying again and again */
    val partial: Boolean = incomplete,
)

/**
 * Record types a workout can bring besides its session and distances. The names are stored in the
 * sync state to find the records again: never rename or remove one.
 */
object ExtraRecords {
    val types: Map<String, KClass<out Record>> = mapOf(
        "session" to ExerciseSessionRecord::class,
        "kcal" to ActiveCaloriesBurnedRecord::class,
        "heartRate" to HeartRateRecord::class,
        "power" to PowerRecord::class,
        "speed" to SpeedRecord::class,
        "steps" to StepsCadenceRecord::class,
        "pedaling" to CyclingPedalingCadenceRecord::class,
        "elevation" to ElevationGainedRecord::class,
        "floors" to FloorsClimbedRecord::class,
    )

    fun ref(r: Record): String =
        name(r) + ":" + checkNotNull(r.metadata.clientRecordId)

    fun name(r: Record): String = types.entries.first { it.value == r::class }.key

    fun type(ref: String): KClass<out Record> = types.getValue(ref.substringBefore(':'))
    fun id(ref: String): String = ref.substringAfter(':')
}

data class SourceWeight(val id: String, val date: LocalDate, val kg: Double?)
