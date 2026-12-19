package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.replacement.CoverageInput
import com.project.volunteer.shifts.replacement.computeLiveCoverage

// Operational roster for coordinators. First names only: no contact, age or account data.
// replacing: the label of the absent volunteer this person covers. coveredBy: on an absent seat, the
// label of whoever covers it now. Labels only, like the rest of the roster.
data class RosterRow(
    val personId: String, val label: String, val status: String, val arrival: String?,
    val departure: String?, val minutes: Int, val rev: Int,
    val replacing: String? = null, val coveredBy: String? = null
)

data class Counts(val pending: Int, val present: Int, val late: Int, val absent: Int)

data class RosterView(val shift: Shift, val counts: Counts, val rows: List<RosterRow>)

data class RosterEntry(
    val shift: Shift, val assigned: Int, val counts: Counts,
    val expectedStaffing: Int = assigned, val replacements: Int = 0, val remainingNeed: Int = 0
)

internal fun rosterRow(plan: Plan, a: Assignment): RosterRow {
    val mark = plan.mark(a.shiftId, a.personId)
    val onShift = plan.replacements.filter { it.shiftId == a.shiftId }
    val replacing = onShift.firstOrNull { it.replacementPersonId == a.personId }?.replacedPersonId
    // An absent replacement no longer covers anyone, so the seat shows as open again.
    val coveredBy = if (mark?.status != Status.ABSENT) null else onShift.firstOrNull {
        it.replacedPersonId == a.personId &&
            (it.attendance ?: plan.mark(a.shiftId, it.replacementPersonId))?.status != Status.ABSENT
    }?.replacementPersonId
    return RosterRow(a.personId, plan.labels.getValue(a.personId), statusOf(plan, a), mark?.arrival,
        mark?.departure, plan.minutes(a), mark?.rev ?: 0, replacing?.let { plan.labels[it] },
        coveredBy?.let { plan.labels[it] })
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
            val live = computeLiveCoverage(
                CoverageInput(
                    plan.event, it, plan.assignments, plan.state.attendance, plan.replacements,
                    plan.labels, plan.snapshot.revision, plan.state.version
                )
            )
            RosterEntry(
                it, view.rows.size, view.counts,
                live.expectedEffectiveStaffing, live.confirmedReplacements, live.remainingReplacementNeed
            )
        }
