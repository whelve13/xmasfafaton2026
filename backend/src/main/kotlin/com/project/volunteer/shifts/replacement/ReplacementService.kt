package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.planner.Change
import com.project.volunteer.shifts.planner.HTTP_BAD_REQUEST
import com.project.volunteer.shifts.planner.HTTP_CONFLICT
import com.project.volunteer.shifts.planner.HTTP_FORBIDDEN
import com.project.volunteer.shifts.planner.HTTP_NOT_FOUND
import com.project.volunteer.shifts.planner.Plan
import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanState
import com.project.volunteer.shifts.planner.Status
import com.project.volunteer.shifts.planner.safeLabels
import java.time.Clock
import java.util.UUID

internal const val DEFAULT_RECOMMENDATION_LIMIT = 3
private const val MSG_NO_CANDIDATES = "Nu există voluntari disponibili pentru această tură."
private const val MSG_NO_NEED = "Tura are deja suficienți voluntari; nu este necesar un înlocuitor."

private fun requireText(value: String?, field: String): String =
    value?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw IntakeError("INVALID_INPUT", "Lipsește câmpul $field.", HTTP_BAD_REQUEST)

private fun rejectConflict(code: String, message: String): Nothing =
    throw IntakeError(code, message, HTTP_CONFLICT)

private fun replacementStatus(ctx: EventContext, record: ReplacementRecord): Status? =
    (record.attendance ?: ctx.planState.attendance.firstOrNull {
        it.shiftId == record.shiftId && it.personId == record.replacementPersonId
    })?.status

private data class EventContext(
    val eventId: String,
    val snapshot: IntakeSnapshot,
    val planState: PlanState,
    val shifts: Map<String, Shift>,
    val replacements: List<ReplacementRecord>,
    val labels: Map<String, String>
) {
    fun coverage(shiftId: String): LiveCoverageView {
        val shift = shifts[shiftId]
            ?: throw IntakeError("NOT_FOUND", "Tura nu există în acest eveniment.", HTTP_NOT_FOUND)
        return computeLiveCoverage(
            CoverageInput(
                eventId = eventId, shift = shift,
                assignments = planState.assignments, attendance = planState.attendance,
                activeReplacements = replacements, labels = labels,
                intakeRevision = snapshot.revision, planVersion = planState.version
            )
        )
    }
}

// Organizers and coordinators inside their scope. Everyone else gets the same 403.
private fun requireScope(access: PlanAccess, eventId: String, shiftId: String, actor: String) {
    if (!access.operator(eventId, actor).covers(shiftId)) {
        throw IntakeError("FORBIDDEN", "Nu aveți acces la această tură.", HTTP_FORBIDDEN)
    }
}

