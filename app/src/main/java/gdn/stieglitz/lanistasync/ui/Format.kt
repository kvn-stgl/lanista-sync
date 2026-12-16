package gdn.stieglitz.lanistasync.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Dates, times and numbers in the format of the current system language. */
object Fmt {
    private val locale: Locale get() = Locale.getDefault()

    /** Locale-appropriate pattern for a skeleton such as "EEEMMMd" (order and punctuation differ by language). */
    private fun skeleton(s: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, s), locale)

    fun dayLong(day: String) = runCatching {
        LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    }.getOrDefault(day)
    fun dayShort(day: String) = runCatching { LocalDate.parse(day).format(skeleton("EEEMMMd")) }.getOrDefault(day)
    fun month(day: String) = runCatching {
        LocalDate.parse(day).format(skeleton("LLLLyyyy")).replaceFirstChar { it.titlecase(locale) }
    }.getOrDefault(day)
    fun time(iso: String) = runCatching {
        OffsetDateTime.parse(iso).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    }.getOrDefault(iso)
    fun timeSec(epochMs: Long): String = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withLocale(locale))
    fun dateTime(epochMs: Long): String = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(skeleton("MMMdjmm"))
    fun num(v: Double?): String = v?.let { DecimalFormat("#,##0.##", DecimalFormatSymbols(locale)).format(it) } ?: "?"
    fun minutes(startIso: String, endIso: String) = runCatching {
        Duration.between(OffsetDateTime.parse(startIso), OffsetDateTime.parse(endIso)).toMinutes()
    }.getOrDefault(0L)

    /** "5 minutes ago", "in 3 hours", localized by Android. */
    fun relative(epochMs: Long, now: Long = System.currentTimeMillis()): String =
        DateUtils.getRelativeTimeSpanString(epochMs, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
