package gdn.stieglitz.lanistasync.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** Protokoll fuer den Entwicklermodus. Enthaelt nie Token oder Passwort. */
interface DebugSink {
    fun log(category: DebugCategory, message: String, detail: String? = null, error: Boolean = false)
}

@Serializable
enum class DebugCategory { HTTP, ENGINE, HEALTH, WORKER, AUTH }

@Serializable
data class DebugEntry(
    val atMs: Long,
    val category: DebugCategory,
    val message: String,
    val detail: String? = null,
    val error: Boolean = false,
)

object NoDebug : DebugSink {
    override fun log(category: DebugCategory, message: String, detail: String?, error: Boolean) = Unit
}

/** Ringpuffer (letzte [MAX] Eintraege) im Speicher plus JSON-Lines-Datei. */
class DebugLog(context: Context) : DebugSink {
    private val file = File(context.filesDir, "debug.jsonl")
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<DebugEntry>> = _entries.asStateFlow()

    private fun load(): List<DebugEntry> = runCatching {
        file.takeIf { it.exists() }?.readLines()?.takeLast(MAX)
            ?.mapNotNull { runCatching { LanistaApi.json.decodeFromString<DebugEntry>(it) }.getOrNull() }
    }.getOrNull().orEmpty()

    @Synchronized
    override fun log(category: DebugCategory, message: String, detail: String?, error: Boolean) {
        val e = DebugEntry(System.currentTimeMillis(), category, Redact.text(message), detail?.let(Redact::text), error)
        val next = (_entries.value + e).takeLast(MAX)
        _entries.value = next
        try {
            if (file.length() > MAX_FILE_BYTES) file.writeText(next.joinToString("\n", postfix = "\n") { LanistaApi.json.encodeToString(it) })
            else file.appendText(LanistaApi.json.encodeToString(e) + "\n")
        } catch (_: java.io.IOException) {
            // Protokoll ist Nebensache: Schreibfehler duerfen den Sync nicht stoeren
        }
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        file.delete()
    }

    fun export(): String = _entries.value.joinToString("\n") { LanistaApi.json.encodeToString(it) }

    companion object {
        private const val MAX = 500
        private const val MAX_FILE_BYTES = 1_000_000L
    }
}

/** Schwaerzt JWTs, Bearer-Header und Passwort-Felder in Logtexten. */
object Redact {
    private val jwt = Regex("""eyJ[\w-]+\.[\w-]+\.[\w-]+""")
    private val bearer = Regex("""(?i)bearer\s+[\w.-]+""")
    // JSON-String inklusive Escapes (\" und \\), sonst endet die Schwaerzung am ersten \" im Passwort
    private val secretField = Regex(""""(password|token)"\s*:\s*"(?:[^"\\]|\\.)*"""")

    fun text(s: String): String = s
        .replace(secretField) { "\"${it.groupValues[1]}\":\"REDACTED\"" }
        .replace(bearer, "Bearer REDACTED")
        .replace(jwt, "REDACTED.JWT")
}
