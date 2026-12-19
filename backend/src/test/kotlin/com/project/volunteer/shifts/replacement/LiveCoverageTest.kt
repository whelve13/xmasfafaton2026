package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveCoverageTest {
    private val labels = mapOf(
        "p_ana" to "Ana",
        "p_maria" to "Maria",
        "p_alex" to "Alex",
        "p_elena" to "Elena",
        "p_dan" to "Dan"
    )

    private fun coverageFor(
        shift: Shift,
        assignments: List<Assignment>,
        marks: List<com.project.volunteer.shifts.planner.Attendance>,
        replacements: List<ReplacementRecord> = emptyList()
    ) = computeLiveCoverage(
        CoverageInput("E1", shift, assignments, marks, replacements, labels, 1L, 1L)
    )

    @Test fun oneAbsenceCreatesOneShortage() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"), Assignment("S1", "p_alex"))
        val marks = listOf(
            markOf("S1", "p_ana", Status.PRESENT),
            markOf("S1", "p_maria", Status.PRESENT),
            markOf("S1", "p_alex", Status.ABSENT)
        )
        val view = coverageFor(shift, assignments, marks)
        assertEquals(3, view.minRequired)
        assertEquals(3, view.originallyAssigned)
        assertEquals(2, view.presentCount)
        assertEquals(1, view.absentCount)
        assertEquals(0, view.pendingCount)
        assertEquals(2, view.actualAttendanceCount)
        assertEquals(2, view.expectedEffectiveStaffing)
        assertEquals(0, view.schedulingShortage)
        assertEquals(1, view.absenceInducedShortage)
        assertEquals(1, view.remainingReplacementNeed)
        assertEquals(ShortageType.ABSENCE_SHORTAGE, view.shortageType)
        assertEquals(100, view.plannedCoveragePercent)
        assertEquals(67, view.actualCoveragePercent)
        assertEquals(listOf("p_alex"), view.uncoveredAbsentVolunteers.map { it.personId })
    }

    @Test fun multipleAbsencesStackShortage() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"), Assignment("S1", "p_alex"))
        val marks = listOf(
            markOf("S1", "p_ana", Status.PRESENT),
            markOf("S1", "p_maria", Status.ABSENT),
            markOf("S1", "p_alex", Status.ABSENT)
        )
        val view = coverageFor(shift, assignments, marks)
        assertEquals(1, view.actualAttendanceCount)
        assertEquals(2, view.absentCount)
        assertEquals(2, view.remainingReplacementNeed)
        assertEquals(2, view.absenceInducedShortage)
        assertEquals(ShortageType.ABSENCE_SHORTAGE, view.shortageType)
        assertEquals(33, view.actualCoveragePercent)
        assertEquals(listOf("p_alex", "p_maria"), view.uncoveredAbsentVolunteers.map { it.personId })
    }

    @Test fun absenceWithEnoughRemainingVolunteersCreatesNoShortage() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 2, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"), Assignment("S1", "p_alex"))
        val marks = listOf(
            markOf("S1", "p_ana", Status.PRESENT),
            markOf("S1", "p_maria", Status.PRESENT),
            markOf("S1", "p_alex", Status.ABSENT)
        )
        val view = coverageFor(shift, assignments, marks)
        assertEquals(2, view.actualAttendanceCount)
        assertEquals(2, view.expectedEffectiveStaffing)
        assertEquals(0, view.remainingReplacementNeed)
        assertEquals(ShortageType.NONE, view.shortageType)
        assertEquals(100, view.actualCoveragePercent)
    }

    @Test fun noAbsenceAndNoShortage() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 2, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"))
        val marks = listOf(markOf("S1", "p_ana", Status.PRESENT), markOf("S1", "p_maria", Status.PRESENT))
        val view = coverageFor(shift, assignments, marks)
        assertEquals(0, view.remainingReplacementNeed)
        assertEquals(ShortageType.NONE, view.shortageType)
        assertEquals(100, view.plannedCoveragePercent)
        assertEquals(100, view.actualCoveragePercent)
        assertTrue(view.uncoveredAbsentVolunteers.isEmpty())
    }

    @Test fun pendingAttendanceIsNotAbsentAndNotPresent() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"), Assignment("S1", "p_alex"))
        val marks = listOf(markOf("S1", "p_ana", Status.PRESENT))
        val view = coverageFor(shift, assignments, marks)
        assertEquals(1, view.presentCount)
        assertEquals(2, view.pendingCount)
        assertEquals(0, view.absentCount)
        assertEquals(1, view.actualAttendanceCount)
        assertEquals(3, view.expectedEffectiveStaffing)
        assertEquals(0, view.remainingReplacementNeed)
        assertEquals(33, view.actualCoveragePercent)
    }

    @Test fun lateAttendanceCountsAsArrived() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 2, 2)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"))
        val marks = listOf(
            markOf("S1", "p_ana", Status.PRESENT),
            markOf("S1", "p_maria", Status.LATE, arrival = "09:15")
        )
        val view = coverageFor(shift, assignments, marks)
        assertEquals(1, view.presentCount)
        assertEquals(1, view.lateCount)
        assertEquals(2, view.actualAttendanceCount)
        assertEquals(100, view.actualCoveragePercent)
        assertEquals(0, view.remainingReplacementNeed)
    }

    @Test fun zeroMinimumCapacityHandledSafely() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Info", 0, 2)
        val view = coverageFor(shift, emptyList(), emptyList())
        assertEquals(0, view.remainingReplacementNeed)
        assertEquals(0, view.schedulingShortage)
        assertEquals(ShortageType.NONE, view.shortageType)
        assertEquals(100, view.plannedCoveragePercent)
        assertEquals(100, view.actualCoveragePercent)
    }

    @Test fun distinguishesSchedulingAbsenceAndCombinedShortage() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
        val assignments = listOf(Assignment("S1", "p_ana"), Assignment("S1", "p_maria"))
        val onlyScheduling = coverageFor(shift, assignments, listOf(markOf("S1", "p_ana", Status.PRESENT)))
        assertEquals(ShortageType.SCHEDULING_SHORTAGE, onlyScheduling.shortageType)
        assertEquals(1, onlyScheduling.schedulingShortage)
        assertEquals(0, onlyScheduling.absenceInducedShortage)

        val combined = coverageFor(shift, assignments, listOf(markOf("S1", "p_ana", Status.ABSENT)))
        assertEquals(ShortageType.COMBINED_SHORTAGE, combined.shortageType)
        assertEquals(1, combined.schedulingShortage)
        assertEquals(1, combined.absenceInducedShortage)
        assertEquals(2, combined.remainingReplacementNeed)
    }

    @Test fun confirmedReplacementLifecyclePreventsDuplicateNeedAndDoubleCounting() {
        val shift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
        val assignments = listOf(
            Assignment("S1", "p_ana"), Assignment("S1", "p_maria"), Assignment("S1", "p_alex"),
            Assignment("S1", "p_ana") // duplicate assignment must never double-count
        )
        val marks = listOf(
            markOf("S1", "p_ana", Status.PRESENT),
            markOf("S1", "p_maria", Status.PRESENT),
            markOf("S1", "p_alex", Status.ABSENT)
        )
        val pendingRepl = ReplacementRecord(
            "r1", "E1", "S1", "p_alex", "p_elena", "owner", 1_700_000_001_000L, 1L, 1L, attendance = null
        )
        val awaiting = coverageFor(shift, assignments, marks, listOf(pendingRepl, pendingRepl))
        assertEquals(3, awaiting.originallyAssigned)
        assertEquals(1, awaiting.confirmedReplacements)
        assertEquals(1, awaiting.replacementsAwaitingCheckIn)
        assertEquals(2, awaiting.actualAttendanceCount)
        assertEquals(3, awaiting.expectedEffectiveStaffing)
        assertEquals(0, awaiting.remainingReplacementNeed)
        assertTrue(awaiting.uncoveredAbsentVolunteers.isEmpty())

        val arrivedRepl = pendingRepl.copy(attendance = markOf("S1", "p_elena", Status.PRESENT))
        val covered = coverageFor(shift, assignments, marks, listOf(arrivedRepl))
        assertEquals(0, covered.replacementsAwaitingCheckIn)
        assertEquals(3, covered.actualAttendanceCount)
        assertEquals(3, covered.expectedEffectiveStaffing)
        assertEquals(0, covered.remainingReplacementNeed)
        assertEquals(100, covered.actualCoveragePercent)
    }

    @Test fun publishedScheduleRemainsUnchangedByLiveCoverage() {
        val h = ReplacementHarness()
        h.seedDemoState(withAbsence = false)
        val published = h.publication.publish(h.eventId, "owner")
        assertTrue(published.published)
        val publicId = published.publicId ?: error("Expected public schedule id")
        val before = h.publication.schedule(publicId)

        h.attendance.mark(
            h.eventId, "coord",
            com.project.volunteer.shifts.planner.MarkRequest("S1", h.alex.personId, "ABSENT")
        )
        val coverage = h.service.liveCoverage(h.eventId, "S1", "owner")
        val after = h.publication.schedule(publicId)

        assertEquals(1, coverage.remainingReplacementNeed)
        assertEquals(before.shifts.first { it.shiftId == "S1" }.volunteers,
            after.shifts.first { it.shiftId == "S1" }.volunteers)
        assertEquals(before.version, after.version)
    }
}
