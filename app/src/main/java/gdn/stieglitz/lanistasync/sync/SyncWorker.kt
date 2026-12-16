package gdn.stieglitz.lanistasync.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import gdn.stieglitz.lanistasync.container
import gdn.stieglitz.lanistasync.data.AuthExpiredException
import gdn.stieglitz.lanistasync.data.DebugCategory
import gdn.stieglitz.lanistasync.data.SyncReport
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val force = inputData.getBoolean(KEY_FORCE, false)
        fun report(ok: Boolean, msg: String, requests: Int = 0): SyncReport {
            c.debugLog.log(DebugCategory.WORKER, "Lauf beendet (Versuch ${runAttemptCount + 1}): $msg", error = !ok)
            return SyncReport(System.currentTimeMillis(), ok, msg, requests)
        }
        c.debugLog.log(DebugCategory.WORKER, "Worker gestartet: force=$force, id=$id")

        if (c.health.availability() != HealthConnectGateway.Availability.AVAILABLE) {
            c.store.saveReport(report(false, "Health Connect ist nicht verfügbar"))
            return Result.failure()
        }
        if (!c.health.hasAllPermissions()) {
            c.store.saveReport(report(false, "Health-Connect-Berechtigungen fehlen"))
            return Result.failure()
        }
        return try {
            if (force) c.store.resetSyncState()
            val mode = calorieMode(c)
            val r = c.engine().run(c.store.windowDays.first(), force, calories = mode)
            val note = if (mode is CalorieMode.On && mode.weight == null) " (Kalorien: kein Körpergewicht verfügbar)" else ""
            c.store.saveReport(report(true, r.summary() + note, r.requests))
            Result.success()
        } catch (e: NotLoggedInException) {
            c.store.saveReport(report(false, "Nicht angemeldet"))
            Result.failure()
        } catch (e: AuthExpiredException) {
            c.store.saveReport(report(false, "Lanista-Anmeldung abgelaufen, bitte neu anmelden"))
            Result.failure()
        } catch (e: IOException) {
            c.store.saveReport(report(false, "Netzwerkfehler, neuer Versuch folgt: ${e.message}"))
            Result.retry()
        } catch (e: Exception) {
            c.store.saveReport(report(false, "Fehler: ${e.javaClass.simpleName}: ${e.message}"))
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    /** Gewicht frisch aus Health Connect, sonst der zuletzt im Vordergrund gelesene Wert. */
    private suspend fun calorieMode(c: gdn.stieglitz.lanistasync.AppContainer): CalorieMode {
        if (!c.store.estimateCalories.first()) return CalorieMode.Off
        if (!c.health.granted().containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)) {
            c.debugLog.log(DebugCategory.WORKER, "Kalorien an, aber Berechtigungen fehlen", error = true)
            return CalorieMode.On(null)
        }
        val fresh = try {
            c.health.latestWeight()?.also { c.store.saveCachedWeight(it) }
        } catch (e: Exception) {
            // ohne READ_HEALTH_DATA_IN_BACKGROUND verweigert Health Connect das Lesen im Hintergrund
            c.debugLog.log(DebugCategory.HEALTH, "Gewicht nicht lesbar (${e.javaClass.simpleName}), nutze gespeicherten Wert", e.message)
            null
        }
        return CalorieMode.On(fresh ?: c.store.cachedWeight.first())
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}

object SyncScheduler {
    private const val PERIODIC = "lanista-sync-periodic"
    private const val NOW = "lanista-sync-now"

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun syncNow(context: Context, force: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(SyncWorker.KEY_FORCE to force))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
    }

    fun nowState(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW)
    fun periodicState(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(PERIODIC)
}
