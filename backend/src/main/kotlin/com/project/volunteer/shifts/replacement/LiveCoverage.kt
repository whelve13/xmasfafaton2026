package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.Attendance
import com.project.volunteer.shifts.planner.HTTP_CONFLICT
import com.project.volunteer.shifts.planner.Status
import com.project.volunteer.shifts.planner.workedMinutes
import kotlin.math.roundToInt

private const val FULL_PERCENT = 100

internal data class CoverageInput(
    val eventId: String,
    val shift: Shift,
    val assignments: List<Assignment>,
    val attendance: List<Attendance>,
    val activeReplacements: List<ReplacementRecord>,
    val labels: Map<String, String>,
    val intakeRevision: Long,
    val planVersion: Long
)

private data class StatusCounts(
    val present: Int,
    val late: Int,
    val absent: Int,
    val pending: Int,
    val awaitingReplacement: Int
)

private fun coveragePercent(count: Int, minRequired: Int): Int {
    if (minRequired <= 0) return FULL_PERCENT
    return ((count.toDouble() / minRequired.toDouble()) * FULL_PERCENT)
        .roundToInt()
        .coerceIn(0, FULL_PERCENT)
}

private fun classifyShortage(schedulingShortage: Int, absenceShortage: Int): ShortageType = when {
    schedulingShortage > 0 && absenceShortage > 0 -> ShortageType.COMBINED_SHORTAGE
    schedulingShortage > 0 -> ShortageType.SCHEDULING_SHORTAGE
    absenceShortage > 0 -> ShortageType.ABSENCE_SHORTAGE
    else -> ShortageType.NONE
}

internal fun shiftOriginalIds(shiftId: String, assignments: List<Assignment>): List<String> =
    assignments.filter { it.shiftId == shiftId }.map { it.personId }.distinct()

internal fun shiftActiveReplacements(
    shiftId: String,
    originalIds: Set<String>,
    replacements: List<ReplacementRecord>
): List<ReplacementRecord> = replacements
    .filter { it.active && it.shiftId == shiftId && it.replacementPersonId !in originalIds }
    .distinctBy { it.replacementPersonId }

private fun markFor(shiftId: String, personId: String, attendance: List<Attendance>): Attendance? =
    attendance.firstOrNull { it.shiftId == shiftId && it.personId == personId }

private fun replacementMarkFor(
    shiftId: String,
    record: ReplacementRecord,
    attendance: List<Attendance>
): Attendance? = record.attendance ?: markFor(shiftId, record.replacementPersonId, attendance)

private fun countStatuses(
    shiftId: String,
    originalIds: List<String>,
    replacements: List<ReplacementRecord>,
    attendance: List<Attendance>
): Pair<StatusCounts, Int> {
    val originalMarks = originalIds.map { markFor(shiftId, it, attendance) }
    val replacementMarks = replacements.map { replacementMarkFor(shiftId, it, attendance) }
    val origAbsent = originalMarks.count { it?.status == Status.ABSENT }
    val replAbsent = replacementMarks.count { it?.status == Status.ABSENT }
    val allMarks = originalMarks + replacementMarks
    val counts = StatusCounts(
        present = allMarks.count { it?.status == Status.PRESENT },
        late = allMarks.count { it?.status == Status.LATE },
        absent = origAbsent + replAbsent,
        pending = originalMarks.count { it == null },
        awaitingReplacement = replacementMarks.count { it == null }
    )
    val expectedEffective = (originalIds.size - origAbsent) + (replacements.size - replAbsent)
    return counts to expectedEffective
}

