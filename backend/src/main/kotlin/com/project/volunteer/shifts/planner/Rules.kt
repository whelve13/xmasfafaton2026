package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.contracts.Window

private val clockPattern = Regex("""^([01]?\d|2[0-3]):([0-5]\d)$""")
private const val HOUR = 60

internal fun minutesOf(text: String?): Int? {
    val parts = clockPattern.matchEntire(text.orEmpty().trim())?.groupValues ?: return null
    return parts[1].toInt() * HOUR + parts[2].toInt()
}

internal fun clockText(minutes: Int) = (minutes / HOUR).toString().padStart(2, '0') + ":" +
    (minutes % HOUR).toString().padStart(2, '0')

internal fun durationText(minutes: Int) = "${minutes / HOUR} h ${minutes % HOUR} min"

// Half-open interval on one day, so one shift may start exactly when another ends.
internal data class Span(val day: String, val start: Int, val end: Int) {
    fun overlaps(other: Span) = day == other.day && start < other.end && other.start < end
    fun contains(other: Span) = day == other.day && start <= other.start && other.end <= end
}

private fun span(day: String, start: String, end: String): Span? {
    val from = minutesOf(start)
    val to = minutesOf(end)
    return if (from == null || to == null || from >= to) null else Span(day, from, to)
}

internal fun Shift.span() = span(day, start, end)
internal fun Window.span() = span(day, start, end)

internal fun Shift.collides(other: Shift): Boolean {
    val a = span()
    val b = other.span()
    return a != null && b != null && a.overlaps(b)
}

private fun merged(spans: List<Span>): List<Span> = spans.sortedWith(compareBy({ it.day }, { it.start }))
    .fold(mutableListOf()) { out, next ->
        val last = out.lastOrNull()
        if (last != null && last.day == next.day && next.start <= last.end) {
            out[out.lastIndex] = last.copy(end = maxOf(last.end, next.end))
        } else {
            out += next
        }
        out
    }

// Available for the whole shift. Touching or overlapping windows count as one.
internal fun Person.availableFor(shift: Shift): Boolean {
    val target = shift.span() ?: return false
    return merged(windows.mapNotNull { it.span() }).any { it.contains(target) }
}

internal class Refusal(val code: String, val message: String)

// Same checks for automatic and manual changes. held is every shift the person already has.
internal fun refusal(person: Person, shift: Shift, held: List<Shift>, seated: Int): Refusal? {
    val clash = held.firstOrNull { it.shiftId != shift.shiftId && it.collides(shift) }
    return when {
        held.any { it.shiftId == shift.shiftId } ->
            Refusal("ALREADY_ASSIGNED", "${person.displayName} already has ${shift.shiftId}.")
        !person.availableFor(shift) ->
            Refusal("NOT_AVAILABLE", "${person.displayName} is not available for all of ${shift.shiftId}.")
        clash != null ->
            Refusal("OVERLAP", "${person.displayName} already works ${clash.shiftId} at the same time.")
        seated >= shift.max -> Refusal("FULL", "${shift.shiftId} already has its maximum of ${shift.max}.")
        else -> null
    }
}
