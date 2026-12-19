package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.planner.LinkRequest
import com.project.volunteer.shifts.planner.MarkRequest
import com.project.volunteer.shifts.planner.ScanRequest
import com.project.volunteer.shifts.planner.Status
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReplacementConfirmationAndHoursTest {
    @Test fun duplicateConfirmationIsIdempotent() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val req = ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)

        val first = h.service.confirmReplacement(h.eventId, "S1", "owner", req)
        val afterFirstVersion = h.planStore.read(h.eventId).version
        val retry = req.copy(expectedVersion = afterFirstVersion)
        val second = h.service.confirmReplacement(h.eventId, "S1", "owner", retry)

        assertTrue(first.created)
        assertFalse(second.created)
        assertEquals(first.replacement.replacementId, second.replacement.replacementId)
        assertEquals(afterFirstVersion, h.planStore.read(h.eventId).version)
        assertEquals(1, h.planStore.read(h.eventId).replacements.size)
    }

    @Test fun competingConfirmationsAllowOnlyOneActiveReplacement() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val first = h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        assertTrue(first.created)
        val nextVersion = h.planStore.read(h.eventId).version

        val err = assertFailsWith<IntakeError> {
            h.service.confirmReplacement(
                h.eventId, "S1", "owner",
                ConfirmReplacementBody(h.alex.personId, h.candLight.personId, nextVersion, 1L)
            )
        }
        assertEquals(409, err.status)
        assertEquals("VACANCY_ALREADY_FILLED", err.code)
        assertEquals(1, h.planStore.read(h.eventId).replacements.size)
    }

    @Test fun concurrentConfirmationsAllowExactlyOneWinner() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val start = CountDownLatch(1)
            val tasks = listOf(h.candPref.personId, h.candLight.personId).map { candidateId ->
                Callable {
                    start.await()
                    runCatching {
                        h.service.confirmReplacement(
                            h.eventId, "S1", "owner",
                            ConfirmReplacementBody(h.alex.personId, candidateId, state.version, 1L)
                        )
                    }
                }
            }
            val futures = tasks.map { pool.submit(it) }
            start.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, results.count { it.isSuccess })
            assertEquals(1, results.count { it.isFailure })
            val failure = results.first { it.isFailure }.exceptionOrNull() as IntakeError
            assertEquals(409, failure.status)
            assertTrue(failure.code in setOf("STALE_PLAN", "VACANCY_ALREADY_FILLED"))
            assertEquals(1, h.planStore.read(h.eventId).replacements.size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun confirmationProtectsEffectiveMaximumCapacity() {
        val h = ReplacementHarness()
        val state = h.seedDemoState(withAbsence = false)
        val err = assertFailsWith<IntakeError> {
            h.service.confirmReplacement(
                h.eventId, "S1", "owner",
                ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
            )
        }
        assertEquals(409, err.status)
        assertEquals("NOT_ABSENT", err.code)
        assertEquals(0, h.planStore.read(h.eventId).replacements.size)
        assertEquals(3, h.service.liveCoverage(h.eventId, "S1", "owner").actualAttendanceCount)
        assertEquals(state.version, h.planStore.read(h.eventId).version)
    }

    @Test fun originalAssignmentAndAbsentHistoryArePreserved() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        val afterState = h.planStore.read(h.eventId)
        assertTrue(afterState.assignments.any { it.shiftId == "S1" && it.personId == h.alex.personId })
        val alexMark = afterState.attendance.firstOrNull { it.shiftId == "S1" && it.personId == h.alex.personId }
        assertEquals(Status.ABSENT, alexMark?.status)
    }

    @Test fun staleIntakeRevisionIsRejected() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val err = assertFailsWith<IntakeError> {
            h.service.confirmReplacement(
                h.eventId, "S1", "owner",
                ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 99L)
            )
        }
        assertEquals(409, err.status)
        assertEquals("STALE_REVISION", err.code)
    }

    @Test fun stalePlanVersionIsRejected() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val err = assertFailsWith<IntakeError> {
            h.service.confirmReplacement(
                h.eventId, "S1", "owner",
                ConfirmReplacementBody(h.alex.personId, h.candPref.personId, 99L, 1L)
            )
        }
        assertEquals(409, err.status)
        assertEquals("STALE_PLAN", err.code)
    }

    @Test fun replacementWorkedMinutesFollowActualCheckInWithoutDoubleCounting() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        val afterConfirm = h.planStore.read(h.eventId)
        val beforeCheckIn = computeShiftReplacementHours(
            h.regShift, afterConfirm.assignments, afterConfirm.attendance, afterConfirm.replacements
        )
        assertEquals(0, beforeCheckIn.originalMinutes[h.alex.personId])
        assertEquals(0, beforeCheckIn.replacementMinutes[h.candPref.personId])
        assertEquals(360, beforeCheckIn.totalWorkedMinutes)

        h.attendance.mark(
            h.eventId, "coord",
            MarkRequest("S1", h.candPref.personId, "LATE", arrival = "09:30", departure = "12:00")
        )
        val afterMark = h.planStore.read(h.eventId)
        val afterCheckIn = computeShiftReplacementHours(
            h.regShift, afterMark.assignments, afterMark.attendance, afterMark.replacements
        )
        assertEquals(0, afterCheckIn.originalMinutes[h.alex.personId])
        assertEquals(150, afterCheckIn.replacementMinutes[h.candPref.personId])
        assertEquals(510, afterCheckIn.totalWorkedMinutes)
        assertEquals(510, h.attendance.hours(h.eventId, "owner").totalMinutes)
    }

    @Test fun correctingAbsenceWhenReplacementExistsRejectsCapacityOverflow() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        val err = assertFailsWith<IntakeError> {
            h.attendance.mark(h.eventId, "coord", MarkRequest("S1", h.alex.personId, "PRESENT"))
        }
        assertEquals(409, err.status)
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT", err.code)
    }

    @Test fun hoursCsvIncludesConfirmedReplacementBeforeAndAfterCheckIn() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )

        val beforeCsv = h.extras.hoursCsv(h.eventId, "owner")
        assertTrue(beforeCsv.contains("${h.candPref.displayName},S1,Înregistrare,SAT,09:00,12:00,PENDING,0"))
        assertTrue(beforeCsv.contains("${h.alex.displayName},S1,Înregistrare,SAT,09:00,12:00,ABSENT,0"))
        assertFalse(beforeCsv.contains("@example.invalid"))
        assertFalse(beforeCsv.contains("+373"))
        assertFalse(beforeCsv.contains("private note"))

        h.attendance.mark(
            h.eventId, "coord",
            MarkRequest("S1", h.candPref.personId, "LATE", arrival = "09:30", departure = "12:00")
        )
        val afterCsv = h.extras.hoursCsv(h.eventId, "owner")
        assertTrue(afterCsv.contains("${h.candPref.displayName},S1,Înregistrare,SAT,09:00,12:00,LATE,150"))
        assertTrue(afterCsv.contains("${h.alex.displayName},S1,Înregistrare,SAT,09:00,12:00,ABSENT,0"))
    }

    @Test fun qrScanMarksConfirmedReplacementPresent() {
        val h = ReplacementHarness()
        h.seedDemoState()
        h.access.link(h.eventId, "owner", h.candPref.personId, LinkRequest("vol@example.invalid"))
        val currentVersion = h.planStore.read(h.eventId).version
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, currentVersion, 1L)
        )

        val qr = assertNotNull(h.attendance.mine("vol").single().shifts.single().checkInCode)
        val firstScan = h.extras.scan(h.eventId, "coord", "S1", ScanRequest(qr))
        assertEquals("PRESENT", firstScan.status)
        assertEquals(180, firstScan.minutes)
        assertEquals(1, firstScan.rev)

        val secondScan = h.extras.scan(h.eventId, "coord", "S1", ScanRequest(qr))
        assertEquals("PRESENT", secondScan.status)
        assertEquals(1, secondScan.rev)

        val coverage = h.service.liveCoverage(h.eventId, "S1", "owner")
        assertEquals(3, coverage.actualAttendanceCount)
        assertEquals(0, coverage.replacementsAwaitingCheckIn)
    }

    @Test fun absentReplacementFreesVacancyForAnotherCandidate() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val elenaConf = h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        assertTrue(elenaConf.created)
        assertEquals(0, elenaConf.coverage.remainingReplacementNeed)
        assertEquals(3, elenaConf.coverage.expectedEffectiveStaffing)

        h.attendance.mark(h.eventId, "coord", MarkRequest("S1", h.candPref.personId, "ABSENT"))
        val afterElenaAbsent = h.service.liveCoverage(h.eventId, "S1", "owner")
        assertEquals(1, afterElenaAbsent.remainingReplacementNeed)
        assertEquals(2, afterElenaAbsent.expectedEffectiveStaffing)

        val versionBeforeDan = h.planStore.read(h.eventId).version
        val danConf = h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candLight.personId, versionBeforeDan, 1L)
        )
        assertTrue(danConf.created)
        assertEquals(h.candLight.personId, danConf.replacement.replacementVolunteer.personId)
        assertEquals(0, danConf.coverage.remainingReplacementNeed)
        assertEquals(3, danConf.coverage.expectedEffectiveStaffing)
        assertTrue(danConf.coverage.expectedEffectiveStaffing <= danConf.coverage.maxAllowed)
        assertTrue(danConf.coverage.uncoveredAbsentVolunteers.isEmpty())

        val versionAfterDan = h.planStore.read(h.eventId).version
        val danRetry = h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candLight.personId, versionAfterDan, 1L)
        )
        assertFalse(danRetry.created)
        assertEquals(danConf.replacement.replacementId, danRetry.replacement.replacementId)

        val thirdErr = assertFailsWith<IntakeError> {
            h.service.confirmReplacement(
                h.eventId, "S1", "owner",
                ConfirmReplacementBody(h.alex.personId, h.candBackToBack.personId, versionAfterDan, 1L)
            )
        }
        assertEquals(409, thirdErr.status)
        assertEquals("VACANCY_ALREADY_FILLED", thirdErr.code)

        val restoreErr = assertFailsWith<IntakeError> {
            h.attendance.mark(h.eventId, "coord", MarkRequest("S1", h.candPref.personId, "PRESENT"))
        }
        assertEquals(409, restoreErr.status)
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT", restoreErr.code)
    }

    @Test fun clearingAbsenceToPendingWhenReplacementExistsRejectsCapacityOverflow() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        val err = assertFailsWith<IntakeError> {
            h.attendance.mark(h.eventId, "coord", MarkRequest("S1", h.alex.personId, "PENDING"))
        }
        assertEquals(409, err.status)
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT", err.code)
        val alexMark = h.planStore.read(h.eventId).attendance.firstOrNull {
            it.shiftId == "S1" && it.personId == h.alex.personId
        }
        assertEquals(Status.ABSENT, alexMark?.status)
    }
}
