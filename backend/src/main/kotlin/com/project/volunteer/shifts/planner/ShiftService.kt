package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError

private val idPattern = Regex("""[A-Za-z0-9_.-]{1,40}""")
private const val MAX_POST = 80

// Fields are nullable on purpose: the JSON mapper does not apply Kotlin defaults.
data class ShiftRequest(
    val day: String? = null, val start: String? = null, val end: String? = null, val post: String? = null,
    val min: Int? = null, val max: Int? = null, val confirm: Boolean? = null
)

private fun bad(message: String): Nothing = throw IntakeError("INVALID_INPUT", message, HTTP_BAD_REQUEST)

private fun cleanDay(text: String?) = when (text?.trim()?.uppercase()) {
    "SAT" -> "SAT"
    "SUN" -> "SUN"
    else -> bad("Day must be SAT or SUN.")
}

// Mirrors the intake rules: valid times, start before end, 0 <= min <= max and max > 0.
internal fun checkedShift(id: String, request: ShiftRequest): Shift {
    if (!idPattern.matches(id)) bad("Shift id may use letters, digits, dot, dash and underscore.")
    val start = minutesOf(request.start) ?: bad("Start must look like 09:00.")
    val end = minutesOf(request.end) ?: bad("End must look like 12:00.")
    if (start >= end) bad("Start must be before end.")
    val min = request.min ?: bad("Missing min.")
    val max = request.max ?: bad("Missing max.")
    if (min < 0 || max <= 0 || min > max) bad("Use 0 <= min <= max and max > 0.")
    val post = request.post.orEmpty().replace(Regex("""\p{Cntrl}"""), " ").trim()
    if (post.isEmpty() || post.length > MAX_POST) bad("Post must have 1 to $MAX_POST characters.")
    return Shift(id, cleanDay(request.day), clockText(start), clockText(end), post, min, max)
}

data class ShiftResult(val shift: Shift?, val removedSeats: List<String>, val plan: PlanView)

// Create, edit and delete shifts. Seats an edit makes impossible are dropped only after the
// organizer confirms, and anything with recorded attendance is protected.
class ShiftService(private val kit: PlanKit, private val access: PlanAccess) {
    private fun keep(plan: Plan, shift: Shift): Pair<List<Assignment>, List<Assignment>> {
        val rest = plan.assignments.filter { it.shiftId != shift.shiftId }
        val own = plan.seats(shift.shiftId)
            .sortedWith(compareBy({ !plan.recorded(it) }, { it.source != Source.MANUAL }, { it.personId }))
        val kept = mutableListOf<Assignment>()
        for (seat in own) {
            val person = plan.people.getValue(seat.personId)
            val held = plan.held(seat.personId, rest)
            if (refusal(person, shift, held, kept.size) == null) kept += seat
        }
        return kept to own.filter { it !in kept }
    }

    private fun names(plan: Plan, seats: List<Assignment>) =
        seats.map { plan.people.getValue(it.personId).displayName }.sorted()

    private fun guard(plan: Plan, dropped: List<Assignment>, confirm: Boolean?) {
        if (dropped.any { plan.recorded(it) }) {
            conflict("ATTENDANCE_RECORDED", "Attendance is already recorded, so this change is not allowed.")
        }
        if (dropped.isNotEmpty() && confirm != true) {
            conflict("WOULD_UNASSIGN", "This would remove ${dropped.size} assignment(s): " +
                "${names(plan, dropped).joinToString()}. Send confirm=true to continue.")
        }
    }

    fun save(event: String, actor: String, shiftId: String, request: ShiftRequest): ShiftResult {
        access.organizer(event, actor)
        val shift = checkedShift(shiftId.trim(), request)
        val dropped = kit.update(event) { plan ->
            val none = emptyList<Assignment>() to emptyList<Assignment>()
            val (kept, lost) = if (shift.shiftId in plan.shifts) keep(plan, shift) else none
            guard(plan, lost, request.confirm)
            val seats = plan.assignments.filter { it.shiftId != shift.shiftId } + kept
            val custom = plan.state.customShifts.filter { it.shiftId != shift.shiftId } + shift
            Change(plan.state.copy(
                assignments = seats, customShifts = custom, removedShifts = plan.state.removedShifts - shift.shiftId
            ), names(plan, lost))
        }
        return ShiftResult(shift, dropped, planView(kit.load(event), true))
    }

    fun remove(event: String, actor: String, shiftId: String, confirm: Boolean?): ShiftResult {
        access.organizer(event, actor)
        val dropped = kit.update(event) { plan ->
            if (shiftId !in plan.shifts) notFound("shift")
            val seats = plan.seats(shiftId)
            guard(plan, seats, confirm)
            val imported = plan.snapshot.shifts.any { it.shiftId == shiftId }
            Change(plan.state.copy(
                assignments = plan.assignments.filter { it.shiftId != shiftId },
                customShifts = plan.state.customShifts.filter { it.shiftId != shiftId },
                removedShifts = plan.state.removedShifts + listOfNotNull(shiftId.takeIf { imported }),
                // A coordinator scoped to this shift loses it. A grant left with no shifts opens nothing
                // (only allShifts opens the event), and a later shift with the same id is not inherited.
                coordinators = plan.state.coordinators.map { it.copy(shiftIds = it.shiftIds - shiftId) }
            ), names(plan, seats))
        }
        return ShiftResult(null, dropped, planView(kit.load(event), true))
    }
}
