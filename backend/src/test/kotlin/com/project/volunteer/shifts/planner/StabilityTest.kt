package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.intake.IntakeError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Many clients firing at once: repeated taps, retries and racing volunteers. */
class StabilityTest {
    private val h = Harness(spare = true)
    private val sam get() = h.personId("Sam")
    private val dee = "p_zz_dee"

    private fun <T> race(clients: Int, call: (Int) -> T): List<Result<T>> {
        val pool = Executors.newFixedThreadPool(clients)
        val gate = CountDownLatch(1)
        val jobs = (0 until clients).map { i ->
            pool.submit<Result<T>> {
                gate.await()
                runCatching { call(i) }
            }
        }
        gate.countDown()
        val results = jobs.map { it.get() }
        pool.shutdown()
        return results
    }

    private fun codes(results: List<Result<*>>) = results.mapNotNull { (it.exceptionOrNull() as? IntakeError)?.code }

    private fun staffed() {
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", allShifts = true))
        h.access.link("E1", "owner", sam, LinkRequest("vol@example.invalid"))
        h.access.link("E1", "owner", dee, LinkRequest("vol2@example.invalid"))
        h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
    }

    @Test fun tenSimultaneousTapsOnPresentCountSamOnce() {
        staffed()
        val results = race(10) { h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "PRESENT")) }
        // Every tap either lands or is told to reload; nothing else may fail and nothing is counted twice.
        assertTrue(results.all { it.isSuccess || codes(listOf(it)).single() in setOf("STALE_MARK", "STALE_REVISION") })
        assertTrue(results.any { it.isSuccess })
        val records = h.store.read("E1").attendance.filter { it.personId == sam }
        assertEquals(1, records.size)
        assertEquals(60, h.attendance.hours("E1", "owner").totalMinutes)
    }

    @Test fun scanningTheSameQrCodeFromManyPhonesCountsOnce() {
        staffed()
        val qr = h.attendance.mine("vol").single().shifts.single().checkInCode!!
        val results = race(6) { h.extras.scan("E1", "coord", "S1", ScanRequest(qr)) }
        assertTrue(results.any { it.isSuccess })
        assertEquals(1, h.store.read("E1").attendance.count { it.personId == sam })
        assertEquals(60, h.attendance.hours("E1", "owner").totalMinutes)
    }

    @Test fun twoVolunteersTakingTheSameSwapOnlyOneWins() {
        staffed()
        h.access.link("E1", "owner", h.personId("Rae"), LinkRequest("vol3@example.invalid"))
        val offer = h.swaps.offer("E1", "vol", SwapRequest("S1"))
        val results = race(2) { i -> h.swaps.take("E1", if (i == 0) "vol2" else "vol3", offer.id) }
        val winners = results.filter { it.isSuccess }
        // vol3 (Rae) works the overlapping shift, so only Dee can ever win; the loser must be refused cleanly.
        assertEquals(1, winners.size)
        assertEquals(1, codes(results).size)
        val seats = h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S1" }.volunteers.map { it.personId }
        assertEquals(listOf(dee), seats)
    }

    @Test fun retryingTheSameSeatRequestFiveTimesBooksOnePerson() {
        h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
        val results = race(5) { h.plans.assign("E1", "owner", SeatRequest("S2", dee)) }
        assertTrue(results.count { it.isSuccess } <= 1)
        assertTrue(codes(results).all { it in setOf("ALREADY_ASSIGNED", "FULL", "STALE_PLAN", "OVERLAP") })
        val seats = h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S2" }.volunteers
            .filter { it.personId == dee }
        assertTrue(seats.size <= 1)
    }

    @Test fun anOfferTappedTwiceCreatesOneOpenSwap() {
        staffed()
        val results = race(4) { h.swaps.offer("E1", "vol", SwapRequest("S1")) }
        assertTrue(results.any { it.isSuccess })
        assertEquals(1, h.swaps.list("E1", "vol").swaps.count { it.status == SwapStatus.OPEN })
    }
}
