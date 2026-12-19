package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.planner.AttendanceService
import com.project.volunteer.shifts.planner.MarkRequest
import com.project.volunteer.shifts.planner.ShiftExtras
import com.project.volunteer.shifts.planner.Status
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tools.jackson.databind.json.JsonMapper

private fun fails(block: () -> Unit) = assertFailsWith<IntakeError> { block() }

/**
 * Smart Replacement from the coordinator's check-in screen: several absences at once, the engine's
 * ranking kept as it is, and the same capacity and concurrency rules as the organizer's path.
 * Seed: S1 (Registration, min 3, max 3) has Ana and Maria present and Alex absent; the coordinator
 * may open S1 only.
 */
class CoordinatorReplacementTest {
    private val h = ReplacementHarness()
    private val ev = h.eventId
    private val ana = h.ana.personId
    private val alex = h.alex.personId
    private val elena = h.candPref.personId
    private val dan = h.candLight.personId

    private fun roster() = h.attendance.shiftRoster(ev, "coord", "S1")
    private fun coverage() = h.service.liveCoverage(ev, "S1", "coord")

    @Test fun twoAbsencesAreCoveredIndependentlyAndNamedOnTheRoster() {
        h.seedDemoState()
        h.attendance.mark(ev, "coord", MarkRequest("S1", ana, "ABSENT"))
        assertEquals(2, coverage().remainingReplacementNeed)
        // Without saying whose seat is covered, two open absences are ambiguous.
        assertEquals("AMBIGUOUS_ABSENCE", fails { h.extras.cover(ev, "coord", "S1", elena) }.code)

        h.extras.cover(ev, "coord", "S1", elena, alex)
        assertEquals(1, coverage().remainingReplacementNeed)
        assertEquals(listOf(ana), coverage().uncoveredAbsentVolunteers.map { it.personId })
        h.extras.cover(ev, "coord", "S1", dan, ana)

        val rows = roster().rows.associateBy { it.personId }
        assertEquals("Elena", rows.getValue(alex).coveredBy)
        assertEquals("Dan", rows.getValue(ana).coveredBy)
        assertEquals("Alex", rows.getValue(elena).replacing)
        assertEquals("Ana", rows.getValue(dan).replacing)
        assertEquals("ABSENT", rows.getValue(alex).status)
        assertEquals(0, coverage().remainingReplacementNeed)
        assertEquals(2, h.planStore.read(ev).replacements.size)
    }

    @Test fun anAbsenceAlreadyCoveredCannotBeReplacedAgain() {
        h.seedDemoState()
        h.extras.cover(ev, "coord", "S1", elena, alex)
        assertEquals("VACANCY_ALREADY_FILLED", fails { h.extras.replacements(ev, "coord", "S1", alex) }.code)
        assertEquals("VACANCY_ALREADY_FILLED", fails { h.extras.cover(ev, "coord", "S1", dan, alex) }.code)
        // Retrying the same cover is the same cover.
        val version = h.planStore.read(ev).version
        h.extras.cover(ev, "coord", "S1", elena, alex)
        assertEquals(version, h.planStore.read(ev).version)
        assertEquals(1, h.planStore.read(ev).replacements.size)
        // Someone who is not absent cannot be "replaced".
        assertEquals("NOT_ABSENT", fails { h.extras.replacements(ev, "coord", "S1", ana) }.code)
    }

    @Test fun suggestionsKeepTheEngineRankingAndItsOwnReasons() {
        h.seedDemoState()
        val engine = h.service.candidates(ev, "S1", RecommendationQuery(includeAll = true)).candidates
        val shown = h.extras.replacements(ev, "coord", "S1", alex)
        assertEquals(engine.map { it.personId }, shown.map { it.personId })
        assertNotEquals(shown.map { it.label }.sortedBy { it.lowercase() }, shown.map { it.label })
        assertEquals((1..shown.size).toList(), shown.map { it.rank })
        assertEquals(elena, shown.first().personId)
        assertTrue(shown.first().bestMatch)
        assertTrue(shown.drop(1).none { it.bestMatch })
        assertEquals(engine.map { c -> c.reasons.map { it.code } }, shown.map { it.reasons })
        assertTrue(RecommendationReasonCode.PREFERRED_POST_MATCH in shown.first().reasons)
        // The same request twice gives the same order.
        assertEquals(shown, h.extras.replacements(ev, "coord", "S1", alex))
        val json = JsonMapper.builder().build().writeValueAsString(shown)
        for (secret in listOf("example.invalid", "email", "phone", "age", "notes", "windows", "assignedMinutes")) {
            assertFalse(json.contains(secret), "leaked $secret")
        }
    }

