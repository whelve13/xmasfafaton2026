package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.contracts.Shift
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class CalendarExportTest {
    private val h = Harness()
    private val zone = ZoneId.of("Europe/Chisinau")
    private val eventDate = LocalDate.of(2026, 12, 18) // Friday before SAT 19 Dec / SUN 20 Dec
    private val attendanceWithMeta = AttendanceService(
        h.kit,
        h.access,
        h.store,
        { "Festivalul de Crăciun" },
        h.clock,
        { eventId ->
            if (eventId == "E1") {
                CalendarEventMeta("Festivalul de Crăciun, Chișinău", eventDate, "Piața Marii Adunări, nr. 1; cort A")
            } else {
                CalendarEventMeta("Other", null, null)
            }
        },
        zone
    )

    private fun user(id: String) = Principal(
        id,
        "$id@example.invalid",
        "Demo",
        id,
        Jwt.withTokenValue("synthetic").header("alg", "none").subject(id).build(),
        emptyList()
    )

    @Test fun resolvesWeekendDatesAcrossWinterAndSummerDst() {
        val winter = resolveShiftInstants("SAT", "09:00", "12:00", LocalDate.of(2026, 12, 18), zone)
        assertNotNull(winter)
        // Europe/Chisinau is UTC+2 in December.
        assertEquals(Instant.parse("2026-12-19T07:00:00Z"), winter.first)
        assertEquals(Instant.parse("2026-12-19T10:00:00Z"), winter.second)

        val summer = resolveShiftInstants("SUN", "08:00", "12:00", LocalDate.of(2026, 7, 17), zone)
        assertNotNull(summer)
        // Europe/Chisinau is UTC+3 in July.
        assertEquals(Instant.parse("2026-07-19T05:00:00Z"), summer.first)
        assertEquals(Instant.parse("2026-07-19T09:00:00Z"), summer.second)

        val overnight = resolveShiftInstants("SUN", "22:00", "01:00", LocalDate.of(2026, 12, 18), zone)
        assertNotNull(overnight)
        assertEquals(Instant.parse("2026-12-20T20:00:00Z"), overnight.first)
        assertEquals(Instant.parse("2026-12-20T23:00:00Z"), overnight.second)
    }

    @Test fun escapingAndUtf8FoldingRespectRfc5545Limits() {
        val escaped = escapeIcsText("A\\B;C,D\nLine2\r\nLine3")
        assertEquals("A\\\\B\\;C\\,D\\nLine2\\nLine3", escaped)

        val longLine =
            "SUMMARY:Înregistrare și Logistică — Festivalul Voluntarilor din Chișinău cu detalii suplimentare"
        val folded = foldIcsLine(longLine)
        assertTrue(folded.contains("\r\n "))
        for (segment in folded.split("\r\n")) {
            assertTrue(segment.toByteArray(StandardCharsets.UTF_8).size <= 75)
        }
        assertEquals(longLine, folded.replace("\r\n ", ""))
    }

    @Test fun buildsValidIcsWithReminderDeterministicUidAndNoSecrets() {
        val shift = Shift("T01", "SAT", "08:00", "12:00", "Înregistrare", 6, 10)
        val meta = CalendarEventMeta("Eveniment Test, Chișinău", eventDate, "Str. Ștefan cel Mare; 1")
        val item = CalendarShift("E1", "p_sam", meta, shift, 3, "PENDING")

        val first = buildIcs(listOf(item), zone, h.clock, "My Shifts")
        val second = buildIcs(listOf(item), zone, h.clock, "My Shifts")

        assertEquals(first, second)
        assertTrue(first.endsWith("\r\n"))
        assertTrue(first.contains("BEGIN:VCALENDAR\r\n"))
        assertTrue(first.contains("VERSION:2.0\r\n"))
        assertTrue(first.contains("X-WR-TIMEZONE:Europe/Chisinau\r\n"))
        assertTrue(first.contains("UID:E1-T01-p_sam@volunteer\r\n"))
        assertTrue(first.contains("DTSTART:20261219T060000Z\r\n"))
        assertTrue(first.contains("DTEND:20261219T100000Z\r\n"))
        assertTrue(first.contains("SEQUENCE:3\r\n"))
        assertTrue(first.contains("BEGIN:VALARM\r\n"))
        assertTrue(first.contains("ACTION:DISPLAY\r\n"))
        assertTrue(first.contains("TRIGGER:-PT30M\r\n"))
        assertTrue(first.contains("END:VALARM\r\n"))
        assertTrue(first.contains("LOCATION:Str. Ștefan cel Mare\\; 1\r\n"))
        assertFalse(first.contains("example.invalid"))
        assertFalse(first.contains("checkInCode"))
    }

    @Test fun calendarEndpointsEnforceAuthScopeAndHeaders() {
        h.plans.generate("E1", "owner", GenerateRequest())
        val sam = h.personId("Sam")
        h.access.link("E1", "owner", sam, LinkRequest("vol@example.invalid"))
        val code = attendanceWithMeta.mine("vol").first().shifts.first().checkInCode.orEmpty()

        val mvc = MockMvcBuilders.standaloneSetup(MyShiftsController(attendanceWithMeta)).build()

        // Anonymous rejected with 401.
        assertEquals(401, mvc.perform(get("/api/v1/shifts/mine.ics")).andReturn().response.status)

        // Linked volunteer receives all own shifts as text/calendar with no PII or QR secret.
        val allResp = mvc.perform(get("/api/v1/shifts/mine.ics").principal(user("vol"))).andReturn().response
        assertEquals(200, allResp.status)
        assertEquals("no-store", allResp.getHeader("Cache-Control"))
        assertEquals("nosniff", allResp.getHeader("X-Content-Type-Options"))
        assertTrue(allResp.contentType.orEmpty().startsWith("text/calendar"))
        assertTrue(allResp.getHeader("Content-Disposition").orEmpty().contains("volunteer-shifts.ics"))
        val body = allResp.getContentAsString(StandardCharsets.UTF_8)
        assertTrue(body.contains("UID:E1-S1-$sam@volunteer"))
        assertTrue(body.contains("TRIGGER:-PT30M"))
        assertTrue(body.contains("LOCATION:Piața Marii Adunări\\, nr. 1\\; cort A"))
        assertFalse(body.contains("example.invalid"))
        assertFalse(body.contains(code))

        // Per-event and per-shift downloads succeed for the linked shift.
        val shiftResp = mvc.perform(get("/api/v1/shifts/mine/E1/S1.ics").principal(user("vol"))).andReturn().response
        assertEquals(200, shiftResp.status)
        val disposition = shiftResp.getHeader("Content-Disposition").orEmpty()
        assertTrue(disposition.contains("festivalul-de-craciun-chisinau-s1.ics"))

        // Other users, unlinked organizers, and unassigned shifts get 404.
        val otherUserStatus = mvc.perform(get("/api/v1/shifts/mine.ics").principal(user("vol2")))
            .andReturn().response.status
        val unlinkedOwnerStatus = mvc.perform(get("/api/v1/shifts/mine/E1.ics").principal(user("owner")))
            .andReturn().response.status
        val unassignedShiftStatus = mvc.perform(get("/api/v1/shifts/mine/E1/S2.ics").principal(user("vol")))
            .andReturn().response.status
        assertEquals(404, otherUserStatus)
        assertEquals(404, unlinkedOwnerStatus)
        assertEquals(404, unassignedShiftStatus)
    }

    @Test fun missingEventDateReturnsConflictInsteadOfSilentEmptyFile() {
        val noDateService = AttendanceService(h.kit, h.access, h.store, { "No date event" }, h.clock)
        h.plans.generate("E1", "owner", GenerateRequest())
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))

        val error = code { noDateService.calendar("vol", "E1") }
        assertEquals(409, error.status)
        assertEquals("EVENT_DATE_MISSING", error.code)
    }

    @Test fun mineAndCoordinatedIncludeResolvedDatesAndLocation() {
        h.plans.generate("E1", "owner", GenerateRequest())
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        h.access.grant("E1", "owner", CoordinatorRequest("coord@example.invalid", listOf("S1")))

        val mine = attendanceWithMeta.mine("vol")
        assertEquals(1, mine.size)
        assertEquals("Festivalul de Crăciun, Chișinău", mine.first().title)
        assertEquals("2026-12-18", mine.first().startDate)
        assertEquals("Piața Marii Adunări, nr. 1; cort A", mine.first().location)
        assertEquals("2026-12-19", mine.first().shifts.first().date)

        val coord = attendanceWithMeta.coordinated("coord")
        assertEquals(1, coord.size)
        assertFalse(coord.first().allShifts)
        assertEquals("2026-12-18", coord.first().startDate)
        assertEquals("Piața Marii Adunări, nr. 1; cort A", coord.first().location)
    }
}
