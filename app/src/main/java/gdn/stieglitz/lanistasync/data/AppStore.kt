package gdn.stieglitz.lanistasync.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import gdn.stieglitz.lanistasync.sync.SyncStorage
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "lanista_sync")

/** What the last sync of one source wrote to Health Connect, used to detect changes and deletions. */
@Serializable
data class SyncState(
    /** Workout key (for Lanista the day, YYYY-MM-DD) -> fingerprint of its sets */
    val days: Map<String, String> = emptyMap(),
    /** Workout key -> clientRecordIds of its distance records */
    val distanceIds: Map<String, List<String>> = emptyMap(),
    /** Weight ID of the source -> fingerprint */
    val weights: Map<String, String> = emptyMap(),
    /** Workout key -> fingerprint of the calorie estimate (weight|active seconds|MET) */
    val calories: Map<String, String> = emptyMap(),
    /** Workout key -> day, only for sources whose key is not the day itself */
    val dates: Map<String, String> = emptyMap(),
    /** Workout key -> further records, as "type:clientRecordId" (see ExtraRecords) */
    val extras: Map<String, List<String>> = emptyMap(),
    /** Workout key -> types of further records left out for lack of permission (names in ExtraRecords) */
    val leftOut: Map<String, Set<String>> = emptyMap(),
    /** Workout key -> fingerprint, for workouts not written because another service has them too. Never also in [days]. */
    val held: Map<String, String> = emptyMap(),
) {
    fun dayOf(key: String): String = dates[key] ?: key
}

@Serializable
data class SyncReport(
    val finishedAtEpochMs: Long,
    val ok: Boolean,
    /** null for reports written by 0.1, which only had German text */
    val outcome: SyncOutcome? = null,
    val counts: SyncCounts? = null,
    /** Calorie estimate is on, but no body weight was available */
    val weightMissing: Boolean = false,
    /** Exception class and message for errors */
    val detail: String? = null,
    val requests: Int = 0,
    /** One entry per source that took part; empty if the run ended before reading any, or for reports from 0.1 */
    val sources: List<SourceReport> = emptyList(),
)

/** How the run went for one source; [SyncReport] itself holds the totals and the first error. */
@Serializable
data class SourceReport(
    val source: SourceId,
    val outcome: SyncOutcome,
    val counts: SyncCounts? = null,
    val detail: String? = null,
    val requests: Int = 0,
)

/** Light or dark appearance; SYSTEM follows the device setting. Stored by name. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Appearance settings, read together so the first frame already has the right theme. */
data class Appearance(val mode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = false)

@Serializable
enum class SyncOutcome { SUCCESS, HC_UNAVAILABLE, PERMISSIONS_MISSING, NOT_LOGGED_IN, AUTH_EXPIRED, MFA_REQUIRED, NETWORK_ERROR, ERROR }

@Serializable
data class SyncCounts(
    val daysWritten: Int,
    val daysDeleted: Int,
    val daysUnchanged: Int,
    val weightsWritten: Int,
    val weightsDeleted: Int,
    val daysSkipped: Int,
)

class AppStore(private val context: Context, val ledgerStore: LedgerStore) : SyncStorage {
    private val ds get() = context.dataStore
    private val cipher = TokenCipher()

    val services: Flow<Map<SourceId, ServiceState>> = ds.data.map { p ->
        SourceId.entries.associateWith {
            when {
                p[disconnectingKey(it)] == true -> ServiceState.DISCONNECTING
                p[tokenKey(it)] != null -> ServiceState.CONNECTED
                p[loginNeededKey(it)] == true -> ServiceState.LOGIN_NEEDED
                else -> ServiceState.NOT_CONNECTED
            }
        }
    }
    suspend fun connected(): Set<SourceId> = services.first().filterValues { it == ServiceState.CONNECTED }.keys
    val windowDays: Flow<Int> = ds.data.map { it[KEY_WINDOW] ?: DEFAULT_WINDOW_DAYS }
    val debugMode: Flow<Boolean> = ds.data.map { it[KEY_DEBUG] ?: false }

