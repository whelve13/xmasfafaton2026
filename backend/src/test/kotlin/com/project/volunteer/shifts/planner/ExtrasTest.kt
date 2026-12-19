package com.project.volunteer.shifts.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShiftEditTest {
    private val h = Harness()
    private val sam get() = h.personId("Sam")
    private fun request(
        start: String = "09:00", end: String = "10:00", min: Int? = 1, max: Int? = 1, confirm: Boolean? = null
    ) = ShiftRequest("sat", start, end, "Info", min, max, confirm)

    @Test fun addingAnImpossibleThirdShiftShowsOneMissingSeatAndRemovingRestoresIt() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val added = h.shifts.save("E1", "owner", "S3", request())
        assertEquals(1, added.plan.summary.missingSeats)
        assertEquals(listOf("S3"), added.plan.summary.uncovered)
        val replanned = h.plans.generate("E1", "owner", GenerateRequest(keepManual = false))
        assertEquals(1, replanned.summary.missingSeats)
        val seats = replanned.shifts.flatMap { s -> s.volunteers.map { it.personId to s.shift } }
        for ((id, shift) in seats) {
            assertTrue(seats.filter { it.first == id && it.second != shift }.none { it.second.collides(shift) })
        }
        val removed = h.shifts.remove("E1", "owner", "S3", null)
        assertEquals(0, removed.plan.summary.missingSeats)
        assertEquals(2, removed.plan.shifts.size)
    }

    @Test fun invalidShiftsAreRejectedWithReasons() {
        fun bad(id: String, r: ShiftRequest) = assertEquals(400, code { h.shifts.save("E1", "owner", id, r) }.status)
        bad("S3", request(start = "10:00", end = "09:00"))
        bad("S3", request(start = "9am"))
        bad("S3", request(min = 3, max = 2))
        bad("S3", request(min = -1))
        bad("S3", request(max = 0, min = 0))
        bad("S3", request(min = null))
        bad("S3", ShiftRequest("MON", "09:00", "10:00", "Info", 1, 1))
        bad("S3", ShiftRequest("SAT", "09:00", "10:00", " ", 1, 1))
        bad("bad id!", request())
        assertEquals(403, code { h.shifts.save("E1", "coord", "S3", request()) }.status)
        assertEquals(404, code { h.shifts.remove("E1", "owner", "S9", null) }.status)
    }

    @Test fun editsThatBreakSeatsNeedConfirmationAndKeepRecordedAttendance() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val narrower = request(start = "09:00", end = "12:00", min = 1, max = 1).copy(post = "Hall")
        val warn = code { h.shifts.save("E1", "owner", "S2", narrower) }
        assertEquals("WOULD_UNASSIGN", warn.code)
        assertEquals(2, h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S2" }.assigned)
        val done = h.shifts.save("E1", "owner", "S2", narrower.copy(confirm = true))
        assertEquals(1, done.removedSeats.size)
        assertEquals(1, h.plans.view("E1", "owner").shifts.first { it.shift.shiftId == "S2" }.assigned)
        h.attendance.mark("E1", "owner", MarkRequest("S1", sam, "PRESENT"))
        val later = request(start = "10:00", end = "11:00").copy(confirm = true)
        assertEquals("ATTENDANCE_RECORDED", code { h.shifts.save("E1", "owner", "S1", later) }.code)
        assertEquals("ATTENDANCE_RECORDED", code { h.shifts.remove("E1", "owner", "S1", true) }.code)
    }

    @Test fun removingAnImportedShiftSticksAndNeedsConfirmWhenStaffed() {
        h.plans.generate("E1", "owner", GenerateRequest())
        assertEquals("WOULD_UNASSIGN", code { h.shifts.remove("E1", "owner", "S2", null) }.code)
        val result = h.shifts.remove("E1", "owner", "S2", true)
        assertEquals(listOf("S1"), result.plan.shifts.map { it.shift.shiftId })
        assertEquals(1, h.plans.generate("E1", "owner", GenerateRequest()).shifts.size)
    }
}

class ExtrasTest {
    private val h = Harness(spare = true)
    private val rae get() = h.personId("Rae")

    private fun staffed() {
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", allShifts = true))
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
    }