    @Test fun aReplacementWhoIsAbsentReopensTheSeat() {
        h.seedDemoState()
        h.extras.cover(ev, "coord", "S1", elena, alex)
        h.attendance.mark(ev, "coord", MarkRequest("S1", elena, "ABSENT"))
        assertNull(roster().rows.single { it.personId == alex }.coveredBy)
        val again = h.extras.replacements(ev, "coord", "S1", alex)
        assertFalse(again.any { it.personId == elena })
        h.extras.cover(ev, "coord", "S1", dan, alex)
        assertEquals("Dan", roster().rows.single { it.personId == alex }.coveredBy)
    }

    @Test fun theOriginalArrivingLateCannotPushTheShiftOverItsMaximum() {
        h.seedDemoState()
        h.extras.cover(ev, "coord", "S1", elena, alex)
        val late = MarkRequest("S1", alex, "LATE", arrival = "10:00")
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT", fails { h.attendance.mark(ev, "coord", late) }.code)
        assertEquals(Status.ABSENT, h.planStore.read(ev).attendance.single { it.personId == alex }.status)
    }

    @Test fun nothingToReplaceWhenTheShiftIsFull() {
        h.seedDemoState(withAbsence = false)
        assertEquals(emptyList(), h.extras.replacements(ev, "coord", "S1"))
        assertEquals("NOT_ABSENT", fails { h.extras.cover(ev, "coord", "S1", elena) }.code)
    }

    @Test fun coordinatorsOutsideTheirShiftsOrAfterARevokeAreRefused() {
        h.seedDemoState()
        assertEquals(403, fails { h.extras.replacements(ev, "coord", "S2") }.status)
        assertEquals(403, fails { h.extras.cover(ev, "coord", "S2", dan, h.candBackToBack.personId) }.status)
        // The organizer-only replacement screen stays organizer-only.
        assertEquals(403, fails { h.service.recommendCandidates(ev, "S1", "coord") }.status)
        h.access.revoke(ev, "owner", "coord")
        assertEquals(403, fails { h.extras.replacements(ev, "coord", "S1") }.status)
        assertEquals(403, fails { h.extras.cover(ev, "coord", "S1", elena, alex) }.status)
        assertEquals(403, fails { h.service.liveCoverage(ev, "S1", "coord") }.status)
        assertTrue(h.planStore.read(ev).replacements.isEmpty())
    }

    @Test fun simultaneousCoversOfDifferentAbsencesBothLandAndOfTheSameOneOnlyOnce() {
        h.seedDemoState()
        h.attendance.mark(ev, "coord", MarkRequest("S1", ana, "ABSENT"))
        val radu = h.candBackToBack.personId
        val calls: List<() -> Unit> = listOf(
            { h.extras.cover(ev, "coord", "S1", elena, alex) },
            { h.extras.cover(ev, "coord", "S1", dan, ana) },
            { h.extras.cover(ev, "owner", "S1", radu, ana) }
        )
        val pool = Executors.newFixedThreadPool(calls.size)
        val gate = CountDownLatch(1)
        val jobs = calls.map { call -> pool.submit<Result<Unit>> { gate.await(); runCatching { call() } } }
        gate.countDown()
        val codes = jobs.map { it.get() }.mapNotNull { (it.exceptionOrNull() as? IntakeError)?.code }
        pool.shutdown()
        // Alex's seat is always covered. Ana's seat is covered exactly once, by Dan or by Radu.
        assertEquals(listOf("VACANCY_ALREADY_FILLED"), codes)
        val records = h.planStore.read(ev).replacements
        assertEquals(2, records.size)
        assertEquals(1, records.count { it.replacedPersonId == ana })
        assertEquals(elena, records.single { it.replacedPersonId == alex }.replacementPersonId)
    }

