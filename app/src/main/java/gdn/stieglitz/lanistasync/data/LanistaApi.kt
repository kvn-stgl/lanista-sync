package gdn.stieglitz.lanistasync.data

import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Unofficial client for the Lanista GraphQL backend.
 * Reconstructed from com.lanista.LanistaPhone 3558.5.42, see docs/API.md.
 */
class LanistaApi(
    private val http: HttpClient = defaultHttpClient(),
    private val endpoint: String = ENDPOINT,
    private val pauseMillis: Long = 500,
    private val debug: DebugSink = NoDebug,
) {
    private var requestCount = 0

    suspend fun login(email: String, password: String, bu: Int? = null): String {
        val vars = buildJsonObject {
            put("email", email)
            put("password", password)
            put("bu", bu)
        }
        val data: LoginData = call("Login", Queries.LOGIN, vars, token = null)
        return data.login?.token ?: throw LanistaException("Login returned no token")
    }

    suspend fun timeline(token: String, limit: Int = 21, cursor: String? = null): Timeline {
        val vars = buildJsonObject {
            put("group", "DAY")
            put("limit", limit)
            if (cursor != null) put("cursor", cursor)
        }
        return call<TimelineData>("ProtocollTimeline", Queries.TIMELINE, vars, token).protocollTimeline
    }

    suspend fun dayDetails(token: String, day: String): List<Protocoll> {
        val vars = buildJsonObject { put("date", day) }
        return call<DayDetailsData>("ProtocollDayDetails", Queries.DAY_DETAILS, vars, token)
            .protocollDayDetails?.protocolls.orEmpty()
    }

    suspend fun exercise(token: String, exerciseId: String, language: String): Exercise? {
        val vars = buildJsonObject {
            put("exerciseId", exerciseId)
            put("language", language)
        }
        return call<ExerciseData>("Exercise", Queries.EXERCISE, vars, token).exercise
    }

    suspend fun weights(token: String): List<ValueRecord> =
        call<MeasurementsData>("Measurements", Queries.MEASUREMENTS, JsonObject(emptyMap()), token)
            .measurements?.weights.orEmpty()

    private suspend inline fun <reified T> call(
        operation: String,
        query: String,
        variables: JsonObject,
        token: String?,
    ): T {
        if (requestCount++ > 0 && pauseMillis > 0) delay(pauseMillis) // go easy on the server
        val started = System.nanoTime()
        // Never log login variables (email, password)
        val varsForLog = if (operation == "Login") "(not logged)" else Redact.text(variables.toString())
        val text: String
        val status: Int
        try {
            val res = http.post(endpoint) {
                contentType(ContentType.Application.Json)
                // lib/apollo.js authLink: lowercase header name, "Bearer <token>"
                if (token != null) header("authorization", "Bearer $token")
                setBody(GqlRequest(operation, query, variables))
            }
            status = res.status.value
            text = res.bodyAsText()
        } catch (e: Exception) {
            debug.log(DebugCategory.HTTP, "$operation failed after ${ms(started)} ms: ${e.javaClass.simpleName}",
                "variables=$varsForLog\n${e.message}", error = true)
            throw e
        }
        val response = runCatching { json.decodeFromString<GqlResponse<T>>(text) }.getOrElse {
            debug.log(DebugCategory.HTTP, "$operation HTTP $status, response not readable", Redact.text(text.take(RAW_PREVIEW)), error = true)
            throw LanistaException("$operation: HTTP $status, unexpected response")
        }
        val errors = response.errors.orEmpty()
        debug.log(
            DebugCategory.HTTP,
            "$operation HTTP $status, ${ms(started)} ms, ${text.length} B" + if (errors.isEmpty()) "" else ", ${errors.size} errors",
            "variables=$varsForLog\n\n" + Redact.text(text.take(RAW_PREVIEW)) + if (text.length > RAW_PREVIEW) "\n…" else "",
            error = errors.isNotEmpty(),
        )
        if (errors.isNotEmpty()) {
            val msg = errors.joinToString("; ") { it.message }
            // lib/apollo.js errorLink: these messages log the user out in the Lanista app
            if (AUTH_ERRORS.any { msg.contains(it, ignoreCase = true) }) throw AuthExpiredException(msg)
            throw LanistaException("$operation: $msg")
        }
        return response.data ?: throw LanistaException("$operation: empty response")
    }

    private fun ms(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000

    companion object {
        const val ENDPOINT = "https://mobile.lanista-training.com/graphql"
        private val AUTH_ERRORS = listOf("invalid token", "jwt expired", "user not found")
        private const val RAW_PREVIEW = 4000

        /** JWT claims without signature verification, only for display in developer mode. */
        fun jwtClaims(token: String): Map<String, String> = runCatching {
            val payload = token.split(".")[1]
            val bytes = java.util.Base64.getUrlDecoder().decode(payload.padEnd((payload.length + 3) / 4 * 4, '='))
            json.parseToJsonElement(String(bytes)).jsonObject.mapValues { it.value.toString().trim('"') }
        }.getOrDefault(emptyMap())

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = true
            coerceInputValues = true
        }

        fun defaultHttpClient() = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) { requestTimeoutMillis = 30_000 }
            expectSuccess = false // GraphQL errors arrive in the body
        }
    }
}

