package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.intake.IntakeError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tools.jackson.databind.json.JsonMapper

internal fun code(block: () -> Unit) = assertFailsWith<IntakeError> { block() }

private const val VOL = "vol@example.invalid"

class PlanServiceTest {
    private val h = Harness()

    private fun names(view: PlanView, shift: String) =
        view.shifts.first { it.shift.shiftId == shift }.volunteers.map { it.name }.sorted()

    @Test fun rehearsalPlan() {
        val view = h.plans.generate("E1", "owner", GenerateRequest())
        assertEquals(listOf("Sam"), names(view, "S1"))
        assertEquals(listOf("Alex", "Rae"), names(view, "S2"))
        assertEquals(0, view.summary.missingSeats)
        assertTrue(view.summary.uncovered.isEmpty())
        assertEquals(1L, view.version)
        assertTrue(h.plans.generate("E1", "owner", GenerateRequest()).shifts.all { it.covered })
    }

    @Test fun previewDoesNotSave() {
        val view = h.plans.generate("E1", "owner", GenerateRequest(preview = true))
        assertFalse(view.saved)
        assertEquals(0L, h.plans.view("E1", "owner").version)
        assertEquals(0, h.plans.view("E1", "owner").summary.assignedSeats)
    }

    @Test fun shortageIsReportedAndNobodyIsDoubleBooked() {
        val shortage = Harness("intake/shortage.csv")
        val view = shortage.plans.generate("E1", "owner", GenerateRequest())
        assertEquals(1, view.summary.missingSeats)
        assertEquals(1, view.summary.uncovered.size)
        val gap = view.shifts.first { !it.covered }
        assertEquals(1, gap.missing)
        assertTrue(gap.note.orEmpty().contains("needs 1 more person"))
        val people = view.shifts.flatMap { s -> s.volunteers.map { it.personId to s.shift } }
        for ((id, shift) in people) {
            assertTrue(people.filter { it.first == id && it.second != shift }.none { it.second.collides(shift) })
        }
    }

    @Test fun manualRulesAreEnforced() {
        val sam = h.personId("Sam")
        val alex = h.personId("Alex")
        assertEquals("NOT_AVAILABLE", code { h.plans.assign("E1", "owner", SeatRequest("S2", sam)) }.code)
        h.plans.assign("E1", "owner", SeatRequest("S1", sam))
        assertEquals("ALREADY_ASSIGNED", code { h.plans.assign("E1", "owner", SeatRequest("S1", sam)) }.code)
        assertEquals("FULL", code { h.plans.assign("E1", "owner", SeatRequest("S1", alex)) }.code)
        h.plans.assign("E1", "owner", SeatRequest("S2", alex))
        assertEquals("OVERLAP", code { h.plans.assign("E1", "owner", SeatRequest("S1", alex)) }.code)
        assertEquals(404, code { h.plans.assign("E1", "owner", SeatRequest("S9", alex)) }.status)
        assertEquals(404, code { h.plans.assign("E1", "owner", SeatRequest("S1", "nobody")) }.status)
    }

    @Test fun moveAndRemoveKeepTheLimits() {
        val alex = h.personId("Alex")
        h.plans.assign("E1", "owner", SeatRequest("S2", alex))
        val moved = h.plans.move("E1", "owner", MoveRequest(alex, "S2", "S1"))
        assertEquals(listOf("Alex"), names(moved, "S1"))
        assertEquals(emptyList(), names(moved, "S2"))
        assertEquals(404, code { h.plans.move("E1", "owner", MoveRequest(alex, "S2", "S1")) }.status)
        val removed = h.plans.unassign("E1", "owner", "S1", alex, null)
        assertEquals(0, removed.summary.assignedSeats)
        h.plans.unassign("E1", "owner", "S1", alex, null)
    }

    @Test fun manualSeatsSurviveRegenerationAndStalePlansAreRejected() {
        val alex = h.personId("Alex")
        h.plans.assign("E1", "owner", SeatRequest("S1", alex))
        val view = h.plans.generate("E1", "owner", GenerateRequest())
        assertEquals(listOf("Alex"), names(view, "S1"))
        assertEquals(Source.MANUAL, view.shifts.first { it.shift.shiftId == "S1" }.volunteers.single().source)
        assertEquals("STALE_PLAN", code { h.plans.generate("E1", "owner", GenerateRequest(expectedVersion = 0)) }.code)
        val replanned = h.plans.generate("E1", "owner", GenerateRequest(keepManual = false))
        assertEquals(listOf("Sam"), names(replanned, "S1"))
    }

