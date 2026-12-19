package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError

internal const val UNPROCESSABLE = 422

private fun reject(message: String): Nothing = throw IntakeError("INVALID_TIME", message, UNPROCESSABLE)

// Present or late earns the time between the later of arrival and start and the earlier of
// departure and end. Absent and unmarked earn nothing. Marked shifts count as completed, because
// the event data carries weekdays and not calendar dates.
internal fun workedMinutes(shift: Shift, mark: Attendance?): Int {
    val span = shift.span()
    if (mark == null || mark.status == Status.ABSENT || span == null) return 0
    val from = maxOf(span.start, minutesOf(mark.arrival) ?: span.start)
    val to = minOf(span.end, minutesOf(mark.departure) ?: span.end)
    return maxOf(0, to - from)
}

private fun clean(text: String?, label: String): Int? {
    if (text.isNullOrBlank()) return null
    return minutesOf(text) ?: reject("$label must look like 09:15.")
}

// Returns the normalized arrival and departure, or throws a 422 for impossible input.
internal fun checkTimes(shift: Shift, status: Status, arrival: String?, departure: String?): Pair<String?, String?> {
    val span = shift.span() ?: reject("The shift has no valid time.")
    if (status == Status.ABSENT) return null to null
    val from = clean(arrival, "Arrival")
    val to = clean(departure, "Departure")
    if (status == Status.LATE && (from == null || from <= span.start)) {
        reject("Late needs an arrival after the shift start.")
    }
    if (from != null && from >= span.end) reject("Arrival is after the shift ends.")
    if (to != null && to <= maxOf(from ?: span.start, span.start)) reject("Departure must be after arrival.")
    return from?.let(::clockText) to to?.let(::clockText)
}