    @Test fun absentSeatCanBeCoveredOnceAndKeepsItsRecord() {
        staffed()
        assertEquals(emptyList(), h.extras.replacements("E1", "coord", "S2").map { it.label })
        assertEquals(403, code { h.extras.replacements("E1", "vol", "S2") }.status)
        h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "ABSENT"))
        assertEquals(listOf("Dee"), h.extras.replacements("E1", "coord", "S2").map { it.label })
        val roster = h.extras.cover("E1", "coord", "S2", "p_zz_dee")
        assertEquals(3, roster.rows.size)
        assertEquals("ABSENT", roster.rows.first { it.personId == rae }.status)
        assertEquals("PENDING", roster.rows.first { it.personId == "p_zz_dee" }.status)
        // A retried cover is the same cover, not a second one.
        assertEquals(3, h.extras.cover("E1", "coord", "S2", "p_zz_dee").rows.size)
        assertEquals(0, h.attendance.hours("E1", "owner").people.first { it.name == "Dee" }.minutes)
    }

    @Test fun coverUsesTheReplacementPathSoHeadcountAndCorrectionsStayWithinTheMaximum() {
        staffed()
        h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "ABSENT"))
        h.extras.cover("E1", "coord", "S2", "p_zz_dee")
        val id = h.publication.publish("E1", "owner").publicId!!
        val hall = h.publication.schedule(id).shifts.first { it.shiftId == "S2" }
        assertEquals(2, hall.assigned)
        assertTrue(hall.assigned <= hall.max)
        assertFalse(h.publication.state("E1", "owner").unpublishedChanges)
        // Rae cannot come back while Dee holds the seat: that would be three people for two seats.
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT",
            code { h.attendance.mark("E1", "coord", MarkRequest("S2", rae, "PRESENT")) }.code)
        h.attendance.mark("E1", "coord", MarkRequest("S2", h.personId("Alex"), "PRESENT"))
        h.attendance.mark("E1", "coord", MarkRequest("S2", "p_zz_dee", "PRESENT"))
        val rows = h.extras.cover("E1", "coord", "S2", "p_zz_dee").rows
        assertEquals(2, rows.count { it.status == "PRESENT" })
        // Dee's hours count publicly even though only the planned names are listed.
        assertEquals(360, h.publication.schedule(id).totals.workedMinutes)
        assertFalse(h.publication.schedule(id).shifts.flatMap { it.volunteers }.any { it.startsWith("Dee") })
    }

    @Test fun coverNeedsAnAbsenceAndAScopeMatch() {
        staffed()
        assertEquals("NOT_ABSENT", code { h.extras.cover("E1", "coord", "S2", "p_zz_dee") }.code)
        assertEquals("NOT_ABSENT", code { h.extras.cover("E1", "owner", "S1", "p_zz_dee") }.code)
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S1")))
        assertEquals(403, code { h.extras.cover("E1", "coord", "S2", "p_zz_dee") }.status)
    }

    @Test fun qrCodeMarksPresentOnceAndOnlyForItsOwnShift() {
        staffed()
        val mine = h.attendance.mine("vol").single().shifts.single()
        val qr = mine.checkInCode!!
        assertEquals(43, qr.length)
        assertEquals("INVALID_CODE", code { h.extras.scan("E1", "coord", "S2", ScanRequest(qr)) }.code)
        assertEquals("INVALID_CODE", code { h.extras.scan("E1", "coord", "S1", ScanRequest("nope")) }.code)
        assertEquals("INVALID_CODE", code { h.extras.scan("E1", "coord", "S1", ScanRequest(null)) }.code)
        assertEquals(403, code { h.extras.scan("E1", "vol", "S1", ScanRequest(qr)) }.status)
        val row = h.extras.scan("E1", "coord", "S1", ScanRequest(qr))
        assertEquals("PRESENT", row.status)
        assertEquals(60, row.minutes)
        val again = h.extras.scan("E1", "coord", "S1", ScanRequest(qr))
        assertEquals(1, again.rev)
        h.attendance.mark("E1", "coord", MarkRequest("S1", h.personId("Sam"), "ABSENT"))
        assertEquals("ABSENT", h.extras.scan("E1", "coord", "S1", ScanRequest(qr)).status)
        assertEquals(qr, h.attendance.mine("vol").single().shifts.single().checkInCode)
    }

    @Test fun csvExportHasNoContactsAndNeutralizesFormulas() {
        staffed()
        h.attendance.mark("E1", "coord", MarkRequest("S1", h.personId("Sam"), "PRESENT"))
        val csv = h.extras.hoursCsv("E1", "owner")
        assertTrue(csv.startsWith("name,shift,post,day,start,end,status,minutes\r\n"))
        assertTrue(csv.contains("Sam,S1,"))
        assertFalse(csv.contains("example.invalid"))
        assertEquals(403, code { h.extras.hoursCsv("E1", "coord") }.status)
        assertEquals("'=SUM(1)", spreadsheetSafe("=SUM(1)"))
        assertEquals("'@x", spreadsheetSafe("@x"))
        assertEquals("\"a,\"\"b\"\"\"", spreadsheetSafe("a,\"b\""))
        assertEquals("plain", spreadsheetSafe("plain"))
    }
}
