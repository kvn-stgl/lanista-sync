package gdn.stieglitz.lanistasync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import gdn.stieglitz.lanistasync.container
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.data.DebugCategory
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.ThemeMode
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.TechnogymCredentials
import gdn.stieglitz.lanistasync.data.WeightReading
import gdn.stieglitz.lanistasync.sync.CalorieMode
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.sync.SourcePermissions
import gdn.stieglitz.lanistasync.sync.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container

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
    private val granted = MutableStateFlow<Set<String>>(emptySet())
    private val connected = c.store.services.map { all -> all.filterValues { it == ServiceState.CONNECTED }.keys }
    /** What the connected services cannot do without */
    val permissionsOk = combine(granted, connected) { granted, connected -> granted.containsAll(SourcePermissions.required(connected)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** null until read */
    val services: StateFlow<Map<SourceId, ServiceUi>?> = combine(c.store.services, c.store.lastReport, granted) { states, report, granted ->
        states.mapValues { (source, state) ->
            val own = report?.sources?.firstOrNull { it.source == source }
            ServiceUi(state, own, own?.let { report.finishedAtEpochMs },
                permissionsMissing = !granted.containsAll(SourcePermissions.requested(setOf(source))))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _loginState = MutableStateFlow<LoginState>(LoginState.Idle)
    val loginState = _loginState.asStateFlow()

    private val _preview = MutableStateFlow<PreviewState>(PreviewState.None)
    val preview = _preview.asStateFlow()

    init {
        refreshHealth()
        // Checks the stored tokens; an unusable one is removed, and the service asks for a new login
        viewModelScope.launch { SourceId.entries.forEach { c.store.token(it) } }
        // Store it, so the decision holds after a purge empties the ledger
        if (hadDataAtStart) viewModelScope.launch { c.store.setOnboardingDone() }
    }

    /** Reads the permissions again; [thenSync] starts a sync if they are sufficient. */
    fun refreshHealth(thenSync: Boolean = false) {
        _availability.value = c.health.availability()
        if (_availability.value == HealthConnectGateway.Availability.AVAILABLE) {
            viewModelScope.launch {
                val granted = runCatching { c.health.granted() }.getOrDefault(emptySet())
                this@MainViewModel.granted.value = granted
                if (thenSync && granted.containsAll(SourcePermissions.required(c.store.connected()))) syncNow()
                _calorieGranted.value = granted.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)
                // Show the weight as soon as reading is allowed, even without the calorie estimate
                _weightReadGranted.value = HealthConnectGateway.READ_WEIGHT in granted
                if (_weightReadGranted.value) refreshWeight()
            }
        }
    }

    fun needsPermissions(wanted: Set<String>): Boolean =
        availability.value == HealthConnectGateway.Availability.AVAILABLE && !granted.value.containsAll(wanted)

    private var loginJob: Job? = null

    /** On success the service shows up as connected in [services]. */
    fun login(source: SourceId, email: String, password: String, studioId: Int?) {
        _loginState.value = LoginState.Running
        loginJob = viewModelScope.launch {
            _loginState.value = try {
                val stored = when (source) {
                    SourceId.LANISTA -> c.lanista.login(email.trim(), password, studioId)
                    // Its token lasts one hour, so the credentials are kept instead (with the user's consent)
                    SourceId.TECHNOGYM -> TechnogymCredentials(email.trim(), password).let {
                        c.technogym.login(it)
                        LanistaApi.json.encodeToString(it)
                    }
                }
                c.store.saveToken(source, stored)
                LoginState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LoginState.Error(e)
            }
        }
    }

    /** The login form was closed. */
    fun cancelLogin() {
        loginJob?.cancel()
        _loginState.value = LoginState.Idle
    }

    /** With [deleteData] also removes what the app wrote for this service. If that fails, the service stays connected. */
    fun disconnect(source: SourceId, deleteData: Boolean) = viewModelScope.launch {
        // First, so that a sync waiting for its turn does not write everything again
        val undo = c.store.disconnect(source)
        if (!deleteData) return@launch
        try {
            c.engine().purge(source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            undo()
            c.debugLog.log(DebugCategory.HEALTH, "$source: deleting before disconnecting failed: ${e.javaClass.simpleName}", e.message, error = true)
            _disconnectFailed.value = source
        }
    }

    private val _disconnectFailed = MutableStateFlow<SourceId?>(null)
    /** A service whose data could not be deleted, until the user has seen it */
    val disconnectFailed = _disconnectFailed.asStateFlow()
    fun disconnectFailedSeen() { _disconnectFailed.value = null }

    fun setWindow(days: Int) = viewModelScope.launch { c.store.setWindowDays(days) }
    fun setDebugMode(on: Boolean) = viewModelScope.launch { c.store.setDebugMode(on) }
    /** Ends the first-run guide; [startSync] runs the first sync right away. */
    fun finishOnboarding(startSync: Boolean) = viewModelScope.launch {
        c.store.setOnboardingDone()
        if (startSync) syncNow()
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
        if (permissionsOk.value) SyncScheduler.syncNow(getApplication(), false)
    }

    fun backgroundReadSupported(): Boolean = runCatching { c.health.backgroundReadSupported() }.getOrDefault(false)

    private fun calorieMode(): CalorieMode = if (!estimateCalories.value) CalorieMode.Off
        else CalorieMode.On((weight.value as? WeightState.Found)?.reading ?: cachedWeight.value)

    fun syncNow(force: Boolean = false) = SyncScheduler.syncNow(getApplication(), force)

    /** Reads the services and shows what would be written. Writes nothing to Health Connect. */
    fun runPreview() {
        _preview.value = PreviewState.Loading
        viewModelScope.launch {
            _preview.value = try {
                val r = c.engine().run(windowDays.value, dryRun = true, calories = calorieMode())
                // Show what is there; an error only counts if no source could be read
                r.total?.let { PreviewState.Ready(it.preview ?: Ledger(), it.requests) } ?: r.sources.first { it.error != null }.let { PreviewState.Error(checkNotNull(it.error), it.source) }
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
            c.debugLog.log(DebugCategory.HEALTH, "Reset failed: ${it.javaClass.simpleName}", it.message, error = true)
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
    /** [source]: the service that failed */
    data class Error(val error: Throwable, val source: SourceId = SourceId.LANISTA) : PreviewState
}
