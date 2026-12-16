package gdn.stieglitz.lanistasync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import gdn.stieglitz.lanistasync.container
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.WeightReading
import gdn.stieglitz.lanistasync.sync.CalorieMode
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.sync.SyncScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container

    val loggedIn = c.store.isLoggedIn.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val windowDays = c.store.windowDays.stateIn(viewModelScope, SharingStarted.Eagerly, 30)
    val lastReport = c.store.lastReport.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val debugMode = c.store.debugMode.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val estimateCalories = c.store.estimateCalories.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val cachedWeight = c.store.cachedWeight.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _weight = MutableStateFlow<WeightState>(WeightState.Unknown)
    /** Was Health Connect gerade als Koerpergewicht liefert (nur bei erteilter Leseberechtigung) */
    val weight = _weight.asStateFlow()
    private val _weightReadGranted = MutableStateFlow(false)
    val weightReadGranted = _weightReadGranted.asStateFlow()
    private val _calorieGranted = MutableStateFlow(false)
    val calorieGranted = _calorieGranted.asStateFlow()
    val ledger: StateFlow<Ledger> = c.ledgerStore.flow
    val debugEntries = c.debugLog.entries

    val syncRunning: StateFlow<Boolean> = SyncScheduler.nowState(app)
        .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val nextAutoSyncMs: StateFlow<Long?> = SyncScheduler.periodicState(app)
        .map { infos -> infos.firstOrNull { it.state == WorkInfo.State.ENQUEUED }?.nextScheduleTimeMillis }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _availability = MutableStateFlow(c.health.availability())
    val availability = _availability.asStateFlow()
    private val _permissionsOk = MutableStateFlow(false)
    val permissionsOk = _permissionsOk.asStateFlow()

    private val _loginState = MutableStateFlow<LoginState>(LoginState.Idle)
    val loginState = _loginState.asStateFlow()

    private val _preview = MutableStateFlow<PreviewState>(PreviewState.None)
    val preview = _preview.asStateFlow()

    init {
        refreshHealth()
        // Prueft das gespeicherte Token; ist es unbrauchbar, wird es entfernt und der Login erscheint
        viewModelScope.launch { c.store.token() }
    }

    fun refreshHealth() {
        _availability.value = c.health.availability()
        if (_availability.value == HealthConnectGateway.Availability.AVAILABLE) {
            viewModelScope.launch {
                val granted = runCatching { c.health.granted() }.getOrDefault(emptySet())
                _permissionsOk.value = granted.containsAll(HealthConnectGateway.PERMISSIONS)
                _calorieGranted.value = granted.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)
                // Gewicht anzeigen, sobald Lesen erlaubt ist, auch ohne Kalorienschaetzung
                _weightReadGranted.value = HealthConnectGateway.READ_WEIGHT in granted
                if (_weightReadGranted.value) refreshWeight()
            }
        }
    }

    fun login(email: String, password: String, bu: Int?) {
        _loginState.value = LoginState.Running
        viewModelScope.launch {
            _loginState.value = try {
                c.store.saveToken(c.api.login(email.trim(), password, bu))
                LoginState.Idle
            } catch (e: Exception) {
                LoginState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun logout() = viewModelScope.launch { c.store.clearToken() }
    fun setWindow(days: Int) = viewModelScope.launch { c.store.setWindowDays(days) }
    fun setDebugMode(on: Boolean) = viewModelScope.launch { c.store.setDebugMode(on) }
    /** Liest das Gewicht im Vordergrund und merkt es sich fuer Laeufe im Hintergrund. */
    fun refreshWeight() = viewModelScope.launch {
        _weight.value = WeightState.Loading
        _weight.value = try {
            val w = c.health.latestWeight()
            c.store.saveCachedWeight(w)
            if (w == null) WeightState.None else WeightState.Found(w)
        } catch (e: Exception) {
            WeightState.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Nach dem Umschalten einmal synchronisieren, damit Kalorien geschrieben bzw. entfernt werden. */
    fun setEstimateCalories(on: Boolean) = viewModelScope.launch {
        c.store.setEstimateCalories(on)
        if (on) refreshWeight()
        if (_permissionsOk.value) SyncScheduler.syncNow(getApplication(), false)
    }

    fun backgroundReadSupported(): Boolean = runCatching { c.health.backgroundReadSupported() }.getOrDefault(false)

    private fun calorieMode(): CalorieMode = if (!estimateCalories.value) CalorieMode.Off
        else CalorieMode.On((weight.value as? WeightState.Found)?.reading ?: cachedWeight.value)

    fun syncNow(force: Boolean = false) = SyncScheduler.syncNow(getApplication(), force)

    /** Liest Lanista und zeigt, was geschrieben wuerde. Schreibt nichts nach Health Connect. */
    fun runPreview() {
        _preview.value = PreviewState.Loading
        viewModelScope.launch {
            _preview.value = try {
                val r = c.engine().run(windowDays.value, dryRun = true, calories = calorieMode())
                PreviewState.Ready(r.preview ?: Ledger(), r.requests)
            } catch (e: Exception) {
                PreviewState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun clearPreview() { _preview.value = PreviewState.None }

    // ---- Entwicklermodus ----
    suspend fun tokenClaims(): Map<String, String> = c.store.token()?.let(LanistaApi::jwtClaims).orEmpty()
    suspend fun tokenLength(): Int = c.store.token()?.length ?: 0
    suspend fun rawSyncState(): String = c.store.rawState()
    fun clearDebugLog() = c.debugLog.clear()
    fun exportDebugLog(): String = c.debugLog.export()
    /** Entfernt alle eigenen Records aus Health Connect und leert Zustand und Ledger. */
    fun resetSyncState() = viewModelScope.launch {
        runCatching { c.engine().purge() }.onFailure {
            c.debugLog.log(gdn.stieglitz.lanistasync.data.DebugCategory.HEALTH, "Zurücksetzen fehlgeschlagen: ${it.javaClass.simpleName}", it.message, error = true)
        }
    }
}

sealed interface LoginState {
    data object Idle : LoginState
    data object Running : LoginState
    data class Error(val message: String) : LoginState
}

sealed interface WeightState {
    data object Unknown : WeightState
    data object Loading : WeightState
    data object None : WeightState
    data class Found(val reading: WeightReading) : WeightState
    data class Error(val message: String) : WeightState
}

sealed interface PreviewState {
    data object None : PreviewState
    data object Loading : PreviewState
    data class Ready(val ledger: Ledger, val requests: Int) : PreviewState
    data class Error(val message: String) : PreviewState
}
