package gdn.stieglitz.lanistasync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import gdn.stieglitz.lanistasync.container
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.ThemeMode
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.SourceId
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
    /**
     * Users who already had data when the app started (updated from a version without the
     * guide) count as onboarded. Decided once at start, so a sync during the guide or a later
     * purge does not change it.
     */
    private val hadDataAtStart = c.ledgerStore.flow.value.days.isNotEmpty()

    /** null until read; the guide shows while this is false (see MainActivity) */
    val onboardingDone: StateFlow<Boolean?> = c.store.onboardingDone.map { it || hadDataAtStart }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** null until read, so the first frame does not flash the wrong theme */
    val appearance: StateFlow<Appearance?> = c.store.appearance.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _weight = MutableStateFlow<WeightState>(WeightState.Unknown)
    /** What Health Connect currently returns as body weight (only with read permission) */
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
        // Checks the stored tokens; an unusable one is removed, and without any the login screen appears
        viewModelScope.launch { SourceId.entries.forEach { c.store.token(it) } }
        // Store it, so the decision holds after a purge empties the ledger
        if (hadDataAtStart) viewModelScope.launch { c.store.setOnboardingDone() }
    }

    fun refreshHealth() {
        _availability.value = c.health.availability()
        if (_availability.value == HealthConnectGateway.Availability.AVAILABLE) {
            viewModelScope.launch {
                val granted = runCatching { c.health.granted() }.getOrDefault(emptySet())
                _permissionsOk.value = granted.containsAll(HealthConnectGateway.PERMISSIONS)
                _calorieGranted.value = granted.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)
                // Show the weight as soon as reading is allowed, even without the calorie estimate
                _weightReadGranted.value = HealthConnectGateway.READ_WEIGHT in granted
                if (_weightReadGranted.value) refreshWeight()
            }
        }
    }

    fun login(email: String, password: String, bu: Int?) {
        _loginState.value = LoginState.Running
        viewModelScope.launch {
            _loginState.value = try {
                c.store.saveToken(SourceId.LANISTA, c.lanista.login(email.trim(), password, bu))
                LoginState.Idle
            } catch (e: Exception) {
                LoginState.Error(e)
            }
        }
    }

    fun logout() = viewModelScope.launch { c.store.clearToken(SourceId.LANISTA) }
    fun setWindow(days: Int) = viewModelScope.launch { c.store.setWindowDays(days) }
    fun setDebugMode(on: Boolean) = viewModelScope.launch { c.store.setDebugMode(on) }
    /** Ends the first-run guide; [startSync] runs the first sync right away. */
    fun finishOnboarding(startSync: Boolean) = viewModelScope.launch {
        c.store.setOnboardingDone()
        if (startSync && _permissionsOk.value) syncNow()
    }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { c.store.setThemeMode(mode) }
    fun setDynamicColor(on: Boolean) = viewModelScope.launch { c.store.setDynamicColor(on) }
    /** Reads the weight in the foreground and caches it for background runs. */
    fun refreshWeight() = viewModelScope.launch {
        _weight.value = WeightState.Loading
        _weight.value = try {
            val w = c.health.latestWeight()
            c.store.saveCachedWeight(w)
            if (w == null) WeightState.None else WeightState.Found(w)
        } catch (e: Exception) {
            WeightState.Error(e)
        }
    }

    /** Sync once after toggling so calories get written or removed. */
    fun setEstimateCalories(on: Boolean) = viewModelScope.launch {
        c.store.setEstimateCalories(on)
        if (on) refreshWeight()
        if (_permissionsOk.value) SyncScheduler.syncNow(getApplication(), false)
    }

    fun backgroundReadSupported(): Boolean = runCatching { c.health.backgroundReadSupported() }.getOrDefault(false)

    private fun calorieMode(): CalorieMode = if (!estimateCalories.value) CalorieMode.Off
        else CalorieMode.On((weight.value as? WeightState.Found)?.reading ?: cachedWeight.value)

    fun syncNow(force: Boolean = false) = SyncScheduler.syncNow(getApplication(), force)

    /** Reads Lanista and shows what would be written. Writes nothing to Health Connect. */
    fun runPreview() {
        _preview.value = PreviewState.Loading
        viewModelScope.launch {
            _preview.value = try {
                val r = c.engine().run(windowDays.value, dryRun = true, calories = calorieMode())
                // Show what is there; an error only counts if no source could be read
                r.total?.let { PreviewState.Ready(it.preview ?: Ledger(), it.requests) } ?: PreviewState.Error(checkNotNull(r.error))
            } catch (e: Exception) {
                PreviewState.Error(e)
            }
        }
    }

    fun clearPreview() { _preview.value = PreviewState.None }

    // ---- Developer mode ----
    suspend fun tokenClaims(): Map<String, String> = c.store.token(SourceId.LANISTA)?.let(LanistaApi::jwtClaims).orEmpty()
    suspend fun tokenLength(): Int = c.store.token(SourceId.LANISTA)?.length ?: 0
    suspend fun rawSyncState(): String = c.store.rawState()
    fun clearDebugLog() = c.debugLog.clear()
    fun exportDebugLog(): String = c.debugLog.export()
    /** Removes all own records from Health Connect and clears state and ledger. */
    fun resetSyncState() = viewModelScope.launch {
        runCatching { c.engine().purge() }.onFailure {
            c.debugLog.log(gdn.stieglitz.lanistasync.data.DebugCategory.HEALTH, "Reset failed: ${it.javaClass.simpleName}", it.message, error = true)
        }
    }
}

sealed interface LoginState {
    data object Idle : LoginState
    data object Running : LoginState
    data class Error(val error: Throwable) : LoginState
}

sealed interface WeightState {
    data object Unknown : WeightState
    data object Loading : WeightState
    data object None : WeightState
    data class Found(val reading: WeightReading) : WeightState
    data class Error(val error: Throwable) : WeightState
}

sealed interface PreviewState {
    data object None : PreviewState
    data object Loading : PreviewState
    data class Ready(val ledger: Ledger, val requests: Int) : PreviewState
    data class Error(val error: Throwable) : PreviewState
}
