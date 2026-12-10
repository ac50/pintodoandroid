package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val zone: ZoneId = ZoneId.of("Asia/Shanghai")

private val withSeconds = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val withoutSeconds = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** Parses "2026-12-09 18:00" or "2026-12-09 18:00:37" in [zone]. */
fun at(text: String): Instant {
    val formatter = if (text.length > 16) withSeconds else withoutSeconds
    return LocalDateTime.parse(text, formatter).atZone(zone).toInstant()
}