    @Test fun twoClientsCompetingForTheLastSeatCannotOverbook() {
        val alex = h.personId("Alex")
        val rae = h.personId("Rae")
        val pool = Executors.newFixedThreadPool(2)
        val gate = CountDownLatch(1)
        val results = listOf(alex, rae).map { id ->
            pool.submit<String> {
                gate.await()
                runCatching { h.plans.assign("E1", "owner", SeatRequest("S1", id)) }
                    .fold({ "ok" }, { (it as IntakeError).code })
            }
        }
        gate.countDown()
        val outcome = results.map { it.get() }.sorted()
        pool.shutdown()
        assertEquals(listOf("FULL", "ok"), outcome)
        assertEquals(1, h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S1" }.assigned)
    }

    @Test fun reImportedOrRemovedPeopleAreIgnoredNotTrusted() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val sam = h.personId("Sam")
        h.intake.snapshot = h.intake.snapshot.copy(skipped = h.intake.snapshot.skipped + sam,
            records = h.intake.snapshot.records.map { if (it.personId == sam) it.copy(windows = emptyList()) else it })
        val view = h.plans.view("E1", "owner")
        assertEquals(emptyList(), names(view, "S1"))
        assertEquals(1, view.summary.missingSeats)
    }

    @Test fun planNeedsAnImport() {
        h.intake.snapshot = com.project.volunteer.shifts.intake.IntakeSnapshot()
        assertEquals("NO_PLAN", code { h.plans.view("E1", "owner") }.code)
    }
}

class PermissionTest {
    private val h = Harness()
    private val mapper = JsonMapper.builder().build()

    private fun grantAndLink() {
        h.access.grant("E1", "owner", CoordinatorRequest("Coord@Example.invalid", allShifts = true))
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        h.plans.generate("E1", "owner", GenerateRequest())
    }

    @Test fun onlyTheOwnerPlansAndSeesContacts() {
        grantAndLink()
        for (actor in listOf("coord", "vol", "other", "stranger")) {
            assertEquals(403, code { h.plans.view("E1", actor) }.status)
            assertEquals(403, code { h.plans.generate("E1", actor, GenerateRequest()) }.status)
            assertEquals(403, code { h.plans.assign("E1", actor, SeatRequest("S1", h.personId("Sam"))) }.status)
            val request = CoordinatorRequest("vol@example.invalid", allShifts = true)
            assertEquals(403, code { h.access.grant("E1", actor, request) }.status)
            assertEquals(403, code { h.publication.publish("E1", actor) }.status)
            assertEquals(403, code { h.attendance.hours("E1", actor) }.status)
        }
        val full = mapper.writeValueAsString(h.plans.people("E1", "owner"))
        assertTrue(full.contains("sam@example.invalid"))
        assertTrue(full.contains("\"age\""))
    }

    @Test fun coordinatorsNeverReceiveContactsOrAge() {
        grantAndLink()
        val people = h.plans.people("E1", "coord")
        assertTrue(people.all { it is SafePerson })
        val roster = mapper.writeValueAsString(listOf(h.attendance.roster("E1", "coord"),
            h.attendance.shiftRoster("E1", "coord", "S2"), people))
        for (secret in listOf("example.invalid", "+1202", "age", "email", "phone", "sourceRows")) {
            assertFalse(roster.contains(secret), "leaked $secret")
        }
    }

