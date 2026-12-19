package com.project.volunteer.shifts.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwapTest {
    private val h = Harness(spare = true)
    private val sam get() = h.personId("Sam")
    private val rae get() = h.personId("Rae")
    private val dee = "p_zz_dee"

    // Sam works S1, Alex and Rae work S2, Dee is free. Sam, Dee and Rae have accounts.
    private fun staffed() {
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", allShifts = true))
        h.access.link("E1", "owner", sam, LinkRequest("vol@example.invalid"))
        h.access.link("E1", "owner", dee, LinkRequest("vol2@example.invalid"))
        h.access.link("E1", "owner", rae, LinkRequest("vol3@example.invalid"))
        h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
    }

    private fun seats(shift: String) = h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == shift }
        .volunteers.map { it.personId }

    @Test fun eligibleVolunteerTakesAnOfferedSeatAndTheCountStaysTheSame() {
        staffed()
        val offer = h.swaps.offer("E1", "vol", SwapRequest("S1"))
        assertEquals(SwapStatus.OPEN, offer.status)
        assertTrue(offer.mine)
        assertEquals(listOf(sam), seats("S1"))
        // Dee may take it. Rae may not: she already works the overlapping S2.
        assertTrue(h.swaps.list("E1", "vol2").swaps.single().canTake)
        assertFalse(h.swaps.list("E1", "vol3").swaps.single().canTake)
        assertEquals("OVERLAP", code { h.swaps.take("E1", "vol3", offer.id) }.code)
        val done = h.swaps.take("E1", "vol2", offer.id)
        assertEquals(SwapStatus.DONE, done.status)
        assertEquals(listOf(dee), seats("S1"))
        assertEquals(1, h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S1" }.assigned)
        assertEquals(0, h.plans.view("E1", "owner").summary.missingSeats)
        assertEquals(listOf(SwapStatus.DONE), h.observed.map { it.status }.takeLast(1))
        assertEquals("SWAP_CLOSED", code { h.swaps.take("E1", "vol2", offer.id) }.code)
    }

    @Test fun approvalModeClaimsFirstAndACoordinatorDecides() {
        staffed()
        h.swaps.settings("E1", "owner", SwapSettings(true))
        val id = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        val claimed = h.swaps.take("E1", "vol2", id)
        assertEquals(SwapStatus.CLAIMED, claimed.status)
        assertEquals(listOf(sam), seats("S1"))
        assertEquals("ALREADY_CLAIMED", code { h.swaps.take("E1", "vol3", id) }.code)
        assertEquals(403, code { h.swaps.approve("E1", "vol2", id, SwapRequest()) }.status)
        val opsView = h.swaps.list("E1", "coord").swaps.single()
        assertEquals(dee, opsView.claimedById)
        h.swaps.reject("E1", "coord", id)
        assertEquals(SwapStatus.OPEN, h.swaps.list("E1", "coord").swaps.single().status)
        h.swaps.take("E1", "vol2", id)
        val done = h.swaps.approve("E1", "coord", id, SwapRequest())
        assertEquals(SwapStatus.DONE, done.status)
        assertEquals(listOf(dee), seats("S1"))
    }

    @Test fun coordinatorCanApproveAnyEligiblePersonButNotAnIneligibleOne() {
        staffed()
        val id = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        assertEquals("INVALID_INPUT", code { h.swaps.approve("E1", "coord", id, SwapRequest()) }.code)
        assertEquals("OVERLAP", code { h.swaps.approve("E1", "coord", id, SwapRequest(personId = rae)) }.code)
        assertEquals(SwapStatus.DONE, h.swaps.approve("E1", "coord", id, SwapRequest(personId = dee)).status)
    }

    @Test fun aSeatCanBeHandedOnAndBack() {
        staffed()
        // Dee takes S1, offers it on, and the organizer hands it back to Sam.
        val first = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        h.swaps.take("E1", "vol2", first)
        val back = h.swaps.offer("E1", "vol2", SwapRequest("S1")).id
        assertEquals(SwapStatus.DONE, h.swaps.approve("E1", "owner", back, SwapRequest(personId = sam)).status)
        assertEquals(listOf(sam), seats("S1"))
    }

    @Test fun offersNeedALinkAnOwnedSeatAndNoRecordedAttendance() {
        staffed()
        assertEquals(403, code { h.swaps.offer("E1", "stranger", SwapRequest("S1")) }.status)
        assertEquals(403, code { h.swaps.list("E1", "stranger") }.status)
        assertEquals("NOT_FOUND", code { h.swaps.offer("E1", "vol2", SwapRequest("S1")) }.code)
        assertEquals("NOT_FOUND", code { h.swaps.offer("E1", "vol", SwapRequest("S9")) }.code)
        h.swaps.offer("E1", "vol", SwapRequest("S1"))
        assertEquals("ALREADY_OFFERED", code { h.swaps.offer("E1", "vol", SwapRequest("S1")) }.code)
        h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "PRESENT"))
        assertTrue(h.swaps.list("E1", "vol2").swaps.isEmpty())
        assertEquals("ATTENDANCE_RECORDED", code { h.swaps.offer("E1", "owner", SwapRequest("S1", sam)) }.code)
        // A coordinator out of scope may not offer for someone.
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S2")))
        assertEquals(403, code { h.swaps.offer("E1", "coord", SwapRequest("S1", sam)) }.status)
    }

    @Test fun offerCanBeCancelledByOwnerOrCoordinatorButNotByOthers() {
        staffed()
        val id = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        assertEquals(403, code { h.swaps.cancel("E1", "vol2", id) }.status)
        assertEquals(SwapStatus.CANCELLED, h.swaps.cancel("E1", "vol", id).status)
        assertEquals("SWAP_CLOSED", code { h.swaps.take("E1", "vol2", id) }.code)
        val again = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        assertEquals(SwapStatus.CANCELLED, h.swaps.cancel("E1", "coord", again).status)
        assertEquals(listOf(sam), seats("S1"))
    }

    @Test fun volunteersNeverSeeContactsOrIdsOfOthers() {
        staffed()
        h.swaps.offer("E1", "vol", SwapRequest("S1"))
        val seen = h.swaps.list("E1", "vol2").swaps.single()
        assertNull(seen.offeredById)
        assertNull(seen.claimedById)
        assertEquals("Sam", seen.offeredBy)
        val text = h.swaps.list("E1", "vol2").toString() + h.swaps.list("E1", "coord").toString()
        assertFalse(text.contains("example.invalid"))
        assertFalse(text.contains("202"))
        assertEquals(sam, h.swaps.list("E1", "owner").swaps.single().offeredById)
        assertEquals(403, code { h.swaps.settings("E1", "coord", SwapSettings(true)) }.status)
    }

    @Test fun anOfferDiesWhenTheSeatIsRemoved() {
        staffed()
        val id = h.swaps.offer("E1", "vol", SwapRequest("S1")).id
        h.plans.unassign("E1", "owner", "S1", sam, null)
        assertTrue(h.swaps.list("E1", "vol2").swaps.isEmpty())
        assertEquals("OFFER_GONE", code { h.swaps.take("E1", "vol2", id) }.code)
    }

    @Test fun nobodyUnavailableForTheWholeShiftCanTakeIt() {
        staffed()
        val id = h.swaps.offer("E1", "vol3", SwapRequest("S2")).id
        // Sam is only free 09:00-10:00, so S2 (09:00-12:00) is out. Dee is fine.
        assertEquals("NOT_AVAILABLE", code { h.swaps.approve("E1", "owner", id, SwapRequest(personId = sam)) }.code)
        assertFalse(h.swaps.list("E1", "vol").swaps.single().canTake)
        h.swaps.take("E1", "vol2", id)
        assertEquals(2, seats("S2").size)
        assertTrue(dee in seats("S2") && rae !in seats("S2"))
    }
}
