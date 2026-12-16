package gdn.stieglitz.lanistasync.ui

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val de = Locale.GERMANY
    private val dayLong = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", de)
    private val dayShort = DateTimeFormatter.ofPattern("EEE, d. MMM", de)
    private val month = DateTimeFormatter.ofPattern("MMMM yyyy", de)
    private val time = DateTimeFormatter.ofPattern("HH:mm", de)
    private val timeSec = DateTimeFormatter.ofPattern("HH:mm:ss", de)
    private val dateTime = DateTimeFormatter.ofPattern("d. MMM, HH:mm", de)
    private val num = DecimalFormat("#,##0.##", DecimalFormatSymbols(de))

    fun dayLong(day: String) = runCatching { LocalDate.parse(day).format(dayLong) }.getOrDefault(day)
    fun dayShort(day: String) = runCatching { LocalDate.parse(day).format(dayShort) }.getOrDefault(day)
    fun month(day: String) = runCatching { LocalDate.parse(day).format(month).replaceFirstChar { it.uppercase() } }.getOrDefault(day)
    fun time(iso: String) = runCatching { OffsetDateTime.parse(iso).format(time) }.getOrDefault(iso)
    fun timeSec(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(timeSec)
    fun dateTime(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(dateTime)
    fun num(v: Double?) = v?.let(num::format) ?: "?"
    fun minutes(startIso: String, endIso: String) = runCatching {
        Duration.between(OffsetDateTime.parse(startIso), OffsetDateTime.parse(endIso)).toMinutes()
    }.getOrDefault(0L)

    fun relative(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        val d = Duration.ofMillis(now - epochMs)
        return when {
            d.isNegative -> "in ${Duration.ofMillis(epochMs - now).toHumanShort()}"
            d.toMinutes() < 1 -> "gerade eben"
            else -> "vor ${d.toHumanShort()}"
        }
    }

    private fun Duration.toHumanShort(): String = when {
        toMinutes() < 60 -> "${toMinutes()} Min."
        toHours() < 48 -> "${toHours()} Std."
        else -> "${toDays()} Tagen"
    }
}
