package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters

internal const val DEFAULT_SHIFT_TIMEZONE = "Europe/Chisinau"
private const val DEFAULT_REMINDER_TRIGGER = "-PT30M"
private const val ICS_MAX_OCTETS = 75
private const val MAX_FILE_NAME_LENGTH = 64
private const val CALENDAR_PROD_ID = "-//Volunteer//Shift Schedule//EN"
private const val CALENDAR_UID_DOMAIN = "volunteer"
private const val ICS_CONTENT_TYPE = "text/calendar; charset=utf-8"
internal const val ICS_MEDIA_TYPE = ICS_CONTENT_TYPE

private val ICS_UTC_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    .withZone(ZoneOffset.UTC)

data class CalendarEventMeta(
    val title: String? = null,
    val startDate: LocalDate? = null,
    val location: String? = null
)

data class CalendarShift(
    val eventId: String,
    val personId: String,
    val meta: CalendarEventMeta,
    val shift: Shift,
    val sequence: Long,
    val status: String
)

internal fun resolveShiftDate(day: String, baseDate: LocalDate?): LocalDate? = when (day.trim().uppercase()) {
    "SAT" -> baseDate?.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
    "SUN" -> baseDate?.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
    else -> try {
        LocalDate.parse(day.trim())
    } catch (_: DateTimeParseException) {
        null
    }
}

internal fun resolveShiftInstants(
    day: String,
    start: String,
    end: String,
    baseDate: LocalDate?,
    zone: ZoneId
): Pair<Instant, Instant>? = try {
    val date = resolveShiftDate(day, baseDate) ?: return null
    val startTime = LocalTime.parse(start.trim())
    val endTime = LocalTime.parse(end.trim())
    val startDateTime = date.atTime(startTime)
    val endDate = if (!endTime.isAfter(startTime)) date.plusDays(1) else date
    val endDateTime = endDate.atTime(endTime)
    startDateTime.atZone(zone).toInstant() to endDateTime.atZone(zone).toInstant()
} catch (_: DateTimeParseException) {
    null
}

internal fun escapeIcsText(value: String): String = value
    .replace("\\", "\\\\")
    .replace(";", "\\;")
    .replace(",", "\\,")
    .replace("\r\n", "\\n")
    .replace("\r", "\\n")
    .replace("\n", "\\n")

// Fold lines at 75 UTF-8 octets without splitting multibyte codepoints or surrogate pairs.
internal fun foldIcsLine(line: String): String {
    if (line.toByteArray(StandardCharsets.UTF_8).size <= ICS_MAX_OCTETS) return line
    val out = StringBuilder()
    var octets = 0
    var i = 0
    while (i < line.length) {
        val codePoint = line.codePointAt(i)
        val charCount = Character.charCount(codePoint)
        val piece = line.substring(i, i + charCount)
        val pieceOctets = piece.toByteArray(StandardCharsets.UTF_8).size
        if (octets > 0 && octets + pieceOctets > ICS_MAX_OCTETS) {
            out.append("\r\n ")
            octets = 1
        }
        out.append(piece)
        octets += pieceOctets
        i += charCount
    }
    return out.toString()
}

internal fun safeIcsFileName(raw: String?, fallback: String): String {
    val folded = Normalizer.normalize(raw.orEmpty(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(MAX_FILE_NAME_LENGTH)
        .trim('-')
    return "${folded.ifEmpty { fallback }}.ics"
}

internal fun calendarFileName(title: String?, eventId: String?, shiftId: String?): String = when {
    eventId != null && shiftId != null -> safeIcsFileName("${title.orEmpty()}-$shiftId", "shift-$shiftId")
    eventId != null -> safeIcsFileName(title, "event-shifts")
    else -> "volunteer-shifts.ics"
}

internal fun calendarItemsForEvent(
    plan: Plan,
    target: String,
    actor: String,
    meta: CalendarEventMeta,
    zone: ZoneId,
    shiftId: String?
): Pair<List<CalendarShift>, Boolean> {
    val personId = plan.state.links.firstOrNull { it.userId == actor }?.personId
    if (personId == null) {
        return emptyList<CalendarShift>() to false
    }
    val assigned = plan.allAssignments()
        .filter { it.personId == personId && (shiftId == null || it.shiftId == shiftId) }
        .sortedWith(
            compareBy(
                { plan.shifts[it.shiftId]?.day.orEmpty() },
                { plan.shifts[it.shiftId]?.start.orEmpty() },
                { it.shiftId }
            )
        )
    var hasMatch = false
    val items = assigned.mapNotNull { seat ->
        plan.shifts[seat.shiftId]?.let { shift ->
            hasMatch = true
            resolveShiftInstants(shift.day, shift.start, shift.end, meta.startDate, zone)?.let {
                CalendarShift(target, personId, meta, shift, plan.state.version, statusOf(plan, seat))
            }
        }
    }
    return items to hasMatch
}

// RFC 5545 calendar export for a volunteer's own assigned shifts. Never includes contact data or check-in codes.
internal fun buildIcs(
    items: List<CalendarShift>,
    zone: ZoneId,
    clock: Clock,
    calendarName: String = "Volunteer Shifts",
    reminderTrigger: String = DEFAULT_REMINDER_TRIGGER
): String {
    val stamp = ICS_UTC_FORMAT.format(clock.instant())
    val lines = mutableListOf(
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "PRODID:$CALENDAR_PROD_ID",
        "CALSCALE:GREGORIAN",
        "METHOD:PUBLISH",
        "X-WR-CALNAME:${escapeIcsText(calendarName)}",
        "X-WR-TIMEZONE:${zone.id}"
    )

    for (item in items) {
        val (startInstant, endInstant) = resolveShiftInstants(
            item.shift.day, item.shift.start, item.shift.end, item.meta.startDate, zone
        ) ?: continue
        val eventTitle = item.meta.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Volunteer event"
        val summary = "${item.shift.post} — $eventTitle"
        val description = buildString {
            append("Event: ").append(eventTitle)
            append("\nShift: ").append(item.shift.shiftId).append(" (").append(item.shift.post).append(')')
            append("\nHours: ").append(item.shift.start).append("–").append(item.shift.end)
            append(" (").append(zone.id).append(')')
            append("\nStatus: ").append(item.status)
        }
        val uid = "${item.eventId}-${item.shift.shiftId}-${item.personId}@$CALENDAR_UID_DOMAIN"

        lines += "BEGIN:VEVENT"
        lines += "UID:${escapeIcsText(uid)}"
        lines += "DTSTAMP:$stamp"
        lines += "DTSTART:${ICS_UTC_FORMAT.format(startInstant)}"
        lines += "DTEND:${ICS_UTC_FORMAT.format(endInstant)}"
        lines += "SEQUENCE:${item.sequence.coerceAtLeast(0)}"
        lines += "SUMMARY:${escapeIcsText(summary)}"
        lines += "DESCRIPTION:${escapeIcsText(description)}"
        item.meta.location?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "LOCATION:${escapeIcsText(it)}"
        }
        lines += "STATUS:${if (item.status == "ABSENT") "CANCELLED" else "CONFIRMED"}"
        lines += "BEGIN:VALARM"
        lines += "ACTION:DISPLAY"
        lines += "DESCRIPTION:${escapeIcsText("Shift starting soon: $summary")}"
        lines += "TRIGGER:$reminderTrigger"
        lines += "END:VALARM"
        lines += "END:VEVENT"
    }

    lines += "END:VCALENDAR"
    return lines.joinToString("\r\n", transform = ::foldIcsLine) + "\r\n"
}
