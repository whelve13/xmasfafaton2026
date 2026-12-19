package com.project.volunteer.shifts.intake

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private fun formats(vararg patterns: String) = patterns.map {
    DateTimeFormatter.ofPattern(it).withResolverStyle(java.time.format.ResolverStyle.STRICT)
}
private val isoFormats = formats("uuuu-MM-dd H:mm[:ss]", "d.M.uuuu H:mm[:ss]")
private val dayFirst = formats("d/M/uuuu H:mm[:ss]")
private val monthFirst = formats("M/d/uuuu H:mm[:ss]")

private fun parse(raw: String, formats: List<DateTimeFormatter>) = formats.firstNotNullOfOrNull {
    runCatching { LocalDateTime.parse(raw.trim().replace('T', ' '), it) }.getOrNull()
}

// Google Forms writes 11/20/2026 9:11 (month first) in some locales and 20/11/2026 09:11 in others. A slash date
// that only fits one order decides itself; when both fit, the order the rest of the file proves wins (day first
// when nothing proves it).
internal fun timestamp(raw: String, preferMonthFirst: Boolean = false): LocalDateTime? {
    parse(raw, isoFormats)?.let { return it }
    val orders = if (preferMonthFirst) listOf(monthFirst, dayFirst) else listOf(dayFirst, monthFirst)
    return orders.firstNotNullOfOrNull { parse(raw, it) }
}

// True when some date in the file is only valid as month/day/year, which says the whole sheet uses that order.
internal fun monthFirstSheet(rows: List<Signup>) = rows.any {
    parse(it.timestamp, dayFirst) == null && parse(it.timestamp, monthFirst) != null
}
