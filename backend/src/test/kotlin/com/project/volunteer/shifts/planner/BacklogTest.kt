package com.project.volunteer.shifts.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccessScopeTest {
    private val h = Harness()

    @Test fun anEmptyScopeIsRefusedAndWholeEventNeedsTheExplicitFlag() {
        val bare = code { h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid")) }
        assertEquals("SCOPE_REQUIRED", bare.code)
        assertEquals(400, bare.status)
        assertEquals("SCOPE_REQUIRED",
            code { h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", emptyList())) }.code)
        assertEquals("SCOPE_REQUIRED",
            code { h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf(" "))) }.code)
        assertEquals("INVALID_SCOPE", code {
            h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S1"), true))
        }.code)
        assertEquals(emptyList(), h.access.view("E1", "owner").coordinators)
        val all = h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", allShifts = true))
        assertTrue(all.allShifts)
        assertTrue(h.attendance.coordinated("coord").single().allShifts)
        val one = h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S1")))
        assertFalse(one.allShifts)
        assertEquals(listOf("S1"), h.attendance.coordinated("coord").single().shiftIds)
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S2") }.status)
    }
}

class PublicationChangesTest {
    private val h = Harness()

    private fun published(): String {
        h.plans.generate("E1", "owner", GenerateRequest())
        return h.publication.publish("E1", "owner").publicId!!
    }

    @Test fun postRenameAloneIsAnUnpublishedChange() {
        published()
        assertFalse(h.publication.state("E1", "owner").unpublishedChanges)
        h.shifts.save("E1", "owner", "S1", ShiftRequest("SAT", "09:00", "10:00", "Welcome desk", 1, 1))
        val state = h.publication.state("E1", "owner")
        assertTrue(state.unpublishedChanges)
        assertEquals(listOf("POST"), state.changes.map { it.kind })
        assertEquals("S1", state.changes.single().shiftId)
    }

    @Test fun timesLimitsAndNamesAreReported() {
        published()
        h.shifts.save("E1", "owner", "S2", ShiftRequest("SAT", "09:00", "11:00", "Hall", 1, 3))
        val kinds = h.publication.state("E1", "owner").changes.map { it.kind }
        assertTrue("TIME" in kinds)
        assertTrue("LIMITS" in kinds)
        val rae = h.personId("Rae")
        h.plans.unassign("E1", "owner", "S2", rae, null)
        assertTrue(h.publication.state("E1", "owner").changes.any { it.kind == "VOLUNTEER_REMOVED" })
        h.publication.publish("E1", "owner")
        val clean = h.publication.state("E1", "owner")
        assertFalse(clean.unpublishedChanges)
        assertEquals(emptyList(), clean.changes)
    }

    @Test fun publicChangesNeverCarryContactsOrIds() {
        published()
        val rae = h.personId("Rae")
        h.plans.unassign("E1", "owner", "S2", rae, null)
        val text = h.publication.state("E1", "owner").changes.joinToString { it.detail + it.kind }
        assertFalse("@" in text || "p_" in text)
    }
}

class StrategyComparisonTest {
    private val h = Harness(spare = true)

    @Test fun bothStrategiesComeFromOnePlanAndChangeNothing() {
        val before = h.kit.load("E1").state.version
        val result = h.plans.compare("E1", "owner", GenerateRequest())
        assertEquals(listOf("MINIMUM", "OPTIONAL_FILLED"), result.strategies.map { it.strategy })
        val (minimum, filled) = result.strategies
        assertEquals(before, result.version)
        assertTrue(filled.assignedSeats >= minimum.assignedSeats)
        assertEquals(0, minimum.optionalSeatsFilled)
        assertEquals(minimum.requiredSeats, filled.requiredSeats)
        assertTrue(filled.assignedSeats <= filled.maxSeats)
        assertEquals(before, h.kit.load("E1").state.version)
        assertEquals(emptyList(), h.kit.load("E1").assignments)
        assertEquals(403, code { h.plans.compare("E1", "other", GenerateRequest()) }.status)
    }
}
