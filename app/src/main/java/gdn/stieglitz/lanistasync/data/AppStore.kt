package gdn.stieglitz.lanistasync.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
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

/** Was beim letzten Sync nach Health Connect geschrieben wurde, fuer Aenderungs- und Loescherkennung. */
@Serializable
data class SyncState(
    /** Tag (YYYY-MM-DD) -> Fingerabdruck der Saetze */
    val days: Map<String, String> = emptyMap(),
    /** Tag -> clientRecordIds der Distanz-Records dieses Tages */
    val distanceIds: Map<String, List<String>> = emptyMap(),
    /** Lanista-Gewichts-ID -> Fingerabdruck */
    val weights: Map<String, String> = emptyMap(),
    /** Tag -> Fingerabdruck der Kalorienschaetzung (Gewicht|Start|Ende) */
    val calories: Map<String, String> = emptyMap(),
)

@Serializable
data class SyncReport(
    val finishedAtEpochMs: Long,
    val ok: Boolean,
    val message: String,
    val requests: Int = 0,
)

class AppStore(private val context: Context, val ledgerStore: LedgerStore) : SyncStorage {
    private val ds get() = context.dataStore
    private val cipher = TokenCipher()

    val isLoggedIn: Flow<Boolean> = ds.data.map { it[KEY_TOKEN] != null }
    val windowDays: Flow<Int> = ds.data.map { it[KEY_WINDOW] ?: DEFAULT_WINDOW_DAYS }
    val debugMode: Flow<Boolean> = ds.data.map { it[KEY_DEBUG] ?: false }

    suspend fun setDebugMode(on: Boolean) { ds.edit { it[KEY_DEBUG] = on } }

    val estimateCalories: Flow<Boolean> = ds.data.map { it[KEY_CALORIES] ?: false }
    suspend fun setEstimateCalories(on: Boolean) { ds.edit { it[KEY_CALORIES] = on } }

    /** Zuletzt aus Health Connect gelesenes Koerpergewicht (Rueckfall fuer den Hintergrund) */
    val cachedWeight: Flow<WeightReading?> = ds.data.map { p ->
        p[KEY_WEIGHT_CACHE]?.let { runCatching { LanistaApi.json.decodeFromString<WeightReading>(it) }.getOrNull() }
    }
    suspend fun saveCachedWeight(w: WeightReading?) {
        ds.edit { if (w == null) it.remove(KEY_WEIGHT_CACHE) else it[KEY_WEIGHT_CACHE] = LanistaApi.json.encodeToString(w) }
    }

    override suspend fun ledger(): Ledger = ledgerStore.current()
    override suspend fun saveLedger(ledger: Ledger) = ledgerStore.save(ledger)

    /** Rohzustand fuer den Entwicklermodus */
    suspend fun rawState(): String = ds.data.first()[KEY_STATE] ?: "{}"
    val lastReport: Flow<SyncReport?> = ds.data.map { p ->
        p[KEY_REPORT]?.let { runCatching { LanistaApi.json.decodeFromString<SyncReport>(it) }.getOrNull() }
    }

    /**
     * Laesst sich das Token nicht entschluesseln (Keystore-Schluessel weg, z. B. nach Geraete-Reset),
     * wird es geloescht. Sonst zeigte die App "angemeldet", obwohl jeder Sync scheitert.
     */
    override suspend fun token(): String? {
        val enc = ds.data.first()[KEY_TOKEN] ?: return null
        return runCatching { cipher.decrypt(enc) }.getOrElse {
            ds.edit { p -> if (p[KEY_TOKEN] == enc) p.remove(KEY_TOKEN) }
            null
        }
    }
    suspend fun saveToken(token: String) { ds.edit { it[KEY_TOKEN] = cipher.encrypt(token) } }

    /** Abmelden: Token weg, Sync-Zustand bleibt, damit kein Duplikat entsteht. */
    override suspend fun clearToken() { ds.edit { it.remove(KEY_TOKEN) } }

    suspend fun setWindowDays(days: Int) { ds.edit { it[KEY_WINDOW] = days } }

    override suspend fun syncState(): SyncState = ds.data.first()[KEY_STATE]
        ?.let { runCatching { LanistaApi.json.decodeFromString<SyncState>(it) }.getOrNull() } ?: SyncState()

    override suspend fun saveSyncState(state: SyncState) { ds.edit { it[KEY_STATE] = LanistaApi.json.encodeToString(state) } }

    override suspend fun exerciseNames(): Map<String, String> = ds.data.first()[KEY_NAMES]
        ?.let { runCatching { LanistaApi.json.decodeFromString<Map<String, String>>(it) }.getOrNull() } ?: emptyMap()

    override suspend fun saveExerciseNames(names: Map<String, String>) {
        ds.edit { it[KEY_NAMES] = LanistaApi.json.encodeToString(names) }
    }

    suspend fun saveReport(report: SyncReport) { ds.edit { it[KEY_REPORT] = LanistaApi.json.encodeToString(report) } }

    /** Erzwingt beim naechsten Lauf ein komplettes Neuschreiben des Fensters. */

    companion object {
        const val DEFAULT_WINDOW_DAYS = 30
        private val KEY_TOKEN = stringPreferencesKey("token_enc")
        private val KEY_WINDOW = intPreferencesKey("window_days")
        private val KEY_STATE = stringPreferencesKey("sync_state")
        private val KEY_NAMES = stringPreferencesKey("exercise_names")
        private val KEY_REPORT = stringPreferencesKey("last_report")
        private val KEY_DEBUG = androidx.datastore.preferences.core.booleanPreferencesKey("debug_mode")
        private val KEY_CALORIES = androidx.datastore.preferences.core.booleanPreferencesKey("estimate_calories")
        private val KEY_WEIGHT_CACHE = stringPreferencesKey("hc_weight_cache")
    }
}

/** AES-256-GCM mit Schluessel im Android Keystore (verlaesst das Geraet nicht). */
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
