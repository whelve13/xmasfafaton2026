package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift

// Operational roster for coordinators. First names only: no contact, age or account data.
data class RosterRow(
    val personId: String, val label: String, val status: String, val arrival: String?,
    val departure: String?, val minutes: Int, val rev: Int
)

data class Counts(val pending: Int, val present: Int, val late: Int, val absent: Int)

data class RosterView(val shift: Shift, val counts: Counts, val rows: List<RosterRow>)

data class RosterEntry(val shift: Shift, val assigned: Int, val counts: Counts)

internal fun rosterRow(plan: Plan, a: Assignment): RosterRow {
    val mark = plan.mark(a.shiftId, a.personId)
    return RosterRow(a.personId, plan.labels.getValue(a.personId), statusOf(plan, a), mark?.arrival,
        mark?.departure, plan.minutes(a), mark?.rev ?: 0)
}

private fun counts(rows: List<RosterRow>) = Counts(
    rows.count { it.status == "PENDING" }, rows.count { it.status == "PRESENT" },
    rows.count { it.status == "LATE" }, rows.count { it.status == "ABSENT" }
)

internal fun rosterView(plan: Plan, shiftId: String): RosterView {
    val shift = plan.shifts[shiftId] ?: notFound("shift")
    val rows = plan.allAssignments().filter { it.shiftId == shiftId }.map { rosterRow(plan, it) }
        .sortedWith(compareBy({ it.label.lowercase() }, { it.personId }))
    return RosterView(shift, counts(rows), rows)
}

internal fun rosterEntries(plan: Plan, scope: Set<String>?): List<RosterEntry> =
    plan.shifts.values.filter { scope == null || it.shiftId in scope }
        .sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId })).map {
            val view = rosterView(plan, it.shiftId)
            RosterEntry(it, view.rows.size, view.counts)
        }
