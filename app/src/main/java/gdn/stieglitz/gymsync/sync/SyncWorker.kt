package gdn.stieglitz.gymsync.sync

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
import gdn.stieglitz.gymsync.container
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.MfaRequiredException
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncReport
import kotlinx.coroutines.flow.first
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val force = inputData.getBoolean(KEY_FORCE, false)
        // The report stores codes and numbers; the UI turns them into text in the current language
        suspend fun report(outcome: SyncOutcome, e: Exception? = null, run: RunResult? = null, weightMissing: Boolean = false) {
            val ok = outcome == SyncOutcome.SUCCESS
            val r = run?.total
            val detail = e?.detail()
            c.debugLog.log(DebugCategory.WORKER, "Run finished (attempt ${runAttemptCount + 1}): $outcome" +
                (r?.let { ", ${it.summary()}" } ?: "") + (detail?.let { ", $it" } ?: ""), error = !ok)
            c.store.saveReport(SyncReport(System.currentTimeMillis(), ok, outcome, r?.counts(), weightMissing, detail, r?.requests ?: 0,
                run?.sources.orEmpty().map(SourceRun::report)))
        }
        c.debugLog.log(DebugCategory.WORKER, "Worker started: force=$force, id=$id")

        // The app before its rename would write the same trainings; the overview says so
        if (oldAppInstalled(applicationContext)) {
            c.debugLog.log(DebugCategory.WORKER, "Skipped: $OLD_PACKAGE is still installed")
            return Result.success()
        }
        // Not a failure, and no report: the last one may say why a service was logged out
        if (c.store.connected().isEmpty()) return Result.success()
        if (c.health.availability() != HealthConnectGateway.Availability.AVAILABLE) {
            report(SyncOutcome.HC_UNAVAILABLE)
            return Result.failure()
        }
        if (!c.health.granted().containsAll(SourcePermissions.required)) {
            report(SyncOutcome.PERMISSIONS_MISSING)
            return Result.failure()
        }
        return try {
            val mode = calorieMode(c)
            // A retry must not rewrite again what the first attempt already did
            val failed = if (runAttemptCount == 0) null else c.store.lastReport.first()?.sources
                ?.filter { it.outcome != SyncOutcome.SUCCESS }?.map { it.source }?.toSet()
            val r = c.engine().run(c.store.windowDays.first(), force, calories = mode, forceOnly = failed)
            report(r.error.outcome(), r.error, r, weightMissing = mode is CalorieMode.On && mode.weight == null)
            // Any source worth another try repeats the run; for the others that costs only the overview
            val errors = r.sources.mapNotNull { it.error }
            when {
                errors.isEmpty() -> Result.success()
                errors.any { it.worthRetry(runAttemptCount) } -> Result.retry()
                else -> Result.failure()
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive() // stopped by WorkManager: not a result to report
            report(e.outcome(), e)
            if (e.worthRetry(runAttemptCount)) Result.retry() else Result.failure()
        }
    }

    /** Fresh weight from Health Connect, else the value last read in the foreground. */
    private suspend fun calorieMode(c: gdn.stieglitz.gymsync.AppContainer): CalorieMode {
        if (!c.store.estimateCalories.first()) return CalorieMode.Off
        if (!c.health.granted().containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)) {
            c.debugLog.log(DebugCategory.WORKER, "Calories on, but permissions are missing", error = true)
            return CalorieMode.On(null)
        }
        val fresh = try {
            c.health.latestWeight()?.also { c.store.saveCachedWeight(it) }
        } catch (e: Exception) {
            // without READ_HEALTH_DATA_IN_BACKGROUND, Health Connect refuses reads in the background
            c.debugLog.log(DebugCategory.HEALTH, "Weight not readable (${e.javaClass.simpleName}), using the cached value", e.message)
            null
        }
        return CalorieMode.On(fresh ?: c.store.cachedWeight.first())
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}

/** Code for the sync report; null (no error) is a success. */
internal fun Exception?.outcome(): SyncOutcome = when (this) {
    null -> SyncOutcome.SUCCESS
    is NotLoggedInException -> SyncOutcome.NOT_LOGGED_IN
    is MfaRequiredException -> SyncOutcome.MFA_REQUIRED
    is AuthExpiredException -> SyncOutcome.AUTH_EXPIRED
    is IOException -> SyncOutcome.NETWORK_ERROR
    else -> SyncOutcome.ERROR
}

/** Network errors always, a missing login never, anything else three times. */
internal fun Exception.worthRetry(attempt: Int): Boolean = when (outcome()) {
    SyncOutcome.NETWORK_ERROR -> true
    SyncOutcome.ERROR -> attempt < 3
    else -> false
}

private fun Exception.detail() = "${javaClass.simpleName}: $message"

internal fun SourceRun.report() = SourceReport(source, error.outcome(), result?.counts(), error?.detail(), result?.requests ?: 0)

object SyncScheduler {
    private const val PERIODIC = "gym-sync-periodic"
    private const val NOW = "gym-sync-now"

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
