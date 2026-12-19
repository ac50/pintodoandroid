package io.github.ac50.pintodo.core

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Times and days as they are written on the wire (design 5.4). Strict, and the same on every Android version. */
object WireTime {
    private val TIME = Regex("^([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,9})?)(?:Z|([+-])([0-9]{2}):([0-9]{2}))$")
    private val DAY = Regex("^([0-9]{4})-([0-9]{2})-([0-9]{2})$")

    // STRICT needs "uuuu": "yyyy" is the year of era and fails without an era.
    private val LOCAL = DateTimeFormatterBuilder()
        .appendPattern("uuuu-MM-dd'T'HH:mm:ss")
        .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true).optionalEnd()
        .toFormatter(Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)

    private val OUT = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    private val MIN_SECOND = LocalDateTime.of(0, 1, 1, 0, 0, 0).toEpochSecond(ZoneOffset.UTC)
    private val MAX_SECOND = LocalDateTime.of(9999, 12, 31, 23, 59, 59).toEpochSecond(ZoneOffset.UTC)

    /** A time by the reading rules of 5.4, floored to whole seconds; null when not accepted. */
    fun parse(text: String): Instant? {
        val m = TIME.matchEntire(text) ?: return null
        val local = try {
            LocalDateTime.parse(m.groupValues[1], LOCAL)
        } catch (e: DateTimeParseException) {
            return null
        }
        var offset = 0L
        if (m.groupValues[2].isNotEmpty()) {
            val hours = m.groupValues[3].toInt()
            val minutes = m.groupValues[4].toInt()
            if (hours > 23 || minutes > 59) return null
            offset = (hours * 3600L + minutes * 60L) * (if (m.groupValues[2] == "-") -1 else 1)
        }
        val seconds = local.toEpochSecond(ZoneOffset.UTC) - offset
        // After the offset is applied the UTC year must still be 0000-9999, or it could not be written back.
        if (seconds < MIN_SECOND || seconds > MAX_SECOND) return null
        return Instant.ofEpochSecond(seconds)
    }

    /** "2026-12-12T12:41:07Z": UTC, whole seconds, the fraction dropped. */
    fun format(time: Instant): String = OUT.format(second(time))

    /** A zero-padded yyyy-MM-dd that exists on the calendar; null otherwise. */
    fun parseDay(text: String): LocalDate? {
        val m = DAY.matchEntire(text) ?: return null
        return try {
            LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        } catch (e: DateTimeException) {
            null
        }
    }

    fun isDay(text: String): Boolean = parseDay(text) != null

    /** Local midnight at the start of [day], which must be a day. */
    fun startOfDay(day: String, zone: ZoneId): Instant =
        requireNotNull(parseDay(day)) { "not a day: $day" }.atStartOfDay(zone).toInstant()

    /** The day [days] after [day] (negative goes back); [day] must be a day. */
    fun plusDays(day: String, days: Long): String =
        requireNotNull(parseDay(day)) { "not a day: $day" }.plusDays(days).toString()

    /** The start of the minute, and of the second, that [time] falls in. */
    fun minute(time: Instant): Instant = time.truncatedTo(ChronoUnit.MINUTES)
    fun second(time: Instant): Instant = time.truncatedTo(ChronoUnit.SECONDS)
}