    @Test fun coordinatorsAreScopedToTheirEventAndShifts() {
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S1")))
        h.plans.generate("E1", "owner", GenerateRequest())
        assertEquals(listOf("S1"), h.attendance.roster("E1", "coord").map { it.shift.shiftId })
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S2") }.status)
        val sam = h.personId("Sam")
        val alex = h.personId("Alex")
        h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "present"))
        assertEquals(403, code { h.attendance.mark("E1", "coord", MarkRequest("S2", alex, "present")) }.status)
        // The same account has no rights on the other event.
        assertEquals(403, code { h.attendance.roster("E2", "coord") }.status)
        assertEquals(403, code { h.attendance.mark("E2", "coord", MarkRequest("S1", sam, "present")) }.status)
        h.access.revoke("E1", "owner", "coord")
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
    }

    @Test fun volunteerSeesOnlyOwnShiftsAndMinutes() {
        grantAndLink()
        h.attendance.mark("E1", "owner", MarkRequest("S1", h.personId("Sam"), "PRESENT"))
        val mine = h.attendance.mine("vol")
        assertEquals(1, mine.size)
        assertEquals(listOf("S1"), mine.single().shifts.map { it.shift.shiftId })
        assertEquals(60, mine.single().totalMinutes)
        assertEquals(emptyList(), h.attendance.mine("vol2"))
        assertEquals(emptyList(), h.attendance.mine("owner"))
        assertEquals(403, code { h.attendance.roster("E1", "vol") }.status)
        val attempt = MarkRequest("S1", h.personId("Sam"), "PRESENT")
        assertEquals(403, code { h.attendance.mark("E1", "vol", attempt) }.status)
    }

    @Test fun accountsLinkOnceAndMustExist() {
        grantAndLink()
        val rae = h.personId("Rae")
        assertEquals("ACCOUNT_LINKED", code { h.access.link("E1", "owner", rae, LinkRequest(VOL)) }.code)
        val ghost = LinkRequest("ghost@example.invalid")
        assertEquals("NO_ACCOUNT", code { h.access.link("E1", "owner", rae, ghost) }.code)
        assertEquals(400, code { h.access.grant("E1", "owner", CoordinatorRequest(" ")) }.status)
        val unknown = CoordinatorRequest("coord@example.invalid", listOf("S9"))
        assertEquals(404, code { h.access.grant("E1", "owner", unknown) }.status)
        assertEquals(404, code { h.access.link("E1", "owner", "ghost", LinkRequest("vol2@example.invalid")) }.status)
        val view = h.access.view("E1", "owner")
        assertEquals(listOf("coord"), view.coordinators.map { it.userId })
        assertEquals(listOf("vol"), view.links.map { it.userId })
        h.access.unlink("E1", "owner", h.personId("Sam"))
        assertEquals(emptyList(), h.attendance.mine("vol"))
    }
}

class AttendanceAndPublicTest {
    private val h = Harness()
    private val mapper = JsonMapper.builder().build()
    private val sam get() = h.personId("Sam")
    private val alex get() = h.personId("Alex")
    private val rae get() = h.personId("Rae")

