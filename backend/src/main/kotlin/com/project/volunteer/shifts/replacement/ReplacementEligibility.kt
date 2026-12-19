package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.PlanState
import com.project.volunteer.shifts.planner.Status
import com.project.volunteer.shifts.planner.availableFor
import com.project.volunteer.shifts.planner.collides

internal data class EligibilityContext(
    val snapshot: IntakeSnapshot,
    val planState: PlanState,
    val targetShift: Shift,
    val activeReplacements: List<ReplacementRecord>,
    val shiftsOverride: Map<String, Shift>? = null
) {
    val shiftsById: Map<String, Shift> = shiftsOverride ?: (snapshot.shifts.filter {
        it.shiftId !in planState.removedShifts && planState.customShifts.none { c -> c.shiftId == it.shiftId }
    } + planState.customShifts).associateBy { it.shiftId }
    val roster: Map<String, Person> = snapshot.roster()
        .filter { it.personId !in snapshot.skipped && it.personId !in snapshot.manualSkips }
        .associateBy { it.personId }
    val validAssignments: List<Assignment> = planState.assignments
        .filter { it.shiftId in shiftsById && it.personId in roster }
        .distinctBy { it.shiftId to it.personId }
    val eventReplacements: List<ReplacementRecord> = activeReplacements
        .filter { it.active && it.shiftId in shiftsById && it.personIdValid(roster) }
}

private fun ReplacementRecord.personIdValid(roster: Map<String, Person>) = replacementPersonId in roster

private fun ReplacementRecord.effectiveStatus(planState: PlanState): Status? =
    (attendance ?: planState.attendance.firstOrNull {
        it.shiftId == shiftId && it.personId == replacementPersonId
    })?.status

internal fun heldShifts(personId: String, ctx: EligibilityContext): List<Shift> {
    val assignedIds = ctx.validAssignments.filter { it.personId == personId }.map { it.shiftId }
    val replacementIds = ctx.eventReplacements
        .filter { it.replacementPersonId == personId && it.effectiveStatus(ctx.planState) != Status.ABSENT }
        .map { it.shiftId }
    return (assignedIds + replacementIds).distinct().mapNotNull { ctx.shiftsById[it] }
}

private fun isAbsentOnShift(personId: String, ctx: EligibilityContext): Boolean {
    val shiftId = ctx.targetShift.shiftId
    val origAbsent = ctx.planState.attendance.any {
        it.shiftId == shiftId && it.personId == personId && it.status == Status.ABSENT
    }
    val replAbsent = ctx.eventReplacements.any {
        it.shiftId == shiftId &&
            it.replacementPersonId == personId &&
            it.effectiveStatus(ctx.planState) == Status.ABSENT
    }
    return origAbsent || replAbsent
}

internal class CandidateRefusal(val code: String, val message: String)

internal fun candidateRefusal(personId: String, ctx: EligibilityContext): CandidateRefusal? {
    val person = ctx.roster[personId]
        ?: return CandidateRefusal("NOT_ELIGIBLE", "Voluntarul nu este eligibil pentru acest eveniment.")
    val target = ctx.targetShift
    val alreadyAssigned = ctx.validAssignments.any { it.shiftId == target.shiftId && it.personId == personId }
    val alreadyReplacing = ctx.eventReplacements.any {
        it.shiftId == target.shiftId && it.replacementPersonId == personId
    }
    val clash = heldShifts(personId, ctx).firstOrNull { it.shiftId != target.shiftId && it.collides(target) }
    return when {
        isAbsentOnShift(personId, ctx) ->
            CandidateRefusal("MARKED_ABSENT", "Voluntarul este deja marcat absent la această tură.")
        alreadyAssigned ->
            CandidateRefusal("ALREADY_ASSIGNED", "Voluntarul este deja repartizat la această tură.")
        alreadyReplacing ->
            CandidateRefusal("ALREADY_REPLACING", "Voluntarul este deja înlocuitor activ pentru această tură.")
        !person.availableFor(target) ->
            CandidateRefusal("NOT_AVAILABLE", "Voluntarul nu este disponibil pe întreaga tură.")
        clash != null ->
            CandidateRefusal("OVERLAP", "Voluntarul are deja o tură suprapusă (${clash.shiftId}).")
        else -> null
    }
}

internal fun eligibleCandidates(ctx: EligibilityContext): List<Person> =
    ctx.roster.values.filter { candidateRefusal(it.personId, ctx) == null }

// Allows replacing an absent seat even when originallyAssigned == shift.max,
// while protecting the shift against exceeding max effective staffing.
internal fun hasReplacementCapacity(shift: Shift, coverage: LiveCoverageView): Boolean =
    coverage.expectedEffectiveStaffing < shift.max
