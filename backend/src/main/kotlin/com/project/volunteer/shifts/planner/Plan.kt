package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.replacement.ReplacementRecord

internal const val HTTP_NOT_FOUND = 404
internal const val HTTP_BAD_REQUEST = 400
private const val MAX_TRIES = 5

internal fun notFound(what: String): Nothing =
    throw IntakeError("NOT_FOUND", "Unknown $what for this event.", HTTP_NOT_FOUND)

internal fun conflict(code: String, message: String): Nothing = throw IntakeError(code, message, HTTP_CONFLICT)

// The imported data plus the saved plan. Assignments that no longer match the roster or the
// shifts (after a re-import) are ignored instead of trusted.
internal class Plan(val event: String, val snapshot: IntakeSnapshot, val state: PlanState) {
    val shifts: Map<String, Shift> = (snapshot.shifts.filter {
        it.shiftId !in state.removedShifts && state.customShifts.none { c -> c.shiftId == it.shiftId }
    } + state.customShifts).associateBy { it.shiftId }
    val people: Map<String, Person> = snapshot.roster().associateBy { it.personId }
    val assignments: List<Assignment> = state.assignments
        .filter { it.shiftId in shifts && it.personId in people }.distinctBy { it.shiftId to it.personId }
    val replacements: List<ReplacementRecord> = state.replacements
        .filter {
            it.active && it.shiftId in shifts && it.replacementPersonId in people &&
                assignments.none { a -> a.shiftId == it.shiftId && a.personId == it.replacementPersonId }
        }.distinctBy { it.shiftId to it.replacementPersonId }
    val labels: Map<String, String> by lazy { safeLabels(people.values) }

    fun seats(shiftId: String) = assignments.filter { it.shiftId == shiftId }

    fun allAssignments(): List<Assignment> = (
        assignments + replacements.map { Assignment(it.shiftId, it.replacementPersonId, Source.MANUAL) }
    ).distinctBy { it.shiftId to it.personId }

    fun held(personId: String, from: List<Assignment> = assignments): List<Shift> {
        val orig = from.filter { it.personId == personId }.map { it.shiftId }
        val repl = replacements.filter {
            it.replacementPersonId == personId &&
                (it.attendance ?: mark(it.shiftId, it.replacementPersonId))?.status != Status.ABSENT
        }.map { it.shiftId }
        return (orig + repl).distinct().mapNotNull { shifts[it] }
    }

    fun mark(shiftId: String, personId: String) =
        state.attendance.firstOrNull { it.shiftId == shiftId && it.personId == personId }

    fun recorded(a: Assignment) = mark(a.shiftId, a.personId) != null

    fun minutes(a: Assignment) = shifts[a.shiftId]?.let { workedMinutes(it, mark(a.shiftId, a.personId)) } ?: 0

    fun with(next: List<Assignment>) = Plan(event, snapshot, state.copy(assignments = next))

    // absent seats do not count against the maximum when someone covers for them.
    fun refusalFor(list: List<Assignment>, shiftId: String, personId: String, absent: Int = 0): Refusal? {
        val shift = shifts[shiftId] ?: notFound("shift")
        val person = people[personId] ?: notFound("person")
        val activeRepl = replacements.count {
            it.shiftId == shiftId &&
                it.replacementPersonId != personId &&
                list.none { a -> a.shiftId == shiftId && a.personId == it.replacementPersonId } &&
                (it.attendance ?: mark(shiftId, it.replacementPersonId))?.status != Status.ABSENT
        }
        val others = list.filter { it.shiftId == shiftId }.size + activeRepl - absent
        return refusal(person, shift, held(personId, list), others)
    }
}

internal class Change<T>(val state: PlanState, val result: T)

// Loads and saves plans. Every change re-reads and revalidates, so two requests competing for the
// last seat cannot both win. The loser sees the real reason, not a generic failure.
class PlanKit(
    private val intake: IntakeStore, private val store: PlanStore,
    private val listener: PlanListener = PlanListener.NONE
) {
    internal fun load(event: String): Plan {
        val snapshot = intake.read(event)
        if (snapshot.shifts.isEmpty() && store.read(event).customShifts.isEmpty()) throw IntakeError(
            "NO_PLAN", "Import volunteers and shifts for this event first.", HTTP_NOT_FOUND
        )
        return Plan(event, snapshot, store.read(event))
    }

    internal fun loadAllowingEmpty(event: String): Plan = Plan(event, intake.read(event), store.read(event))

    internal fun <T> update(event: String, block: (Plan) -> Change<T>): T = updateWith(event, false, block)

    internal fun <T> updateAllowingEmpty(event: String, block: (Plan) -> Change<T>): T = updateWith(event, true, block)

    private fun <T> updateWith(event: String, allowEmpty: Boolean, block: (Plan) -> Change<T>): T {
        repeat(MAX_TRIES) {
            val plan = if (allowEmpty) loadAllowingEmpty(event) else load(event)
            val change = block(plan)
            val unchanged = change.state == plan.state
            val saved = unchanged || trySave(event, plan.state.version, plan.snapshot.revision, change.state)
            if (saved && !unchanged) announce(plan, change.state)
            if (saved) return change.result
        }
        stale()
    }

    // Told only after the save went through, and never able to undo it.
    private fun announce(plan: Plan, next: PlanState) {
        val before = personShifts(plan)
        val after = personShifts(Plan(plan.event, plan.snapshot, next))
        if (before == after) return
        try {
            listener.assignmentsChanged(plan.event, before, after, plan.snapshot)
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            org.slf4j.LoggerFactory.getLogger(PlanKit::class.java)
                .warn("Plan listener failed for event {}: {}", plan.event, e.javaClass.simpleName)
        }
    }

    private fun personShifts(plan: Plan): Map<String, List<Shift>> = plan.allAssignments()
        .groupBy({ it.personId }, { plan.shifts.getValue(it.shiftId) })
        .mapValues { (_, shifts) -> shifts.sortedBy { it.shiftId } }

    // A conflict on either counter reloads the intake data and the plan, then recomputes the change.
    private fun trySave(event: String, expected: Long, intakeRevision: Long, next: PlanState): Boolean = try {
        store.save(event, expected, intakeRevision, next)
        true
    } catch (e: IntakeError) {
        if (e.code != "STALE_REVISION") throw e
        false
    }

    internal fun requireVersion(plan: Plan, expected: Long?) {
        if (expected != null && expected != plan.state.version) {
            conflict("STALE_PLAN", "The plan changed since you loaded it. Reload and retry.")
        }
    }
}