    private fun checkIn() {
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", allShifts = true))
        h.plans.generate("E1", "owner", GenerateRequest())
        h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "PRESENT"))
        h.attendance.mark("E1", "coord", MarkRequest("S2", alex, "LATE", arrival = "09:15"))
        h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "ABSENT"))
    }

    @Test fun rehearsalHoursAndCorrection() {
        checkIn()
        val hours = h.attendance.hours("E1", "owner")
        assertEquals(225, hours.totalMinutes)
        assertEquals("3 h 45 min", hours.totalLabel)
        assertEquals(mapOf("Sam" to 60, "Alex" to 165, "Rae" to 0), hours.people.associate { it.name to it.minutes })
        assertEquals(1, hours.absent)
        val fixed = h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "PRESENT"))
        assertEquals(180, fixed.minutes)
        h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "PRESENT"))
        assertEquals(405, h.attendance.hours("E1", "owner").totalMinutes)
        assertEquals("6 h 45 min", h.attendance.hours("E1", "owner").totalLabel)
    }

    @Test fun retriedSavesAreIdempotent() {
        checkIn()
        val before = h.store.read("E1").attendance
        val again = h.attendance.mark("E1", "coord", MarkRequest("S2", alex, "late", arrival = "9:15"))
        assertEquals(before, h.store.read("E1").attendance)
        assertEquals(1, again.rev)
        assertEquals(165, again.minutes)
        assertEquals(3, h.store.read("E1").attendance.size)
        h.attendance.mark("E1", "coord", MarkRequest("S2", alex, "LATE", arrival = "09:30"))
        assertEquals(2, h.store.read("E1").attendance.first { it.personId == alex }.rev)
    }

    @Test fun staleAndInvalidMarksAreRejected() {
        checkIn()
        val stale = MarkRequest("S1", sam, "ABSENT", expectedRev = 0)
        assertEquals("STALE_MARK", code { h.attendance.mark("E1", "coord", stale) }.code)
        assertEquals(400, code { h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "maybe")) }.status)
        assertEquals(422, code { h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "LATE")) }.status)
        assertEquals("NOT_ASSIGNED", code { h.attendance.mark("E1", "coord", MarkRequest("S1", alex, "PRESENT")) }.code)
        assertEquals(404, code { h.attendance.mark("E1", "coord", MarkRequest("S9", alex, "PRESENT")) }.status)
        h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "PENDING"))
        assertEquals(165, h.attendance.hours("E1", "owner").totalMinutes)
    }

    @Test fun recordedAttendanceProtectsTheSeat() {
        checkIn()
        assertEquals("ATTENDANCE_RECORDED", code { h.plans.unassign("E1", "owner", "S1", sam, null) }.code)
        assertEquals("ATTENDANCE_RECORDED", code { h.plans.move("E1", "owner", MoveRequest(sam, "S1", "S2")) }.code)
        val view = h.plans.generate("E1", "owner", GenerateRequest(keepManual = false))
        assertEquals(listOf("Sam"), view.shifts.first { it.shift.shiftId == "S1" }.volunteers.map { it.name })
    }

    @Test fun publicScheduleShowsOnlySafeFields() {
        checkIn()
        assertEquals(false, h.publication.state("E1", "owner").published)
        val state = h.publication.publish("E1", "owner")
        val id = state.publicId!!
        val schedule = h.publication.schedule(id)
        assertEquals(2, schedule.shifts.size)
        assertEquals(listOf("Sam"), schedule.shifts.first { it.shiftId == "S1" }.volunteers)
        assertEquals(listOf("Alex", "Rae"), schedule.shifts.first { it.shiftId == "S2" }.volunteers)
        assertTrue(schedule.shifts.all { it.covered })
        assertEquals(225, schedule.totals.workedMinutes)
        h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "PRESENT"))
        assertEquals(405, h.publication.schedule(id).totals.workedMinutes)
        assertEquals("6 h 45 min", h.publication.schedule(id).totals.workedLabel)
        val json = mapper.writeValueAsString(schedule)
        for (secret in listOf("example.invalid", "personId", "p_", "email", "phone", "age", "PRESENT", "LATE", "ABSENT",
            "arrival", "09:15")) {
            assertFalse(json.contains(secret), "public leaked $secret")
        }
    }

    @Test fun draftChangesStayPrivateUntilRepublished() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val id = h.publication.publish("E1", "owner").publicId!!
        h.plans.unassign("E1", "owner", "S2", rae, null)
        assertTrue(h.publication.state("E1", "owner").unpublishedChanges)
        assertEquals(listOf("Alex", "Rae"), h.publication.schedule(id).shifts.first { it.shiftId == "S2" }.volunteers)
        val again = h.publication.publish("E1", "owner")
        assertEquals(id, again.publicId)
        assertEquals(2, again.version)
        assertFalse(again.unpublishedChanges)
        assertEquals(listOf("Alex"), h.publication.schedule(id).shifts.first { it.shiftId == "S2" }.volunteers)
        assertEquals(1, h.publication.schedule(id).totals.missingSeats)
    }

    @Test fun withdrawnOrGuessedLinksReturnNothing() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val id = h.publication.publish("E1", "owner").publicId!!
        assertEquals(24, id.length)
        h.publication.withdraw("E1", "owner")
        assertEquals(404, code { h.publication.schedule(id) }.status)
        for (bad in listOf("nope", "../etc/passwd", "x".repeat(24), "")) {
            assertEquals(404, code { h.publication.schedule(bad) }.status)
        }
        assertEquals(id, h.publication.publish("E1", "owner").publicId)
        assertEquals(2, h.publication.schedule(id).shifts.size)
    }
}
