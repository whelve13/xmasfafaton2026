package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.intake.PortalEnrollmentSync
import com.project.volunteer.shifts.intake.IntakeError

// Request bodies tolerate missing fields: the JSON mapper here does not apply Kotlin defaults, so
// every field is nullable and the rules below supply the defaults.
data class GenerateRequest(
    val preview: Boolean? = null, val keepManual: Boolean? = null, val fillOptional: Boolean? = null,
    val expectedVersion: Long? = null
) {
    val dryRun get() = preview == true
    val keep get() = keepManual != false
    val optional get() = fillOptional != false
}

data class SeatRequest(val shiftId: String? = null, val personId: String? = null, val expectedVersion: Long? = null)

data class MoveRequest(
    val personId: String? = null, val fromShiftId: String? = null, val toShiftId: String? = null,
    val expectedVersion: Long? = null
)

internal fun required(value: String?, name: String): String = value?.trim()?.takeIf { it.isNotEmpty() }
    ?: throw IntakeError("INVALID_INPUT", "Missing $name.", HTTP_BAD_REQUEST)

private fun refuse(r: Refusal): Nothing = conflict(r.code, r.message)

// Organizer-only planning: generate, view and edit assignments.
class PlanService(
    private val kit: PlanKit,
    private val access: PlanAccess,
    private val portalSync: PortalEnrollmentSync = PortalEnrollmentSync.NONE
) {
    fun view(event: String, actor: String): PlanView {
        access.organizer(event, actor)
        portalSync.sync(event)
        return planView(kit.load(event), true)
    }

    // Organizers get full records. Coordinators only get an id and a first name.
    fun people(event: String, actor: String): List<Any> {
        val operator = access.operator(event, actor)
        val plan = kit.load(event)
        return if (operator.role == Role.ORGANIZER) {
            plan.snapshot.people().sortedBy { it.personId }
        } else {
            plan.people.keys.sorted().map { SafePerson(it, plan.labels.getValue(it)) }
        }
    }

    fun generate(event: String, actor: String, request: GenerateRequest): PlanView {
        access.organizer(event, actor)
        if (request.dryRun) {
            val plan = kit.load(event)
            return planView(plan.with(propose(plan, request)), false)
        }
        kit.update(event) { plan ->
            kit.requireVersion(plan, request.expectedVersion)
            Change(plan.state.copy(assignments = propose(plan, request)), Unit)
        }
        return planView(kit.load(event), true)
    }

    // Both staffing strategies computed from one loaded plan, so they share the version and revision.
    // Read-only: nothing is saved and nobody is notified.
    fun compare(event: String, actor: String, request: GenerateRequest): StrategyComparison {
        access.organizer(event, actor)
        val plan = kit.load(event)
        val strategies = listOf("MINIMUM" to false, "OPTIONAL_FILLED" to true).map { (name, optional) ->
            val view = planView(plan.with(propose(plan, request.copy(fillOptional = optional))), false)
            strategyOf(name, optional, view)
        }
        return StrategyComparison(event, plan.state.version, plan.snapshot.revision, strategies)
    }

    // Manual edits and anything with recorded attendance stay put. Active replacements occupy
    // those volunteers' time so regeneration never double-books them.
    private fun propose(plan: Plan, request: GenerateRequest): List<Assignment> {
        val fixed = plan.assignments.filter { (request.keep && it.source == Source.MANUAL) || plan.recorded(it) }
        val blocked = plan.replacements
            .filter { (it.attendance ?: plan.mark(it.shiftId, it.replacementPersonId))?.status != Status.ABSENT }
            .groupBy({ it.replacementPersonId }, { plan.shifts[it.shiftId] })
            .mapValues { (_, list) -> list.filterNotNull() }
        return Generator(plan.shifts.values.toList(), plan.people.values.toList(), fixed, blocked)
            .run(request.optional)
    }

    fun assign(event: String, actor: String, request: SeatRequest): PlanView {
        access.organizer(event, actor)
        val shiftId = required(request.shiftId, "shiftId")
        val personId = required(request.personId, "personId")
        kit.update(event) { plan ->
            kit.requireVersion(plan, request.expectedVersion)
            val seat = Assignment(shiftId, personId, Source.MANUAL)
            plan.refusalFor(plan.assignments, seat.shiftId, seat.personId)?.let(::refuse)
            Change(plan.state.copy(assignments = plan.assignments + seat), Unit)
        }
        return planView(kit.load(event), true)
    }

    fun unassign(event: String, actor: String, shiftId: String, personId: String, expected: Long?): PlanView {
        access.organizer(event, actor)
        kit.update(event) { plan ->
            kit.requireVersion(plan, expected)
            val seat = plan.assignments.firstOrNull { it.shiftId == shiftId && it.personId == personId }
            if (seat != null && plan.recorded(seat)) protectedSeat()
            Change(plan.state.copy(assignments = plan.assignments - listOfNotNull(seat).toSet()), Unit)
        }
        return planView(kit.load(event), true)
    }

    fun move(event: String, actor: String, request: MoveRequest): PlanView {
        access.organizer(event, actor)
        val person = required(request.personId, "personId")
        val source = required(request.fromShiftId, "fromShiftId")
        val target = required(request.toShiftId, "toShiftId")
        kit.update(event) { plan ->
            kit.requireVersion(plan, request.expectedVersion)
            val from = plan.assignments.firstOrNull { it.shiftId == source && it.personId == person }
                ?: notFound("assignment")
            if (plan.recorded(from)) protectedSeat()
            val rest = plan.assignments - from
            plan.refusalFor(rest, target, person)?.let(::refuse)
            val seat = Assignment(target, person, Source.MANUAL)
            Change(plan.state.copy(assignments = rest + seat), Unit)
        }
        return planView(kit.load(event), true)
    }

    private fun protectedSeat(): Nothing = throw IntakeError(
        "ATTENDANCE_RECORDED", "Attendance is already recorded for this assignment. Clear it first.", HTTP_CONFLICT
    )
}
