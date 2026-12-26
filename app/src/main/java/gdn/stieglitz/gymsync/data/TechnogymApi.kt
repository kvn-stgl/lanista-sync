package gdn.stieglitz.gymsync.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.delay
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Unofficial client for Technogym's mywellness cloud, read-only. See docs/API-TECHNOGYM.md.
 *
 * Fails closed: an answer that does not have the expected shape throws. The sync deletes what is
 * missing from a complete list, so "not understood" must never look like "nothing there".
 */
class TechnogymApi(
    private val http: HttpClient = defaultHttpClient(),
    /** Language of exercise names, e.g. de-DE */
    private val culture: () -> String = { "en-US" },
    private val pauseMillis: Long = 500,
    private val debug: DebugSink = NoDebug,
) {
    private var requestCount = 0

    /** @throws AuthExpiredException if the credentials are wrong, [MfaRequiredException] if the account needs a second factor */
    suspend fun login(credentials: TechnogymCredentials): TechnogymSession {
        val body = buildJsonObject {
            put("username", credentials.email)
            put("password", credentials.password)
            put("keepMeLoggedIn", true)
        }
        // Neither body is ever logged: the request holds the password, the response name and email
        val (status, text) = post("Login", "$CORE/v2/enduser/authentication/login", body, token = null, logBodies = false)
        val res = try {
            decode("Login", status, text, TechnogymLogin.serializer())
        } catch (e: TechnogymException) {
            if (status == 401) throw AuthExpiredException("Technogym login refused") // the status is enough
            throw e
        }
        if (res.result?.startsWith("Mfa") == true) throw MfaRequiredException()
        if (status == 401) throw AuthExpiredException("Technogym login refused: ${res.result}")
        if (status != 200 || res.result != "Success") throw TechnogymException("Login: HTTP $status, result ${res.result}")
        val facility = res.facilities.firstOrNull { !it.isDemo } ?: throw TechnogymException("Login: account has no gym")
        return TechnogymSession(
            token = res.token ?: throw TechnogymException("Login: no token"),
            userId = res.userContext?.id ?: throw TechnogymException("Login: no user ID"),
            facility = facility.url,
        )
    }

    /** Workouts between two days (inclusive). The filter may be ignored by the server: check the dates of the result. */
    suspend fun history(session: TechnogymSession, start: LocalDate, end: LocalDate): TechnogymHistory =
        call(session, "ActivityHistory", "Training/User/${session.userId}/ActivityHistory", buildJsonObject {
            put("startDay", partition(start))
            put("endDay", partition(end))
            put("justThisType", TechnogymHistoryItem.WORKOUT)
        }, TechnogymHistory.serializer())

    suspend fun workout(session: TechnogymSession, idCr: Long, partitionDate: Int): TechnogymWorkout =
        call(session, "Workout", "Training/User/${session.userId}/GetPerformedWorkoutSessionByIdCr", buildJsonObject {
            put("idCr", idCr)
            put("partitionDate", partitionDate)
        }, TechnogymWorkout.serializer())

    /** Everything a cardio machine recorded during one exercise, up to once per second. */
    suspend fun cardioLog(session: TechnogymSession, analyticsId: String): TechnogymCardioLog =
        call(session, "CardioLog", "Training/CardioLog/$analyticsId/Details", JsonObject(emptyMap()), TechnogymCardioLog.serializer()).also {
            // Channel names of many machines are not known yet, see docs/API-TECHNOGYM.md
            debug.log(DebugCategory.HTTP, "CardioLog ${it.equipmentType}: channels ${it.analytics?.descriptor.orEmpty().map { d -> d.name }}, " +
                "summary ${it.data.map { p -> "${p.property} [${p.unit}]" }}, ${it.analytics?.hr.orEmpty().size} heart rate samples")
        }

    private suspend fun <T : Any> call(session: TechnogymSession, name: String, path: String, body: JsonObject, serializer: KSerializer<T>): T {
        val (status, text) = post(name, "$SERVICES/${session.facility}/$path", body, session.token, logBodies = true)
        if (status == 401) throw rejected(name)
        val envelope = decode(name, status, text, TechnogymEnvelope.serializer(serializer))
        val errors = envelope.errors.orEmpty()
        if (errors.any { it.field == TOKEN_NOT_VALID || it.details == TOKEN_NOT_VALID }) throw rejected(name)
        if (errors.isNotEmpty()) throw TechnogymException("$name: " + errors.joinToString("; ") { it.errorMessage ?: it.type ?: "?" })
        if (status !in 200..299) throw TechnogymException("$name: HTTP $status")
        // A token lasts one hour, but every answer brings a new one
        envelope.token?.takeIf { it.isNotEmpty() }?.let { session.token = it }
        return envelope.data ?: throw TechnogymNoDataException("$name: answer without data")
    }

    /** Ends the run; the next one logs in again, so this is no reason to drop the credentials. */
    private fun rejected(name: String) = IOException("Technogym $name: session rejected")

    private suspend fun post(name: String, url: String, body: JsonObject, token: String?, logBodies: Boolean): Pair<Int, String> {
        if (requestCount++ > 0 && pauseMillis > 0) delay(pauseMillis) // go easy on the server
        val started = System.nanoTime()
        fun ms() = (System.nanoTime() - started) / 1_000_000
        val bodyForLog = if (logBodies) body.toString() else "(not logged)"
        val (status, text) = try {
            val res = http.post("$url?_c=${culture()}") {
                header("X-MWAPPS-APPID", APP_ID)
                header("X-MWAPPS-CLIENT", "enduserweb")
                header("X-MWAPPS-CLIENTVERSION", "2.0.1-1021,enduserweb")
                if (token != null) header("Authorization", "Bearer $token")
                setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
            res.status.value to res.bodyAsText()
        } catch (e: Exception) {
            debug.log(DebugCategory.HTTP, "Technogym $name failed after ${ms()} ms: ${e.javaClass.simpleName}", "body=$bodyForLog", error = true)
            throw e
        }
        val shown = if (logBodies) Redact.text(text).take(RAW_PREVIEW) else "(not logged)"
        debug.log(DebugCategory.HTTP, "Technogym $name HTTP $status, ${ms()} ms, ${text.length} B", "body=$bodyForLog\n\n$shown", error = status !in 200..299)
        // Worth another try later, unlike an answer we do not understand
        if (status == 429) throw IOException("Technogym $name: HTTP $status")
        if (status >= 500) throw TechnogymServerException("Technogym $name: HTTP $status")
        return status to text
    }

    private fun <T> decode(name: String, status: Int, text: String, serializer: DeserializationStrategy<T>): T = try {
        json.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        // The message of the exception quotes the input, so only its type is passed on
        throw TechnogymException("$name: HTTP $status, unexpected answer (${e.javaClass.simpleName})")
    }

    companion object {
        private const val CORE = "https://core.mywellness.com"
        private const val SERVICES = "https://services.mywellness.com"
        /** Public ID of Technogym's own web app; the server refuses unknown apps */
        private const val APP_ID = "EC1D38D7-D359-48D0-A60C-D8C0B8FB9DF9"
        private const val TOKEN_NOT_VALID = "TokenNotValid"
        private const val RAW_PREVIEW = 4000
        private val json = LanistaApi.json

        fun partition(day: LocalDate): Int = day.format(DateTimeFormatter.BASIC_ISO_DATE).toInt()

        fun defaultHttpClient() = HttpClient(OkHttp) {
            install(HttpTimeout) { requestTimeoutMillis = 60_000 } // the history can take several seconds
            expectSuccess = false
        }
    }
}

/** The answer was not understood or reports an error; asking again will not help. */
open class TechnogymException(message: String) : Exception(message)

/** How the server says that it does not know something. */
class TechnogymNoDataException(message: String) : TechnogymException(message)

/** The server failed on this request; it may work later, and others may work now. */
class TechnogymServerException(message: String) : IOException(message)

/** The app cannot answer a second factor. Counts as a rejected login, so the sync does not ask again and again. */
class MfaRequiredException : AuthExpiredException("Technogym account needs two-factor login")

/** Kept encrypted, because a Technogym login lasts one hour and cannot be renewed without the password. */
@Serializable
class TechnogymCredentials(val email: String, val password: String) {
    override fun toString() = "TechnogymCredentials(not shown)"
}

class TechnogymSession(var token: String, val userId: String, val facility: String) {
    override fun toString() = "TechnogymSession(not shown)"
}

@Serializable data class TechnogymEnvelope<T>(val data: T? = null, val errors: List<TechnogymError>? = null, val token: String? = null)
@Serializable data class TechnogymError(val type: String? = null, val errorMessage: String? = null, val field: String? = null, val details: String? = null)

@Serializable
data class TechnogymLogin(
    val result: String? = null,
    val token: String? = null,
    val userContext: User? = null,
    val facilities: List<Facility> = emptyList(),
) {
    @Serializable data class User(val id: String? = null)
    @Serializable data class Facility(val url: String, val isDemo: Boolean = false)
}

/** [items] has no default on purpose: a list without it is an answer we do not understand. */
@Serializable data class TechnogymHistory(val items: List<TechnogymHistoryItem>)

@Serializable
data class TechnogymHistoryItem(
    val type: String,
    /** yyyyMMdd */
    val partitionDate: Int,
    val idCr: Long? = null,
    val calories: Double? = null,
    val moves: Double? = null,
    val totalDurationInMinutes: Double? = null,
    val numberOfExerciseDoneWithGroups: Int? = null,
) {
    val day: LocalDate get() = LocalDate.parse(partitionDate.toString(), DateTimeFormatter.BASIC_ISO_DATE)

    companion object {
        const val WORKOUT = "WorkoutSession"
    }
}

/** One visit to the gym. Times are "yyyy-MM-dd HH:mm:ss +01:00". */
@Serializable
data class TechnogymWorkout(
    val idCr: Long,
    val startedOn: String,
    val displayName: String? = null,
    val name: String? = null,
    val physicalActivities: List<TechnogymExercise>,
)

@Serializable
data class TechnogymExercise(
    val physicalActivityName: String? = null,
    val equipmentName: String? = null,
    /** e.g. UprightBike, SelectorizedLegPress */
    val equipmentType: String? = null,
    val isCardio: Boolean = false,
    val analyticsId: String? = null,
    /** null if planned but not done */
    val performedPhysicalActivity: Performed? = null,
) {
    @Serializable
    data class Performed(
        val id: String? = null,
        /** End of the exercise */
        val doneOn: String? = null,
        val manuallyDone: Boolean = false,
        @SerialName("analiticsId") val analyticsId: String? = null, // sic
        val data: Data? = null,
    )

    @Serializable data class Data(val data: List<TechnogymProperty> = emptyList(), val steps: List<Step> = emptyList())
    @Serializable data class Step(val data: List<TechnogymProperty> = emptyList())
}

/**
 * [value] is in the base unit (seconds, metres, kg), [displayValue] in the unit [unit] shown to
 * the user. Numbers sometimes arrive as strings, hence JsonElement.
 */
@Serializable
data class TechnogymProperty(
    val physicalProperty: String,
    val value: JsonElement = JsonNull,
    val displayValue: JsonElement = JsonNull,
    @SerialName("unitOfMeasureShortString") val unit: String? = null,
) {
    val number get() = value.number()
    val shown get() = displayValue.number() ?: number
}

@Serializable
data class TechnogymCardioLog(
    val equipmentType: String? = null,
    val data: List<Summary> = emptyList(),
    @SerialName("analitics") val analytics: Analytics? = null, // sic
) {
    /** Unlike [TechnogymProperty], the number is already in the unit shown */
    @Serializable data class Summary(val property: String, val rawValue: JsonElement = JsonNull, @SerialName("uM") val unit: String? = null) {
        val number get() = rawValue.number()
    }

    @Serializable
    data class Analytics(val descriptor: List<Channel> = emptyList(), val samples: List<Sample> = emptyList(), val hr: List<Hr> = emptyList())

    /** Says which position in [Sample.vs] holds which value */
    @Serializable data class Channel(val i: JsonElement = JsonNull, val pr: Property? = null) {
        val index get() = i.number()?.toInt()
        val name get() = pr?.name
    }
    @Serializable data class Property(val name: String? = null)

    /** Sent when a value changes and valid until the next one. [t]: seconds since the start of the exercise */
    @Serializable data class Sample(val t: Double, val vs: List<JsonElement> = emptyList())
    @Serializable data class Hr(val t: Double, val hr: JsonElement = JsonNull)

    /** Readings of one channel in order, without gaps. */
    fun series(channel: String): List<Reading> {
        val index = analytics?.descriptor?.firstOrNull { it.name == channel }?.index ?: return emptyList()
        return analytics.samples.mapNotNull { s -> s.vs.getOrNull(index)?.number()?.let { Reading(s.t, it) } }.clean()
    }

    /** A strap without contact reports -1 or nothing. */
    fun heartRate(): List<Reading> = analytics?.hr.orEmpty()
        .mapNotNull { h -> h.hr.number()?.takeIf { it in 1.0..300.0 }?.let { Reading(h.t, it) } }.clean()

    /** When the strap had no contact: the last heart rate does not hold any longer from there. */
    fun heartRateLost(): List<Double> = analytics?.hr.orEmpty()
        .filter { h -> h.hr.number()?.takeIf { it in 1.0..300.0 } == null }.map { it.t }

    val channels: List<String> get() = analytics?.descriptor.orEmpty().mapNotNull { it.name }

    data class Reading(val t: Double, val value: Double)

    private fun List<Reading>.clean() = filter { it.t >= 0 && it.value.isFinite() }.distinctBy { it.t }.sortedBy { it.t }
}

private fun JsonElement.number(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
