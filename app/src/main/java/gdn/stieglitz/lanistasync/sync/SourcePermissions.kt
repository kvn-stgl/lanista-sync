package gdn.stieglitz.lanistasync.sync

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import gdn.stieglitz.lanistasync.data.SourceId

/** Which Health Connect permissions the connected services need. Only those are asked for. */
object SourcePermissions {
    /** Without these nothing can be synced. The same for every service, so one never blocks another. */
    val required: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
    )

    /** Data types that are left out if the user does not allow them. */
    fun optional(source: SourceId): Set<String> = when (source) {
        SourceId.LANISTA -> setOf(HealthPermission.getWritePermission(WeightRecord::class))
        SourceId.TECHNOGYM -> ExtraRecords.types.values.map { HealthPermission.getWritePermission(it) }.toSet() - required
    }

    /** Everything to ask for. */
    fun requested(connected: Set<SourceId>): Set<String> = required + connected.flatMap(::optional)
}
