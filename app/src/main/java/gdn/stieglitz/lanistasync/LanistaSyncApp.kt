package gdn.stieglitz.lanistasync

import android.app.Application
import android.content.Context
import gdn.stieglitz.lanistasync.data.AppStore
import gdn.stieglitz.lanistasync.data.DebugLog
import gdn.stieglitz.lanistasync.data.LedgerStore
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.data.TechnogymApi
import gdn.stieglitz.lanistasync.sync.LanistaSource
import gdn.stieglitz.lanistasync.sync.SyncEngine
import gdn.stieglitz.lanistasync.sync.SyncScheduler
import gdn.stieglitz.lanistasync.sync.TechnogymSource
import java.util.Locale

/** Hand-wired dependencies, deliberately without a DI framework. */
class AppContainer(context: Context) {
    val debugLog = DebugLog(context)
    val ledgerStore = LedgerStore(context)
    val store = AppStore(context, ledgerStore)
    val lanista = LanistaApi(debug = debugLog)
    val technogym = TechnogymApi(culture = { Locale.getDefault().toLanguageTag() }, debug = debugLog)
    /** Built for every run, because the language of exercise names follows the system language */
    private fun sources() = listOf(LanistaSource(lanista, store), TechnogymSource(technogym, store))
    val health = HealthConnectGateway(context)
    fun engine() = SyncEngine(sources(), store, health, debug = debugLog)
}

class LanistaSyncApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SyncScheduler.schedulePeriodic(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as LanistaSyncApp).container
