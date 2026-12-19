package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.intake.IntakeError
import java.time.Clock

data class ScanRequest(val code: String? = null)

internal fun spreadsheetSafe(text: String): String {
    val value = if (text.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$text" else text
    return if (value.any { it in ",\"\n\r" }) "\"" + value.replace("\"", "\"\"") + "\"" else value
}

// Extras around absences, QR check-in and export. Coordinators may use the first three inside
// their scope. The export is for organizers.
class ShiftExtras(
    private val kit: PlanKit, private val access: PlanAccess, private val clock: Clock = Clock.systemUTC()
) {
    private fun seatedWithoutAbsent(plan: Plan, shiftId: String) =
        plan.seats(shiftId).count { plan.mark(it.shiftId, it.personId)?.status != Status.ABSENT }

    // People who could take a seat: available, not busy elsewhere, and a seat is free once absent
    // volunteers are not counted.
    fun replacements(event: String, actor: String, shiftId: String): List<SafePerson> {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        val plan = kit.load(event)
        val shift = plan.shifts[shiftId] ?: notFound("shift")
        val seated = seatedWithoutAbsent(plan, shiftId)
        val taken = plan.seats(shiftId).map { it.personId }.toSet()
        return plan.people.values.filter {
            it.personId !in taken && refusal(it, shift, plan.held(it.personId), seated) == null
        }.map { SafePerson(it.personId, plan.labels.getValue(it.personId)) }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.personId }))
    }

    // Quick swap: add a replacement. The absent person keeps their seat and their absent record.
    fun cover(event: String, actor: String, shiftId: String, personId: String): RosterView {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        kit.update(event) { plan ->
            val absent = plan.seats(shiftId).count { plan.mark(it.shiftId, it.personId)?.status == Status.ABSENT }
            plan.refusalFor(plan.assignments, shiftId, personId, absent)?.let { conflict(it.code, it.message) }
            val seat = Assignment(shiftId, personId, Source.MANUAL)
            Change(plan.state.copy(assignments = plan.assignments + seat), Unit)
        }
        return rosterView(kit.load(event), shiftId)
    }

    // Marks a volunteer present from their own code. Repeats and earlier marks are kept as they are.
    fun scan(event: String, actor: String, shiftId: String, request: ScanRequest): RosterRow {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        val given = request.code.orEmpty()
        return kit.update(event) { plan ->
            val seat = plan.allAssignments().firstOrNull {
                it.shiftId == shiftId && CheckInCodes.matches(plan, it, given)
            }
                ?: throw IntakeError("INVALID_CODE", "This code does not belong to this shift.", HTTP_NOT_FOUND)
            if (plan.mark(shiftId, seat.personId) != null) return@update Change(plan.state, rosterRow(plan, seat))
            val mark = Attendance(shiftId, seat.personId, Status.PRESENT, null, null, actor, clock.millis())
            val state = plan.state.copy(attendance = plan.state.attendance + mark)
            Change(state, rosterRow(Plan(event, plan.snapshot, state), seat))
        }
    }

    // One row per assignment. Names and hours only: never contacts or age.
    fun hoursCsv(event: String, actor: String): String {
        access.organizer(event, actor)
        val plan = kit.load(event)
        val rows = plan.allAssignments().sortedWith(
            compareBy({ it.shiftId }, { plan.people.getValue(it.personId).displayName })
        )
        val lines = rows.map { a ->
            val shift = plan.shifts.getValue(a.shiftId)
            val cells = listOf(plan.people.getValue(a.personId).displayName, shift.shiftId, shift.post, shift.day,
                shift.start, shift.end, statusOf(plan, a), plan.minutes(a).toString())
            cells.joinToString(",", transform = ::spreadsheetSafe)
        }
        return (listOf("name,shift,post,day,start,end,status,minutes") + lines).joinToString("\r\n") + "\r\n"
    }
}