open class LanistaException(message: String) : Exception(message)
/** A source rejected the login; the stored login is dropped and the user has to log in again. */
open class AuthExpiredException(message: String) : LanistaException(message)

@Serializable
data class GqlRequest(val operationName: String, val query: String, val variables: JsonObject)

@Serializable
data class GqlResponse<T>(val data: T? = null, val errors: List<GqlError>? = null)

@Serializable
data class GqlError(val message: String = "?")

@Serializable data class LoginData(val login: LoginToken? = null)
@Serializable data class LoginToken(val token: String? = null)

@Serializable data class TimelineData(val protocollTimeline: Timeline)
@Serializable
data class Timeline(
    val items: List<TimelineItem> = emptyList(),
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
)

@Serializable
data class TimelineItem(
    val key: String? = null,
    /** YYYY-MM-DD (verified live) */
    val day: String,
    val sets: Int? = null,
    val workouts: Int? = null,
    val weight: Double? = null,
    val cardio: Int? = null,
    val cardioSeconds: Int? = null,
    val muscles: List<Int> = emptyList(),
)

@Serializable data class DayDetailsData(val protocollDayDetails: DayDetails? = null)
@Serializable data class DayDetails(val date: String? = null, val protocolls: List<Protocoll>? = null)

/** One set. Units: see docs/API.md. */
@Serializable
data class Protocoll(
    val id: String,
    /** Epoch ms as a string; time zone contradictory (docs/API.md, U2) */
    val execution_date: String? = null,
    /** Epoch ms as a string, time of saving (assumed to be true UTC) */
    val last_change: String? = null,
    val formated_date: String? = null,
    val weight: Double? = null,
    /** 0=kg, 1=bpm, 2=km, 3=watt, 4=km/h */
    val intensity_unit: Int? = null,
    val repetitions: Int? = null,
    val round: Int? = null,
    /** 0=reps, 1=seconds, 2=minutes, 3=hours */
    val training_unit: Int? = null,
    val self_protocolled: Boolean? = null,
    val exercise_id: String? = null,
    val muscle: Int? = null,
    val isEndurance: Boolean? = null,
)

@Serializable data class ExerciseData(val exercise: Exercise? = null)
@Serializable
data class Exercise(val id: String, val name: String? = null, val isCardio: Boolean? = null)

@Serializable data class MeasurementsData(val measurements: Measurements? = null)
@Serializable data class Measurements(val weights: List<ValueRecord>? = null)
@Serializable
data class ValueRecord(val id: String, val value: Double? = null, val record_date: String? = null)

/** GraphQL documents exactly as in the Lanista app (queries/index.js, mutations/index.js). */
object Queries {
    const val LOGIN = """mutation Login(${'$'}email: String!, ${'$'}password: String!, ${'$'}bu: Int) {
  login(email: ${'$'}email, password: ${'$'}password, bu: ${'$'}bu) { token }
}"""

    const val TIMELINE = """query ProtocollTimeline(${'$'}group: ProtocollGroup!, ${'$'}limit: Int, ${'$'}cursor: String) {
  protocollTimeline(group: ${'$'}group, limit: ${'$'}limit, cursor: ${'$'}cursor) {
    items { key day startDate endDate sets days workouts weight cardio cardioSeconds muscles }
    nextCursor
    hasMore
  }
}"""

    const val DAY_DETAILS = """query ProtocollDayDetails(${'$'}date: String!) {
  protocollDayDetails(date: ${'$'}date) {
    date
    protocolls {
      id execution_date last_change formated_date formated_week formated_month formated_year
      weight intensity_unit repetitions round training_unit start_image end_image
      self_protocolled exercise_id muscle isEndurance
    }
  }
}"""

    const val EXERCISE = """query Exercise(${'$'}exerciseId: ID!, ${'$'}language: String) {
  exercise(exerciseId: ${'$'}exerciseId, language: ${'$'}language) { id name muscle isCardio }
}"""

    const val MEASUREMENTS = """query Measurements {
  measurements { weights { id value record_date } }
}"""
}