class ReplacementService(
    private val kit: PlanKit,
    private val access: PlanAccess,
    private val clock: Clock = Clock.systemUTC()
) {
    fun liveCoverage(eventId: String, shiftId: String, actor: String): LiveCoverageView {
        requireScope(access, eventId, shiftId, actor)
        return toContext(kit.load(eventId)).coverage(shiftId)
    }

    // Organizers only, the replacement screen. Coordinators cover absences through ShiftExtras.
    fun recommendCandidates(
        eventId: String,
        shiftId: String,
        actor: String,
        query: RecommendationQuery = RecommendationQuery()
    ): ReplacementRecommendationsView {
        access.organizer(eventId, actor)
        return candidates(eventId, shiftId, query)
    }

    // Callers have already checked the actor's scope.
    internal fun candidates(
        eventId: String,
        shiftId: String,
        query: RecommendationQuery = RecommendationQuery()
    ): ReplacementRecommendationsView {
        val limit = query.limit ?: DEFAULT_RECOMMENDATION_LIMIT
        if (limit <= 0) {
            throw IntakeError("INVALID_INPUT", "Limita trebuie să fie pozitivă.", HTTP_BAD_REQUEST)
        }
        val ctx = toContext(kit.load(eventId))
        val coverage = ctx.coverage(shiftId)
        query.absentPersonId?.trim()?.takeIf { it.isNotEmpty() }?.let { absentId ->
            requireAbsentOnShift(ctx, shiftId, absentId)
        }
        val needed = coverage.remainingReplacementNeed > 0 && hasReplacementCapacity(coverage.shift, coverage)
        if (!needed) {
            return ReplacementRecommendationsView(
                eventId, coverage.shift, false, coverage.remainingReplacementNeed,
                0, 0, MSG_NO_NEED, emptyList(), coverage
            )
        }
        val eligCtx = EligibilityContext(ctx.snapshot, ctx.planState, coverage.shift, ctx.replacements, ctx.shifts)
        val ranked = rankCandidates(eligibleCandidates(eligCtx), eligCtx, ctx.labels)
        val selected = if (query.includeAll) ranked else ranked.take(limit)
        val message = if (ranked.isEmpty()) MSG_NO_CANDIDATES else null
        return ReplacementRecommendationsView(
            eventId, coverage.shift, true, coverage.remainingReplacementNeed,
            ranked.size, selected.size, message, selected, coverage
        )
    }

    // Persists replacement atomically via PlanKit.update (guards planVersion + intakeRevision and retries).
    fun confirmReplacement(
        eventId: String,
        shiftId: String,
        actor: String,
        body: ConfirmReplacementBody
    ): ReplacementConfirmationView {
        access.organizer(eventId, actor)
        return confirm(eventId, shiftId, actor, body) { access.organizer(eventId, actor) }
    }

    // Callers have already checked the actor's scope. authorize runs again on every attempt against the
    // plan about to change, so access lost between the check and the save is still refused.
    internal fun confirm(
        eventId: String,
        shiftId: String,
        actor: String,
        body: ConfirmReplacementBody,
        authorize: (Plan) -> Unit = {}
    ): ReplacementConfirmationView {
        val targetShiftId = requireText(shiftId, "shiftId")
        val absentId = requireText(body.absentPersonId, "absentPersonId")
        val candidateId = requireText(body.replacementPersonId, "replacementPersonId")
        return kit.update(eventId) { plan ->
            authorize(plan)
            val ctx = toContext(plan)
            verifyVersions(ctx, body.expectedVersion, body.expectedIntakeRevision)
            val coverage = ctx.coverage(targetShiftId)
            requireAbsentOnShift(ctx, targetShiftId, absentId)
            checkExistingVacancy(ctx, targetShiftId, absentId, candidateId)?.let { existing ->
                return@update Change(plan.state, toConfirmationView(ctx, existing, coverage, false))
            }
            verifyVacancyAndEligibility(ctx, coverage, candidateId)
            val record = ReplacementRecord(
                replacementId = "r_${UUID.randomUUID()}",
                eventId = eventId, shiftId = targetShiftId,
                replacedPersonId = absentId, replacementPersonId = candidateId,
                confirmedBy = actor, confirmedAt = clock.millis(),
                intakeRevision = plan.snapshot.revision, planVersion = plan.state.version
            )
            val nextState = plan.state.copy(replacements = plan.state.replacements + record)
            val nextPlan = Plan(eventId, plan.snapshot, nextState.copy(version = plan.state.version + 1))
            val nextCtx = toContext(nextPlan)
            Change(nextState, toConfirmationView(nextCtx, record, nextCtx.coverage(targetShiftId), true))
        }
    }

    private fun toContext(plan: Plan): EventContext {
        val active = plan.state.replacements.filter { it.active && it.eventId == plan.event }
        val labels = safeLabels(plan.snapshot.people())
        return EventContext(plan.event, plan.snapshot, plan.state, plan.shifts, active, labels)
    }

    private fun toConfirmationView(
        ctx: EventContext,
        record: ReplacementRecord,
        coverage: LiveCoverageView,
        created: Boolean
    ): ReplacementConfirmationView {
        val hasMark = record.attendance != null || ctx.planState.attendance.any {
            it.shiftId == record.shiftId && it.personId == record.replacementPersonId
        }
        val view = ConfirmedReplacementView(
            replacementId = record.replacementId,
            eventId = record.eventId,
            shiftId = record.shiftId,
            replacedVolunteer = SafePerson(record.replacedPersonId, ctx.labels[record.replacedPersonId] ?: "Volunteer"),
            replacementVolunteer = SafePerson(
                record.replacementPersonId,
                ctx.labels[record.replacementPersonId] ?: "Volunteer"
            ),
            confirmedBy = record.confirmedBy,
            confirmedAt = record.confirmedAt,
            awaitingCheckIn = !hasMark,
            intakeRevision = record.intakeRevision,
            planVersion = ctx.planState.version
        )
        return ReplacementConfirmationView(created = created, replacement = view, coverage = coverage)
    }

    private fun verifyVersions(ctx: EventContext, expectedVersion: Long?, expectedIntakeRevision: Long?) {
        if (expectedIntakeRevision != null && expectedIntakeRevision != ctx.snapshot.revision) {
            rejectConflict("STALE_REVISION", "Datele de import s-au modificat. Reîncărcați înainte de confirmare.")
        }
        if (expectedVersion != null && expectedVersion != ctx.planState.version) {
            rejectConflict("STALE_PLAN", "Planul s-a modificat între timp. Reîncărcați și încercați din nou.")
        }
    }

    private fun requireAbsentOnShift(ctx: EventContext, shiftId: String, personId: String) {
        val assigned = ctx.planState.assignments.any { it.shiftId == shiftId && it.personId == personId }
        val mark = ctx.planState.attendance.firstOrNull { it.shiftId == shiftId && it.personId == personId }
        if (!assigned || mark?.status != Status.ABSENT) {
            rejectConflict("NOT_ABSENT", "Voluntarul selectat nu este marcat ABSENT la această tură.")
        }
    }

    private fun checkExistingVacancy(
        ctx: EventContext,
        shiftId: String,
        absentId: String,
        candidateId: String
    ): ReplacementRecord? {
        val existing = ctx.replacements.firstOrNull {
            it.active && it.shiftId == shiftId && it.replacedPersonId == absentId &&
                replacementStatus(ctx, it) != Status.ABSENT
        } ?: return null
        if (existing.replacementPersonId == candidateId) return existing
        rejectConflict("VACANCY_ALREADY_FILLED", "Această absență are deja un înlocuitor confirmat.")
    }

    private fun verifyVacancyAndEligibility(ctx: EventContext, coverage: LiveCoverageView, candidateId: String) {
        if (coverage.remainingReplacementNeed <= 0) {
            rejectConflict("NO_REPLACEMENT_NEEDED", MSG_NO_NEED)
        }
        if (!hasReplacementCapacity(coverage.shift, coverage)) {
            rejectConflict("FULL", "Tura ${coverage.shift.shiftId} a atins deja capacitatea maximă.")
        }
        val eligCtx = EligibilityContext(ctx.snapshot, ctx.planState, coverage.shift, ctx.replacements, ctx.shifts)
        candidateRefusal(candidateId, eligCtx)?.let { refusal -> rejectConflict(refusal.code, refusal.message) }
    }
}