    suspend fun setDebugMode(on: Boolean) { ds.edit { it[KEY_DEBUG] = on } }

    val appearance: Flow<Appearance> = ds.data.map { p ->
        Appearance(
            mode = p[KEY_THEME_MODE]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM,
            dynamicColor = p[KEY_DYNAMIC_COLOR] ?: false,
        )
    }
    suspend fun setThemeMode(mode: ThemeMode) { ds.edit { it[KEY_THEME_MODE] = mode.name } }
    suspend fun setDynamicColor(on: Boolean) { ds.edit { it[KEY_DYNAMIC_COLOR] = on } }

    /** The first-run guide was finished or skipped */
    val onboardingDone: Flow<Boolean> = ds.data.map { it[KEY_ONBOARDING_DONE] ?: false }
    suspend fun setOnboardingDone() { ds.edit { it[KEY_ONBOARDING_DONE] = true } }

    val estimateCalories: Flow<Boolean> = ds.data.map { it[KEY_CALORIES] ?: false }
    suspend fun setEstimateCalories(on: Boolean) { ds.edit { it[KEY_CALORIES] = on } }

    /** Body weight last read from Health Connect (fallback for background runs) */
    val cachedWeight: Flow<WeightReading?> = ds.data.map { p ->
        p[KEY_WEIGHT_CACHE]?.let { runCatching { LanistaApi.json.decodeFromString<WeightReading>(it) }.getOrNull() }
    }
    suspend fun saveCachedWeight(w: WeightReading?) {
        ds.edit { if (w == null) it.remove(KEY_WEIGHT_CACHE) else it[KEY_WEIGHT_CACHE] = LanistaApi.json.encodeToString(w) }
    }

    /** What the user chose for trainings that two services have, by [LedgerDay.id]; the rest gets the default */
    val duplicateChoices: Flow<Map<String, DuplicateChoice>> = ds.data.map { p ->
        p[KEY_DUPLICATES]?.let { runCatching { LanistaApi.json.decodeFromString<Map<String, DuplicateChoice>>(it) }.getOrNull() }.orEmpty()
    }
    override suspend fun duplicateChoices(): Map<String, DuplicateChoice> = duplicateChoices.first()
    suspend fun setDuplicateChoice(id: String, choice: DuplicateChoice) {
        val all = duplicateChoices.first().let { if (choice == DuplicateChoice.PREFERRED) it - id else it + (id to choice) }
        ds.edit { it[KEY_DUPLICATES] = LanistaApi.json.encodeToString(all) }
    }

    override suspend fun ledger(): Ledger = ledgerStore.current()
    override suspend fun saveLedger(ledger: Ledger) = ledgerStore.save(ledger)

    /** Raw state for developer mode */
    suspend fun rawState(): String = ds.data.first().let { p ->
        SourceId.entries.mapNotNull { id -> p[stateKey(id)]?.let { "$id: $it" } }.joinToString("\n").ifEmpty { "{}" }
    }
    val lastReport: Flow<SyncReport?> = ds.data.map { p ->
        p[KEY_REPORT]?.let { runCatching { LanistaApi.json.decodeFromString<SyncReport>(it) }.getOrNull() }
    }

    /**
     * If the token cannot be decrypted (Keystore key gone, e.g. after a device reset), it is removed.
     * Otherwise the app would show "logged in" while every sync fails.
     */
    override suspend fun token(source: SourceId): String? {
        val key = tokenKey(source)
        val prefs = ds.data.first()
        if (prefs[disconnectingKey(source)] == true) return null
        val enc = prefs[key] ?: return null
        return runCatching { cipher.decrypt(enc) }.getOrElse {
            ds.edit { p -> if (p[key] == enc) { p.remove(key); p[loginNeededKey(source)] = true } }
            null
        }
    }
    suspend fun saveToken(source: SourceId, token: String) {
        ds.edit { it[tokenKey(source)] = cipher.encrypt(token); it.remove(loginNeededKey(source)) }
    }

