package gdn.stieglitz.lanistasync.sync

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import gdn.stieglitz.lanistasync.data.WeightReading
import java.time.Instant
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.WeightRecord
import kotlin.reflect.KClass

/** Write interface, replaced by a fake in tests. */
interface HealthWriter {
    /** Inserts or replaces (same clientRecordId, higher clientRecordVersion). */
    suspend fun upsert(records: List<Record>)
    suspend fun delete(type: KClass<out Record>, clientRecordIds: List<String>)
    /** Whether write (and therefore delete) permission is granted for this type */
    suspend fun canWrite(type: KClass<out Record>): Boolean
}

class HealthConnectGateway(private val context: Context) : HealthWriter {

    enum class Availability { AVAILABLE, UPDATE_REQUIRED, UNAVAILABLE }

    fun availability(): Availability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Availability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.UPDATE_REQUIRED
        else -> Availability.UNAVAILABLE
    }

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun hasAllPermissions(): Boolean = granted().containsAll(PERMISSIONS)

    suspend fun granted(): Set<String> = client.permissionController.getGrantedPermissions()

    override suspend fun canWrite(type: KClass<out Record>): Boolean =
        HealthPermission.getWritePermission(type) in granted()

    /** Background reads need an extra permission that not every device offers. */
    fun backgroundReadSupported(): Boolean =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    /**
     * Latest weight in Health Connect, whichever app wrote it.
     * Health Connect only returns data up to 30 days before permission was first granted.
     */
    suspend fun latestWeight(now: Instant = Instant.now()): WeightReading? {
        val res = client.readRecords(
            ReadRecordsRequest(
                recordType = WeightRecord::class,
                timeRangeFilter = TimeRangeFilter.before(now),
                ascendingOrder = false,
                pageSize = 1,
            )
        )
        val r = res.records.firstOrNull() ?: return null
        return WeightReading(r.weight.inKilograms, r.time.toEpochMilli(), r.metadata.dataOrigin.packageName, now.toEpochMilli())
    }

    override suspend fun upsert(records: List<Record>) {
        chunks(records).forEach { client.insertRecords(it) }
    }

    override suspend fun delete(type: KClass<out Record>, clientRecordIds: List<String>) {
        clientRecordIds.chunked(CHUNK).forEach {
            client.deleteRecords(recordType = type, recordIdsList = emptyList(), clientRecordIdsList = it)
        }
    }

    companion object {
        private const val CHUNK = 500
        /** A series with one sample per second is far bigger than a plain record */
        private const val CHUNK_SAMPLES = 5_000

        private fun sampleCount(r: Record): Int = when (r) {
            is HeartRateRecord -> r.samples.size
            is PowerRecord -> r.samples.size
            is SpeedRecord -> r.samples.size
            is StepsCadenceRecord -> r.samples.size
            is CyclingPedalingCadenceRecord -> r.samples.size
            else -> 0
        }

        /** Splits so that no call holds more than [CHUNK] records or, unless a single record is bigger, [CHUNK_SAMPLES] samples. */
        internal fun chunks(records: List<Record>): List<List<Record>> {
            val out = mutableListOf<MutableList<Record>>()
            var samples = 0
            for (r in records) {
                val n = sampleCount(r)
                if (out.isEmpty() || out.last().size >= CHUNK || samples + n > CHUNK_SAMPLES) { out += mutableListOf<Record>(); samples = 0 }
                out.last() += r
                samples += n
            }
            return out
        }

        val PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(WeightRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class),
        )

        /** Read weight: for the overview tile and the calorie estimate */
        val READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)

        /** Only needed when the calorie estimate is enabled */
        val CALORIE_PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
        )
        const val BACKGROUND_READ = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    }
}