internal fun computeLiveCoverage(input: CoverageInput): LiveCoverageView {
    val shiftId = input.shift.shiftId
    val originalIds = shiftOriginalIds(shiftId, input.assignments)
    val replacements = shiftActiveReplacements(shiftId, originalIds.toSet(), input.activeReplacements)
    val (counts, expectedEffective) = countStatuses(shiftId, originalIds, replacements, input.attendance)
    val actualArrived = counts.present + counts.late
    val schedulingShortage = maxOf(0, input.shift.min - originalIds.size)
    val remainingNeed = maxOf(0, input.shift.min - expectedEffective)
    val absenceShortage = maxOf(0, remainingNeed - schedulingShortage)
    val coveredVacancies = replacements
        .filter { replacementMarkFor(shiftId, it, input.attendance)?.status != Status.ABSENT }
        .map { it.replacedPersonId }.toSet()
    val uncoveredAbsent = originalIds
        .filter { markFor(shiftId, it, input.attendance)?.status == Status.ABSENT && it !in coveredVacancies }
        .sorted()
        .map { SafePerson(it, input.labels[it] ?: "Volunteer") }
    return LiveCoverageView(
        eventId = input.eventId, shift = input.shift,
        minRequired = input.shift.min, maxAllowed = input.shift.max,
        originallyAssigned = originalIds.size,
        presentCount = counts.present, lateCount = counts.late,
        absentCount = counts.absent, pendingCount = counts.pending,
        confirmedReplacements = replacements.size,
        replacementsAwaitingCheckIn = counts.awaitingReplacement,
        actualAttendanceCount = actualArrived,
        expectedEffectiveStaffing = expectedEffective,
        schedulingShortage = schedulingShortage,
        absenceInducedShortage = absenceShortage,
        remainingReplacementNeed = remainingNeed,
        shortageType = classifyShortage(schedulingShortage, absenceShortage),
        actualCoveragePercent = coveragePercent(actualArrived, input.shift.min),
        plannedCoveragePercent = coveragePercent(originalIds.size, input.shift.min),
        uncoveredAbsentVolunteers = uncoveredAbsent,
        intakeRevision = input.intakeRevision, planVersion = input.planVersion
    )
}

internal fun computeShiftReplacementHours(
    shift: Shift,
    assignments: List<Assignment>,
    attendance: List<Attendance>,
    activeReplacements: List<ReplacementRecord>
): ShiftHoursBreakdown {
    val originalIds = shiftOriginalIds(shift.shiftId, assignments)
    val replacements = shiftActiveReplacements(shift.shiftId, originalIds.toSet(), activeReplacements)
    val originalMinutes = originalIds.associateWith { workedMinutes(shift, markFor(shift.shiftId, it, attendance)) }
    val replacementMinutes = replacements.associate {
        it.replacementPersonId to workedMinutes(shift, replacementMarkFor(shift.shiftId, it, attendance))
    }
    val total = originalMinutes.values.sum() + replacementMinutes.values.sum()
    return ShiftHoursBreakdown(shift.shiftId, total, originalMinutes, replacementMinutes)
}

// Revalidates capacity before correcting an ABSENT mark back to PRESENT/LATE when a replacement exists.
internal fun validateAbsenceCorrection(input: CoverageInput, personId: String) {
    val current = computeLiveCoverage(input)
    val mark = markFor(input.shift.shiftId, personId, input.attendance)
    if (mark?.status != Status.ABSENT) return
    val shiftId = input.shift.shiftId
    val activeForShift = input.activeReplacements.filter {
        it.active && it.shiftId == shiftId &&
            replacementMarkFor(shiftId, it, input.attendance)?.status != Status.ABSENT
    }
    val selfRepl = input.activeReplacements.firstOrNull {
        it.active && it.shiftId == shiftId && it.replacementPersonId == personId
    }
    val covered = activeForShift.any {
        val coversOriginal = it.replacedPersonId == personId
        val coversSameVacancy = selfRepl != null && it.replacedPersonId == selfRepl.replacedPersonId
        coversOriginal || (coversSameVacancy && it.replacementPersonId != personId)
    }
    if (covered && current.expectedEffectiveStaffing + 1 > input.shift.max) {
        throw IntakeError(
            "CAPACITY_EXCEEDED_WITH_REPLACEMENT",
            "Restabilirea voluntarului ar depăși capacitatea maximă a turei deoarece există un înlocuitor activ.",
            HTTP_CONFLICT
        )
    }
}