    @Test fun hoursCoverageAndPublicTotalsFollowTheReplacementAfterAReload() {
        h.seedDemoState()
        h.extras.cover(ev, "coord", "S1", elena, alex)
        h.attendance.mark(ev, "coord", MarkRequest("S1", elena, "PRESENT"))
        // Fresh services over the same store, as after a page refresh or a restart.
        val extras = ShiftExtras(h.kit, h.access, h.clock)
        val attendance = AttendanceService(h.kit, h.access, h.planStore, { "Demo Event" }, h.clock)
        val rows = extras.replacements(ev, "coord", "S1")
        assertEquals(emptyList(), rows)
        val shift = attendance.shiftRoster(ev, "coord", "S1")
        assertEquals("PRESENT", shift.rows.single { it.personId == elena }.status)
        assertEquals(180, attendance.hours(ev, "owner").people.single { it.personId == elena }.minutes)
        assertEquals(0, attendance.hours(ev, "owner").people.single { it.personId == alex }.minutes)
        assertEquals(0, h.service.liveCoverage(ev, "S1", "coord").remainingReplacementNeed)
        // The public page lists the published roster; worked time includes the replacement's minutes.
        val published = h.publication.publish(ev, "owner")
        val schedule = h.publication.schedule(published.publicId!!)
        assertEquals(attendance.hours(ev, "owner").totalMinutes, schedule.totals.workedMinutes)
        assertEquals(540, schedule.totals.workedMinutes)
        assertFalse(JsonMapper.builder().build().writeValueAsString(schedule).contains("ABSENT"))
    }

    @Test fun coverageAndRosterCountersSeparateEffectiveStaffingFromArrivals() {
        val seed = h.seedDemoState(withAbsence = false)
        h.planStore.save(
            ev, seed.version, 1L,
            seed.copy(attendance = emptyList())
        )
        // Mark two of three originals ABSENT and cover both with pending replacements.
        h.attendance.mark(ev, "coord", MarkRequest("S1", ana, "ABSENT"))
        h.attendance.mark(ev, "coord", MarkRequest("S1", alex, "ABSENT"))
        h.extras.cover(ev, "coord", "S1", elena, alex)
        h.extras.cover(ev, "coord", "S1", dan, ana)

        val cov = coverage()
        assertEquals(3, cov.minRequired)
        assertEquals(3, cov.expectedEffectiveStaffing)
        assertEquals(0, cov.actualAttendanceCount)
        assertEquals(2, cov.absentCount)
        assertEquals(2, cov.confirmedReplacements)
        assertEquals(2, cov.replacementsAwaitingCheckIn)
        assertEquals(1, cov.pendingCount)

        val entry = h.attendance.roster(ev, "coord").single { it.shift.shiftId == "S1" }
        assertEquals(5, entry.assigned)
        assertEquals(3, entry.expectedStaffing)
        assertEquals(2, entry.replacements)
        assertEquals(0, entry.remainingNeed)

        val dash = h.attendance.coordinated("coord").single().coverage!!
        assertEquals(3, dash.expectedStaffing)
        assertEquals(3, dash.assigned)
        assertEquals(0, dash.present + dash.late)
        assertEquals(2, dash.absent)
        assertEquals(2, dash.replacements)
        assertEquals(3, dash.pending)

        // After one replacement checks in, arrivals and pending update without changing coverage.
        h.attendance.mark(ev, "coord", MarkRequest("S1", elena, "PRESENT"))
        val after = coverage()
        assertEquals(3, after.expectedEffectiveStaffing)
        assertEquals(1, after.actualAttendanceCount)
        assertEquals(1, after.replacementsAwaitingCheckIn)
        assertEquals(1, after.pendingCount)
    }
}
