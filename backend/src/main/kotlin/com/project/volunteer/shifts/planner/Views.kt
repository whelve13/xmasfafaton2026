package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift

data class Seat(val personId: String, val name: String, val source: Source, val attendanceRecorded: Boolean)

data class Candidate(val personId: String, val name: String)

data class ShiftView(
    val shift: Shift, val assigned: Int, val missing: Int, val open: Int, val covered: Boolean,
    val eligible: Int, val note: String?, val volunteers: List<Seat>, val candidates: List<Candidate>
)

data class Summary(
    val shifts: Int, val requiredSeats: Int, val assignedSeats: Int, val missingSeats: Int,
    val uncovered: List<String>
)

data class PlanView(
    val eventId: String, val version: Long, val revision: Long, val saved: Boolean,
    val shifts: List<ShiftView>, val unassigned: List<Candidate>, val summary: Summary
)

private fun order(shifts: Collection<Shift>) = shifts.sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId }))

private fun shortage(shift: Shift, eligible: Int, missing: Int) = when {
    missing == 0 -> null
    eligible < shift.min -> "${shift.post} needs $missing more ${if (missing == 1) "person" else "people"}: " +
        "only $eligible can work the whole shift, and ${shift.min} are required."
    else -> "${shift.post} needs $missing more ${if (missing == 1) "person" else "people"}: everyone who " +
        "is available is needed in an overlapping shift."
}

private fun shiftView(plan: Plan, shift: Shift): ShiftView {
    val seats = plan.seats(shift.shiftId)
    val missing = maxOf(0, shift.min - seats.size)
    val eligible = plan.people.values.count { it.availableFor(shift) }
    val seated = seats.map { it.personId }.toSet()
    val candidates = if (seats.size >= shift.max) emptyList() else plan.people.values
        .filter { it.personId !in seated && plan.refusalFor(plan.assignments, shift.shiftId, it.personId) == null }
        .sortedWith(compareBy({ it.displayName.lowercase() }, { it.personId }))
        .map { Candidate(it.personId, it.displayName) }
    val volunteers = seats.map {
        Seat(it.personId, plan.people.getValue(it.personId).displayName, it.source, plan.recorded(it))
    }.sortedWith(compareBy({ it.name.lowercase() }, { it.personId }))
    return ShiftView(shift, seats.size, missing, maxOf(0, shift.max - seats.size), missing == 0, eligible,
        shortage(shift, eligible, missing), volunteers, candidates)
}

internal fun planView(plan: Plan, saved: Boolean): PlanView {
    val views = order(plan.shifts.values).map { shiftView(plan, it) }
    val busy = plan.assignments.map { it.personId }.toSet()
    val idle = plan.people.values.filter { it.personId !in busy }
        .sortedWith(compareBy({ it.displayName.lowercase() }, { it.personId }))
        .map { Candidate(it.personId, it.displayName) }
    val summary = Summary(views.size, views.sumOf { it.shift.min }, plan.assignments.size,
        views.sumOf { it.missing }, views.filter { !it.covered }.map { it.shift.shiftId })
    return PlanView(plan.event, plan.state.version, plan.snapshot.revision, saved, views, idle, summary)
}

data class ShiftMinutes(val shiftId: String, val status: String, val minutes: Int)

data class PersonHours(
    val personId: String, val name: String, val minutes: Int, val label: String, val shifts: List<ShiftMinutes>
)

data class HoursView(
    val totalMinutes: Int, val totalLabel: String, val pending: Int, val present: Int, val late: Int,
    val absent: Int, val people: List<PersonHours>, val provisional: Boolean = true
)

internal fun statusOf(plan: Plan, a: Assignment) = plan.mark(a.shiftId, a.personId)?.status?.name ?: "PENDING"

internal fun hoursView(plan: Plan): HoursView {
    val all = plan.allAssignments()
    val rows = all.groupBy { it.personId }.map { (id, list) ->
        val shifts = list.sortedBy { it.shiftId }.map { ShiftMinutes(it.shiftId, statusOf(plan, it), plan.minutes(it)) }
        val minutes = shifts.sumOf { it.minutes }
        PersonHours(id, plan.people.getValue(id).displayName, minutes, durationText(minutes), shifts)
    }.sortedWith(compareBy({ it.name.lowercase() }, { it.personId }))
    val states = all.groupingBy { statusOf(plan, it) }.eachCount()
    val total = rows.sumOf { it.minutes }
    return HoursView(total, durationText(total), states["PENDING"] ?: 0, states["PRESENT"] ?: 0,
        states["LATE"] ?: 0, states["ABSENT"] ?: 0, rows)
}

data class StrategyResult(
    val strategy: String, val fillOptional: Boolean, val requiredSeats: Int, val maxSeats: Int,
    val assignedSeats: Int, val optionalSeatsFilled: Int, val missingSeats: Int, val uncovered: List<String>,
    val volunteersAssigned: Int, val unassigned: List<Candidate>
)

// Same plan version and intake revision for every strategy, so the numbers are comparable.
data class StrategyComparison(
    val eventId: String, val version: Long, val revision: Long, val strategies: List<StrategyResult>
)

internal fun strategyOf(name: String, optional: Boolean, view: PlanView): StrategyResult {
    val people = view.shifts.flatMap { it.volunteers }.map { it.personId }.toSet().size
    val aboveMinimum = view.shifts.sumOf { maxOf(0, it.assigned - it.shift.min) }
    return StrategyResult(name, optional, view.summary.requiredSeats, view.shifts.sumOf { it.shift.max },
        view.summary.assignedSeats, aboveMinimum, view.summary.missingSeats, view.summary.uncovered, people,
        view.unassigned)
}
