package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.Coordinator
import com.project.volunteer.shifts.planner.LinkRequest
import com.project.volunteer.shifts.planner.MarkRequest
import com.project.volunteer.shifts.planner.PlanState
import com.project.volunteer.shifts.planner.Status
import com.project.volunteer.shifts.planner.SwapRequest
import com.project.volunteer.shifts.planner.SwapStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReplacementSwapRegressionTest {
    private fun seedS1WithUnmarkedAna(h: ReplacementHarness): PlanState {
        val state = PlanState(
            version = 0,
            assignments = listOf(
                Assignment("S1", h.ana.personId),
                Assignment("S1", h.maria.personId),
                Assignment("S1", h.alex.personId)
            ),
            attendance = listOf(
                markOf("S1", h.maria.personId, Status.PRESENT),
                markOf("S1", h.alex.personId, Status.ABSENT)
            ),
            coordinators = listOf(Coordinator("coord", listOf("S1")))
        )
        h.planStore.save(h.eventId, 0, h.intake.read(h.eventId).revision, state)
        return h.planStore.read(h.eventId)
    }

    @Test fun swapSucceedsWhenAbsentOriginalHasActiveReplacementAndKeepsHeadCount() {
        val h = ReplacementHarness()
        val seeded = seedS1WithUnmarkedAna(h)
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, seeded.version, 1L)
        )
        h.access.link(h.eventId, "owner", h.ana.personId, LinkRequest("ana@example.invalid"))
        h.access.link(h.eventId, "owner", h.candLight.personId, LinkRequest("dan@example.invalid"))

        val offer = h.swaps.offer(h.eventId, "ana-user", SwapRequest("S1"))
        assertTrue(h.swaps.list(h.eventId, "dan-user").swaps.single().canTake)

        val done = h.swaps.take(h.eventId, "dan-user", offer.id)
        assertEquals(SwapStatus.DONE, done.status)

        val s1Seats = h.planStore.read(h.eventId).assignments.filter { it.shiftId == "S1" }.map { it.personId }.toSet()
        assertEquals(setOf(h.maria.personId, h.alex.personId, h.candLight.personId), s1Seats)
        val activeRepl = h.planStore.read(h.eventId).replacements.single()
        assertEquals(h.candPref.personId, activeRepl.replacementPersonId)
        assertEquals(h.alex.personId, activeRepl.replacedPersonId)

        val coverage = h.service.liveCoverage(h.eventId, "S1", "owner")
        assertEquals(3, coverage.originallyAssigned)
        assertEquals(3, coverage.expectedEffectiveStaffing)
        assertEquals(0, coverage.remainingReplacementNeed)

        val backOffer = h.swaps.offer(h.eventId, "dan-user", SwapRequest("S1"))
        val approved = h.swaps.approve(h.eventId, "owner", backOffer.id, SwapRequest(personId = h.ana.personId))
        assertEquals(SwapStatus.DONE, approved.status)
        val finalCoverage = h.service.liveCoverage(h.eventId, "S1", "owner")
        assertEquals(3, finalCoverage.expectedEffectiveStaffing)
        assertEquals(0, finalCoverage.remainingReplacementNeed)
    }

    private fun seedS2(
        h: ReplacementHarness,
        extraPresent: List<String> = emptyList(),
        replacements: List<ReplacementRecord> = emptyList()
    ) {
        val people = listOf(h.ana.personId, h.maria.personId) + extraPresent + h.alex.personId
        val marks = listOf(markOf("S2", h.maria.personId, Status.PRESENT)) +
            extraPresent.map { markOf("S2", it, Status.PRESENT) } +
            listOf(markOf("S2", h.alex.personId, Status.ABSENT))
        val state = PlanState(
            version = 0,
            assignments = people.map { Assignment("S2", it) },
            attendance = marks,
            coordinators = listOf(Coordinator("coord", listOf("S2"))),
            replacements = replacements
        )
        h.planStore.save(h.eventId, 0, h.intake.read(h.eventId).revision, state)
    }

    @Test fun swapIntoFullShiftWithUncoveredAbsentSeatReturnsFull() {
        val h = ReplacementHarness()
        seedS2(h)
        h.access.link(h.eventId, "owner", h.ana.personId, LinkRequest("ana@example.invalid"))
        h.access.link(h.eventId, "owner", h.candLight.personId, LinkRequest("dan@example.invalid"))

        val offer = h.swaps.offer(h.eventId, "ana-user", SwapRequest("S2"))
        assertFalse(h.swaps.list(h.eventId, "dan-user").swaps.single().canTake)

        val takeErr = assertFailsWith<IntakeError> { h.swaps.take(h.eventId, "dan-user", offer.id) }
        assertEquals(409, takeErr.status)
        assertEquals("FULL", takeErr.code)

        val approveErr = assertFailsWith<IntakeError> {
            h.swaps.approve(h.eventId, "owner", offer.id, SwapRequest(personId = h.candLight.personId))
        }
        assertEquals(409, approveErr.status)
        assertEquals("FULL", approveErr.code)

        // Even with a covered absence, a shift whose active heads already hit max must still return FULL.
        val h2 = ReplacementHarness()
        val repl = ReplacementRecord(
            "r1", h2.eventId, "S2", h2.alex.personId, h2.candPref.personId,
            "owner", 1_700_000_000_000L, 1L, 0L
        )
        seedS2(h2, listOf(h2.candBackToBack.personId), listOf(repl))
        h2.access.link(h2.eventId, "owner", h2.ana.personId, LinkRequest("ana@example.invalid"))
        h2.access.link(h2.eventId, "owner", h2.candLight.personId, LinkRequest("dan@example.invalid"))

        val offer2 = h2.swaps.offer(h2.eventId, "ana-user", SwapRequest("S2"))
        assertFalse(h2.swaps.list(h2.eventId, "dan-user").swaps.single().canTake)
        val overErr = assertFailsWith<IntakeError> { h2.swaps.take(h2.eventId, "dan-user", offer2.id) }
        assertEquals(409, overErr.status)
        assertEquals("FULL", overErr.code)
    }

    @Test fun absentReplacementCannotTakeSwapSeatInOwnShift() {
        val h = ReplacementHarness()
        val seeded = seedS1WithUnmarkedAna(h)
        h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, seeded.version, 1L)
        )
        h.attendance.mark(h.eventId, "coord", MarkRequest("S1", h.candPref.personId, "ABSENT"))
        h.access.link(h.eventId, "owner", h.ana.personId, LinkRequest("ana@example.invalid"))
        h.access.link(h.eventId, "owner", h.candPref.personId, LinkRequest("elena@example.invalid"))

        val offer = h.swaps.offer(h.eventId, "ana-user", SwapRequest("S1"))
        assertFalse(h.swaps.list(h.eventId, "elena-user").swaps.single().canTake)

        val takeErr = assertFailsWith<IntakeError> {
            h.swaps.take(h.eventId, "elena-user", offer.id)
        }
        assertEquals(409, takeErr.status)
        assertEquals("ALREADY_ASSIGNED", takeErr.code)

        val approveErr = assertFailsWith<IntakeError> {
            h.swaps.approve(h.eventId, "owner", offer.id, SwapRequest(personId = h.candPref.personId))
        }
        assertEquals(409, approveErr.status)
        assertEquals("ALREADY_ASSIGNED", approveErr.code)

        val afterState = h.planStore.read(h.eventId)
        assertFalse(afterState.assignments.any { it.shiftId == "S1" && it.personId == h.candPref.personId })
        val elenaMark = afterState.attendance.firstOrNull {
            it.shiftId == "S1" && it.personId == h.candPref.personId
        }
        assertEquals(Status.ABSENT, elenaMark?.status)
    }
}