    /** The service rejected the login: drop it and remember to ask for a new one. The sync state stays. */
    override suspend fun clearToken(source: SourceId) {
        // Not if the user has disconnected the service in the meantime
        ds.edit { if (tokenKey(source) in it) { it.remove(tokenKey(source)); it[loginNeededKey(source)] = true } }
    }

    /** The user disconnected the service: drop the login, keep the sync state so no duplicates are written later. */
    suspend fun disconnect(source: SourceId) {
        ds.edit { it.remove(tokenKey(source)); it.remove(loginNeededKey(source)); it.remove(disconnectingKey(source)) }
    }

    /**
     * Before the records of a service are deleted: from now on it counts as logged out, so no sync
     * writes them again. Stored, so the deletion can go on after a restart of the app.
     * Ends with [disconnect] or, if deleting failed, with [cancelDisconnecting].
     */
    suspend fun startDisconnecting(source: SourceId) { ds.edit { it[disconnectingKey(source)] = true } }
    suspend fun cancelDisconnecting(source: SourceId) { ds.edit { it.remove(disconnectingKey(source)) } }
    suspend fun disconnecting(): Set<SourceId> = services.first().filterValues { it == ServiceState.DISCONNECTING }.keys

    suspend fun setWindowDays(days: Int) { ds.edit { it[KEY_WINDOW] = days } }

    override suspend fun syncState(source: SourceId): SyncState = ds.data.first()[stateKey(source)]
        ?.let { runCatching { LanistaApi.json.decodeFromString<SyncState>(it) }.getOrNull() } ?: SyncState()

    override suspend fun saveSyncState(source: SourceId, state: SyncState) {
        ds.edit { it[stateKey(source)] = LanistaApi.json.encodeToString(state) }
    }

    override suspend fun exerciseNames(source: SourceId): Map<String, String> = ds.data.first()[namesKey(source)]
        ?.let { runCatching { LanistaApi.json.decodeFromString<Map<String, String>>(it) }.getOrNull() } ?: emptyMap()

    override suspend fun saveExerciseNames(source: SourceId, names: Map<String, String>) {
        ds.edit { it[namesKey(source)] = LanistaApi.json.encodeToString(names) }
    }

    suspend fun saveReport(report: SyncReport) { ds.edit { it[KEY_REPORT] = LanistaApi.json.encodeToString(report) } }

    companion object {
        const val DEFAULT_WINDOW_DAYS = 30
        // Kept per source; for Lanista these are the names 0.1 used, so its data needs no migration
        private fun tokenKey(source: SourceId) = stringPreferencesKey(source.storageKey("token_enc"))
        private fun loginNeededKey(source: SourceId) = booleanPreferencesKey(source.storageKey("login_needed"))
        private fun disconnectingKey(source: SourceId) = booleanPreferencesKey(source.storageKey("disconnecting"))
        private fun stateKey(source: SourceId) = stringPreferencesKey(source.storageKey("sync_state"))
        private fun namesKey(source: SourceId) = stringPreferencesKey(source.storageKey("exercise_names"))
        private val KEY_DUPLICATES = stringPreferencesKey("duplicate_choices")
        private val KEY_WINDOW = intPreferencesKey("window_days")
        private val KEY_REPORT = stringPreferencesKey("last_report")
        private val KEY_DEBUG = booleanPreferencesKey("debug_mode")
        private val KEY_CALORIES = booleanPreferencesKey("estimate_calories")
        private val KEY_WEIGHT_CACHE = stringPreferencesKey("hc_weight_cache")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
    }
}

/** AES-256-GCM with a key in the Android Keystore (never leaves the device). */
private class TokenCipher {
    private val alias = "lanista_token_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(c.doFinal(bytes, 12, bytes.size - 12))
    }
}
