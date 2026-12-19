package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.planner.Attendance
import com.project.volunteer.shifts.planner.PlanStore

enum class ShortageType {
    NONE,
    SCHEDULING_SHORTAGE,
    ABSENCE_SHORTAGE,
    COMBINED_SHORTAGE
}

enum class RecommendationReasonCode {
    AVAILABLE_FULL_SHIFT,
    PREFERRED_POST_MATCH,
    NO_OVERLAPPING_SHIFTS,
    NO_PRIOR_ASSIGNMENTS,
    FEWER_ASSIGNED_HOURS
}

// Represents a separate relief assignment linked to an absent volunteer's original seat.
// Original assignments and their ABSENT attendance records are never deleted or overwritten.
data class ReplacementRecord(
    val replacementId: String,
    val eventId: String,
    val shiftId: String,
    val replacedPersonId: String,
    val replacementPersonId: String,
    val confirmedBy: String,
    val confirmedAt: Long,
    val intakeRevision: Long,
    val planVersion: Long,
    val attendance: Attendance? = null,
    val active: Boolean = true
)

data class ConfirmReplacementRequest(
    val shiftId: String? = null,
    val absentPersonId: String? = null,
    val replacementPersonId: String? = null,
    val expectedIntakeRevision: Long? = null,
    val expectedPlanVersion: Long? = null
)

data class RecommendationQuery(
    val absentPersonId: String? = null,
    val limit: Int? = null,
    val includeAll: Boolean = false
)

data class RecommendationReason(
    val code: RecommendationReasonCode,
    val label: String
)

// Safe organizer recommendation DTO: never carries email, phone, age, notes, or raw availability text.
data class ReplacementCandidateView(
    val personId: String,
    val label: String,
    val preferredPostMatch: Boolean,
    val assignedMinutes: Int,
    val assignedShiftCount: Int,
    val reasons: List<RecommendationReason>
)

// Safe operational coverage view shared with organizers and in-scope coordinators.
data class LiveCoverageView(
    val eventId: String,
    val shift: Shift,
    val minRequired: Int,
    val maxAllowed: Int,
    val originallyAssigned: Int,
    val presentCount: Int,
    val lateCount: Int,
    val absentCount: Int,
    val pendingCount: Int,
    val confirmedReplacements: Int,
    val replacementsAwaitingCheckIn: Int,
    val actualAttendanceCount: Int,
    val expectedEffectiveStaffing: Int,
    val schedulingShortage: Int,
    val absenceInducedShortage: Int,
    val remainingReplacementNeed: Int,
    val shortageType: ShortageType,
    val actualCoveragePercent: Int,
    val plannedCoveragePercent: Int,
    val uncoveredAbsentVolunteers: List<SafePerson>,
    val intakeRevision: Long,
    val planVersion: Long
)

data class ReplacementRecommendationsView(
    val eventId: String,
    val shift: Shift,
    val replacementNeeded: Boolean,
    val remainingReplacementNeed: Int,
    val totalEligible: Int,
    val returnedCount: Int,
    val message: String?,
    val candidates: List<ReplacementCandidateView>,
    val coverage: LiveCoverageView
)

data class ReplacementConfirmationResult(
    val record: ReplacementRecord,
    val coverage: LiveCoverageView,
    val created: Boolean
)

data class ShiftHoursBreakdown(
    val shiftId: String,
    val totalWorkedMinutes: Int,
    val originalMinutes: Map<String, Int>,
    val replacementMinutes: Map<String, Int>
)

// Safe HTTP body for confirming a replacement. Nullable fields tolerate missing JSON properties.
data class ConfirmReplacementBody(
    val absentPersonId: String? = null,
    val replacementPersonId: String? = null,
    val expectedVersion: Long? = null,
    val expectedIntakeRevision: Long? = null
)

// Safe confirmation DTO returned over HTTP: never exposes contacts, age, notes, or raw signup data.
data class ConfirmedReplacementView(
    val replacementId: String,
    val eventId: String,
    val shiftId: String,
    val replacedVolunteer: SafePerson,
    val replacementVolunteer: SafePerson,
    val confirmedBy: String,
    val confirmedAt: Long,
    val awaitingCheckIn: Boolean,
    val intakeRevision: Long,
    val planVersion: Long
)

data class ReplacementConfirmationView(
    val created: Boolean,
    val replacement: ConfirmedReplacementView,
    val coverage: LiveCoverageView
)

interface ReplacementReader {
    fun listForEvent(eventId: String): List<ReplacementRecord>
    fun listForShift(eventId: String, shiftId: String): List<ReplacementRecord>
}

class PlanStoreReplacementReader(private val planStore: PlanStore) : ReplacementReader {
    override fun listForEvent(eventId: String): List<ReplacementRecord> =
        planStore.read(eventId).replacements.filter { it.active && it.eventId == eventId }

    override fun listForShift(eventId: String, shiftId: String): List<ReplacementRecord> =
        listForEvent(eventId).filter { it.shiftId == shiftId }
}

// Production writes must go through PlanKit.update so planVersion and intakeRevision stay atomic.
interface ReplacementRepository : ReplacementReader {
    fun saveReplacement(
        eventId: String,
        expectedIntakeRevision: Long,
        expectedPlanVersion: Long,
        record: ReplacementRecord
    ): ReplacementRecord
}

object EmptyReplacementReader : ReplacementReader {
    override fun listForEvent(eventId: String): List<ReplacementRecord> = emptyList()
    override fun listForShift(eventId: String, shiftId: String): List<ReplacementRecord> = emptyList()
}
