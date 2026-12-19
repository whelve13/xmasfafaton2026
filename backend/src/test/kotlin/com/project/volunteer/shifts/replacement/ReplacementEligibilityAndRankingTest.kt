package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReplacementEligibilityAndRankingTest {
    @Test fun atMaxShiftWithAbsenceStillOffersEligibleReplacements() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val view = h.service.recommendCandidates(h.eventId, "S1", "owner")
        assertTrue(view.replacementNeeded)
        assertEquals(1, view.remainingReplacementNeed)
        assertEquals(4, view.totalEligible)
        assertEquals(3, view.returnedCount)
        assertEquals(
            listOf(h.candPref.personId, h.candBackToBack.personId, h.candLight.personId),
            view.candidates.map { it.personId }
        )
    }

    @Test fun defaultsToTopThreeAndSupportsAllFlag() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val top3 = h.service.recommendCandidates(h.eventId, "S1", "owner")
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        )
        assertEquals(3, top3.candidates.size)
        assertEquals(4, all.candidates.size)
        assertEquals(h.candHeavy.personId, all.candidates.last().personId)
    }

    @Test fun preferredPostRanksFirst() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val top = h.service.recommendCandidates(h.eventId, "S1", "owner").candidates.first()
        assertEquals(h.candPref.personId, top.personId)
        assertTrue(top.preferredPostMatch)
        assertTrue(top.reasons.any { it.code == RecommendationReasonCode.PREFERRED_POST_MATCH })
        assertTrue(top.reasons.any { it.label == "Preferă acest post" })
    }

    @Test fun fewerAssignedMinutesRanksHigher() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates
        // Both Elena (0 min) and Radu (180 min) prefer Înregistrare; Elena ranks ahead of Radu.
        // Both Dan (0 min) and Ioana (300 min) prefer Logistică; Dan ranks ahead of Ioana.
        assertEquals(0, all[0].assignedMinutes)
        assertEquals(180, all[1].assignedMinutes)
        assertEquals(0, all[2].assignedMinutes)
        assertEquals(300, all[3].assignedMinutes)
    }

    @Test fun rankingIsDeterministicAndUsesStableIdTieBreaker() {
        val h = ReplacementHarness()
        val tieA = personReview("p_b", "Zed Equal", h.allDaySat, "Înregistrare")
        val tieB = personReview("p_a", "Amy Equal", h.allDaySat, "Înregistrare")
        h.intake.put(
            h.eventId,
            h.defaultSnapshot.copy(records = h.defaultSnapshot.records + listOf(tieA, tieB))
        )
        h.seedDemoState()
        val first = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        val second = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertEquals(first, second)
        assertEquals(listOf("p_a", "p_b", h.candPref.personId), first.take(3))
    }

    @Test fun partialShiftAvailabilityIsExcluded() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.candPartial.personId in all)
    }

    @Test fun overlappingAssignmentIsExcluded() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.candOverlap.personId in all)
    }

    @Test fun backToBackShiftIsAllowed() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertTrue(h.candBackToBack.personId in all)
    }

    @Test fun excludedAndManuallySkippedVolunteersAreRejected() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.candExcluded.personId in all)
        assertFalse(h.candSkipped.personId in all)
    }

    @Test fun alreadyAssignedAndAbsentCandidatesAreExcluded() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.ana.personId in all)
        assertFalse(h.maria.personId in all)
        assertFalse(h.alex.personId in all)
    }

    @Test fun candidateMarkedAbsentOnTargetShiftIsExcluded() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val extraAbsent = markOf("S1", h.candPref.personId, Status.ABSENT)
        h.planStore.save(
            h.eventId, state.version, h.intake.read(h.eventId).revision,
            state.copy(attendance = state.attendance + extraAbsent)
        )
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.candPref.personId in all)
    }

    @Test fun candidateFromDifferentEventIsRejected() {
        val h = ReplacementHarness()
        h.seedDemoState()
        val all = h.service.recommendCandidates(
            h.eventId, "S1", "owner", RecommendationQuery(includeAll = true)
        ).candidates.map { it.personId }
        assertFalse(h.otherEventPerson.personId in all)
    }

    @Test fun noEligibleCandidatesReturnsClearRomanianMessage() {
        val h = ReplacementHarness()
        val solo = h.defaultSnapshot.copy(
            shifts = listOf(h.regShift.copy(min = 1, max = 1)),
            records = listOf(h.ana, h.candPartial, h.candSkipped, h.candExcluded),
            skipped = listOf(h.candSkipped.personId, h.candExcluded.personId),
            manualSkips = setOf(h.candSkipped.personId)
        )
        h.intake.put(h.eventId, solo)
        val state = h.planStore.read(h.eventId)
        h.planStore.save(
            h.eventId, state.version, h.intake.read(h.eventId).revision,
            state.copy(
                assignments = listOf(Assignment("S1", h.ana.personId)),
                attendance = listOf(markOf("S1", h.ana.personId, Status.ABSENT))
            )
        )
        val view = h.service.recommendCandidates(h.eventId, "S1", "owner")
        assertTrue(view.replacementNeeded)
        assertEquals(0, view.totalEligible)
        assertTrue(view.candidates.isEmpty())
        assertEquals("Nu există voluntari disponibili pentru această tură.", view.message)
    }

    @Test fun activeReplacementIsExcludedFromSameShiftAndOverlappingShifts() {
        val h = ReplacementHarness()
        val state = h.seedDemoState()
        val confirmed = h.service.confirmReplacement(
            h.eventId, "S1", "owner",
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        assertTrue(confirmed.created)

        val stored = h.planStore.read(h.eventId)
        val ctx = EligibilityContext(h.defaultSnapshot, stored, h.overlapShift, stored.replacements)
        val overlapRefusal = candidateRefusal(h.candPref.personId, ctx)
        assertNotNull(overlapRefusal)
        assertEquals("OVERLAP", overlapRefusal.code)

        val sameCtx = EligibilityContext(h.defaultSnapshot, stored, h.regShift, stored.replacements)
        assertEquals("ALREADY_REPLACING", candidateRefusal(h.candPref.personId, sameCtx)?.code)
    }
}
