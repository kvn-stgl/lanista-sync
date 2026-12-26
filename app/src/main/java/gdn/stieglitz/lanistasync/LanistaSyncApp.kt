package gdn.stieglitz.lanistasync

import android.app.Application
import android.content.Context
import gdn.stieglitz.lanistasync.data.AppStore
import gdn.stieglitz.lanistasync.data.DebugCategory
import gdn.stieglitz.lanistasync.data.DebugLog
import gdn.stieglitz.lanistasync.data.LedgerStore
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.TechnogymApi
import gdn.stieglitz.lanistasync.sync.LanistaSource
import gdn.stieglitz.lanistasync.sync.SyncEngine
import gdn.stieglitz.lanistasync.sync.SyncScheduler
import gdn.stieglitz.lanistasync.sync.TechnogymSource
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Hand-wired dependencies, deliberately without a DI framework. */
class AppContainer(private val context: Context) {
    val debugLog = DebugLog(context)
    val ledgerStore = LedgerStore(context)
    val store = AppStore(context, ledgerStore)
    val lanista = LanistaApi(debug = debugLog)
    val technogym = TechnogymApi(culture = { technogymCulture(Locale.getDefault()) }, debug = debugLog)
    /** Built for every run, because the language of exercise names follows the system language */
    private fun sources() = listOf(LanistaSource(lanista, store), TechnogymSource(technogym, store))
    val health = HealthConnectGateway(context)
    fun engine() = SyncEngine(sources(), store, health, debug = debugLog)

    /** For work that must not end with the screen that started it */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _disconnectFailed = MutableStateFlow<SourceId?>(null)
    /** A service whose data could not be deleted, until the user has seen it */
    val disconnectFailed = _disconnectFailed.asStateFlow()
    fun disconnectFailedSeen() { _disconnectFailed.value = null }

    /** Disconnects a service; with [deleteData] also removes what the app wrote for it. If that fails, it stays connected. */
    fun disconnect(source: SourceId, deleteData: Boolean) = scope.launch {
        if (!deleteData) return@launch store.disconnect(source)
        store.startDisconnecting(source)
        finishDisconnecting(source)
    }

    /** After the calorie estimate was switched off. */
    fun removeCalorieEstimates() = scope.launch {
        try {
            engine().purgeCalories()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLog.log(DebugCategory.HEALTH, "Deleting calorie estimates failed: ${e.javaClass.simpleName}", e.message, error = true)
        }
    }

    /** Goes on with what a closed app left unfinished. */
    fun resumeDisconnecting() = scope.launch { store.disconnecting().forEach { finishDisconnecting(it) } }

    private suspend fun finishDisconnecting(source: SourceId) {
        try {
            engine().purge(source, complete = true)
            store.disconnect(source)
            // What another service has of the same trainings takes their place
            if (store.connected().isNotEmpty()) SyncScheduler.syncNow(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.cancelDisconnecting(source)
            debugLog.log(DebugCategory.HEALTH, "$source: deleting before disconnecting failed: ${e.javaClass.simpleName}", e.message, error = true)
            _disconnectFailed.value = source
        }
    }
}

/** Language and region only, e.g. de-DE: Android adds regional preferences ("-u-fw-mon") that the server need not know. */
internal fun technogymCulture(locale: Locale): String =
    if (locale.language.length == 2 && locale.country.isNotEmpty()) "${locale.language}-${locale.country}" else "en-US"

class LanistaSyncApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SyncScheduler.schedulePeriodic(this)
        container.resumeDisconnecting()
    }
}

val Context.container: AppContainer get() = (applicationContext as LanistaSyncApp).container
