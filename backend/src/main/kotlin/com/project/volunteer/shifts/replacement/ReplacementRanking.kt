package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.fold
import com.project.volunteer.shifts.planner.span

private const val REASON_AVAILABLE = "Disponibil pe întreaga tură"
private const val REASON_PREFERRED = "Preferă acest post"
private const val REASON_NO_OVERLAP = "Nu are ture suprapuse"
private const val REASON_NO_SHIFTS = "Nu are alte ture repartizate"
private const val REASON_FEWER_HOURS = "Are mai puține ore repartizate"

private data class ScoredCandidate(
    val person: Person,
    val label: String,
    val preferredMatch: Boolean,
    val assignedMinutes: Int,
    val assignedShiftCount: Int
)

private fun shiftDuration(shift: Shift): Int {
    val interval = shift.span() ?: return 0
    return interval.end - interval.start
}

private fun preferredMatches(person: Person, targetShift: Shift): Boolean {
    val preferred = person.preferredPost?.trim().orEmpty()
    return preferred.isNotEmpty() && fold(preferred) == fold(targetShift.post)
}

private fun buildReasons(candidate: ScoredCandidate, maxAssignedMinutes: Int): List<RecommendationReason> = buildList {
    add(RecommendationReason(RecommendationReasonCode.AVAILABLE_FULL_SHIFT, REASON_AVAILABLE))
    if (candidate.preferredMatch) {
        add(RecommendationReason(RecommendationReasonCode.PREFERRED_POST_MATCH, REASON_PREFERRED))
    }
    add(RecommendationReason(RecommendationReasonCode.NO_OVERLAPPING_SHIFTS, REASON_NO_OVERLAP))
    if (candidate.assignedShiftCount == 0) {
        add(RecommendationReason(RecommendationReasonCode.NO_PRIOR_ASSIGNMENTS, REASON_NO_SHIFTS))
    } else if (candidate.assignedMinutes < maxAssignedMinutes) {
        add(RecommendationReason(RecommendationReasonCode.FEWER_ASSIGNED_HOURS, REASON_FEWER_HOURS))
    }
}

// Deterministic, explainable ranking using zero PII and zero randomness:
// 1. Matching preferred post, 2. Fewer assigned minutes, 3. Fewer assigned shifts, 4. Stable personId.
internal fun rankCandidates(
    eligible: List<Person>,
    ctx: EligibilityContext,
    labels: Map<String, String>
): List<ReplacementCandidateView> {
    if (eligible.isEmpty()) return emptyList()
    val scored = eligible.map { person ->
        val shifts = heldShifts(person.personId, ctx)
        ScoredCandidate(
            person = person,
            label = labels[person.personId] ?: "Volunteer",
            preferredMatch = preferredMatches(person, ctx.targetShift),
            assignedMinutes = shifts.sumOf(::shiftDuration),
            assignedShiftCount = shifts.size
        )
    }.sortedWith(
        compareBy<ScoredCandidate>(
            { !it.preferredMatch },
            { it.assignedMinutes },
            { it.assignedShiftCount },
            { it.person.personId }
        )
    )
    val maxMinutes = scored.maxOf { it.assignedMinutes }
    return scored.map {
        ReplacementCandidateView(
            personId = it.person.personId,
            label = it.label,
            preferredPostMatch = it.preferredMatch,
            assignedMinutes = it.assignedMinutes,
            assignedShiftCount = it.assignedShiftCount,
            reasons = buildReasons(it, maxMinutes)
        )
    }
}
