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
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import kotlin.reflect.KClass

/** Schreibschnittstelle, im Test durch eine Attrappe ersetzbar. */
interface HealthWriter {
    /** Legt an oder ersetzt (gleiche clientRecordId, hoehere clientRecordVersion). */
    suspend fun upsert(records: List<Record>)
    suspend fun delete(type: KClass<out Record>, clientRecordIds: List<String>)
    /** Ob die Schreib- (und damit Loesch-)Berechtigung fuer diesen Typ erteilt ist */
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

    /** Lesen im Hintergrund braucht eine Zusatzberechtigung, die nicht jedes Geraet anbietet. */
    fun backgroundReadSupported(): Boolean =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    /**
     * Neuester Gewichtswert aus Health Connect, egal welche App ihn geschrieben hat.
     * Health Connect liefert nur Daten bis 30 Tage vor der ersten Freigabe.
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
        records.chunked(CHUNK).forEach { client.insertRecords(it) }
    }

    override suspend fun delete(type: KClass<out Record>, clientRecordIds: List<String>) {
        clientRecordIds.chunked(CHUNK).forEach {
            client.deleteRecords(recordType = type, recordIdsList = emptyList(), clientRecordIdsList = it)
        }
    }

    companion object {
        private const val CHUNK = 500
        val PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(WeightRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class),
        )

        /** Gewicht lesen: fuer die Anzeige in der Uebersicht und die Kalorienschaetzung */
        val READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)

        /** Nur noetig, wenn "Kalorien schaetzen" eingeschaltet ist */
        val CALORIE_PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
        )
        const val BACKGROUND_READ = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    }
}
