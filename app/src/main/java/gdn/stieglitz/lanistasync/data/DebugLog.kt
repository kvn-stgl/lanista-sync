package gdn.stieglitz.lanistasync.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** Log for developer mode. Never contains the token or the password. */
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

/**
 * In-memory ring buffer (last [MAX] entries) plus a JSON Lines file. The file is appended to
 * and cut back to the last [MAX] entries once it holds [MAX_FILE_ENTRIES] or [MAX_FILE_BYTES],
 * so it never keeps more than that (the privacy policy states these limits).
 */
class DebugLog(private val file: File) : DebugSink {
    constructor(context: Context) : this(File(context.filesDir, "debug.jsonl"))

    private val _entries = MutableStateFlow(load())
    private var linesInFile = runCatching { if (file.exists()) file.useLines { it.count() } else 0 }.getOrDefault(0)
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
            if (linesInFile >= MAX_FILE_ENTRIES || file.length() > MAX_FILE_BYTES) {
                file.writeText(next.joinToString("\n", postfix = "\n") { LanistaApi.json.encodeToString(it) })
                linesInFile = next.size
            } else {
                file.appendText(LanistaApi.json.encodeToString(e) + "\n")
                linesInFile++
            }
        } catch (_: java.io.IOException) {
            // Logging is secondary: write errors must not disturb the sync
        }
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        file.delete()
        linesInFile = 0
    }

    fun export(): String = _entries.value.joinToString("\n") { LanistaApi.json.encodeToString(it) }

    companion object {
        const val MAX = 500
        const val MAX_FILE_ENTRIES = 2 * MAX
        const val MAX_FILE_BYTES = 1_000_000L
    }
}

/** Redacts JWTs, bearer headers and password/token fields in log text. */
object Redact {
    private val jwt = Regex("""eyJ[\w-]+\.[\w-]+\.[\w-]+""")
    private val bearer = Regex("""(?i)bearer\s+[^\s"',;]+""") // Technogym tokens contain | + / =
    // Whole JSON string including escapes (\" and \\); otherwise redaction would stop at the first \" in a password
    private val secretField = Regex(""""(password|token)"\s*:\s*"(?:[^"\\]|\\.)*"""")

    fun text(s: String): String = s
        .replace(secretField) { "\"${it.groupValues[1]}\":\"REDACTED\"" }
        .replace(bearer, "Bearer REDACTED")
        .replace(jwt, "REDACTED.JWT")
}
