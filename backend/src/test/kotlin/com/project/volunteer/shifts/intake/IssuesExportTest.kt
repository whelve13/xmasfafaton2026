package com.project.volunteer.shifts.intake

import com.project.volunteer.config.jwt.Principal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper

class IssuesExportTest {
    private fun principal(id: String) = Principal(id, "$id@example.invalid", "Demo", id,
        Jwt.withTokenValue("synthetic").header("alg", "none").subject(id).build(), emptyList())

    private class Store : IntakeStore {
        var state = IntakeSnapshot()
        var writes = 0
        override fun requireOrganizer(event: String, actor: String) {
            if (actor !in setOf("owner", "second") || event !in setOf("E1", "E2"))
                throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (state.revision != expected) conflict()
            state = next
            writes++
        }
    }

    private class TestClock : Clock() {
        var now: Instant = Instant.EPOCH
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
    }

    private val shifts = "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nA,Sâmbătă,08:00,20:00,Info,0,2\n" +
        "BAD,Fri,8,9,Info,1,2"
    // Every cell carries a recognisable private value that must never reach the report.
    private val volunteers = "Marca temporală,Nume complet,Email,Telefon,Vârsta,Disponibilitate," +
        "Post preferat,Observații\n" +
        "2026-11-20 09:00,Zelda Privatescu,zelda.private@example.invalid,+37369111222,33,depinde,Info," +
        "nota-secreta-1\n" +
        "2026-11-20 09:00,Yoel Privatescu,,,abc,sâmbătă 8-12,Info,nota-secreta-2\n" +
        "2026-11-20 09:00,Xena Privatescu,xena.private@example.invalid,not-a-phone,34,sâmbătă 8-12\n" +
        "2026-11-20 10:00,Xena Altcineva,xena.private@example.invalid,,34,sâmbătă 9-12,Info,nota-secreta-3"
    private val secrets = listOf("Zelda", "Yoel", "Xena", "Privatescu", "Altcineva", "private@example", "37369111222",
        "not-a-phone", "nota-secreta", "abc", "depinde", "33", "34")

    private val clock = TestClock()
    private val store = Store()
    private val service = ImportService(store, clock)
    private val mvc = MockMvcBuilders.standaloneSetup(IntakeController(service)).build()
    private val mapper = JsonMapper.builder().build()

    private fun upload(event: String = "E1", user: String = "owner") =
        mvc.perform(multipart("/api/v1/events/$event/shifts/preview")
            .file(MockMultipartFile("volunteers", volunteers.toByteArray()))
            .file(MockMultipartFile("shifts", shifts.toByteArray())).principal(principal(user))).andReturn().response

    private fun previewId() = mapper.readTree(upload().contentAsByteArray)["previewId"].asString()

    private fun report(id: String, event: String = "E1", user: String? = "owner") = mvc.perform(
        get("/api/v1/events/$event/shifts/preview/$id/issues.csv")
            .also { if (user != null) it.principal(principal(user)) }).andReturn().response

    @Test fun ownerGetsAUtf8ExcelFriendlyReportWithoutPersonalData() {
        val response = report(previewId())
        assertEquals(200, response.status)
        assertEquals("text/csv;charset=UTF-8", response.contentType)
        assertEquals("no-store", response.getHeader("Cache-Control"))
        assertTrue(response.getHeader("Content-Disposition")!!.startsWith("attachment"))
        val bytes = response.contentAsByteArray
        assertEquals(listOf(0xEF, 0xBB, 0xBF), bytes.take(3).map { it.toInt() and 0xFF })
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val rows = text.trimEnd().split("\r\n")
        assertEquals("Fișier,Rând,Tip problemă,Explicație,Corecție sugerată", rows.first())
        assertTrue(rows.size > 4, text)
        for (row in rows) assertEquals(5, row.split(Regex(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)")).size, row)
        assertTrue(rows.any { it.startsWith("ture,3,TURA_ZI_INVALIDA") }, text)
        assertTrue(rows.any { it.startsWith("voluntari,2,") && "DISPONIBILITATE_NECLARA" in it }, text)
        assertTrue(rows.any { "EMAIL_INVALID" in it || "TELEFON_INVALID" in it || "VARSTA_INVALIDA" in it }, text)
        assertTrue(rows.any { "NUME_DIFERITE" in it }, text)
        for (secret in secrets) assertFalse(text.contains(secret, ignoreCase = true), secret)
        assertFalse(text.contains("Fri"))
    }

    @Test fun reportIsReadOnlyAndRepeatable() {
        val id = previewId()
        val first = report(id).contentAsByteArray
        assertTrue(first.contentEquals(report(id).contentAsByteArray))
        assertEquals(0, store.writes)
        // The preview is still usable for the real import afterwards.
        val body = mapper.writeValueAsBytes(CommitRequest(id, 0))
        val result = mvc.perform(post("/api/v1/events/E1/shifts/import").principal(principal("owner"))
            .contentType("application/json").content(body)).andReturn().response
        assertEquals(200, result.status)
        assertEquals(1, store.writes)
    }

    @Test fun onlyTheOwningOrganizerOfThatEventAndPreviewCanDownload() {
        val id = previewId()
        assertEquals(401, report(id, user = null).status)
        assertEquals(403, report(id, user = "intruder").status)
        assertEquals(403, report(id, event = "unknown").status)
        assertEquals(409, report(id, user = "second").status)
        assertEquals(409, report(id, event = "E2").status)
        assertEquals(409, report("no-such-preview").status)
        for (denied in listOf(report(id, user = "intruder"), report(id, user = "second"), report("x")))
            for (secret in secrets + id) assertFalse(denied.contentAsString.contains(secret, ignoreCase = true))
    }

    @Test fun expiredPreviewsAreRejected() {
        val local = MockMvcBuilders.standaloneSetup(IntakeController(service)).build()
        val id = previewId()
        clock.now = Instant.ofEpochMilli(900_000)
        val response = local.perform(get("/api/v1/events/E1/shifts/preview/$id/issues.csv")
            .principal(principal("owner"))).andReturn().response
        assertEquals(409, response.status)
        assertTrue(response.contentAsString.contains("EXPIRED"))
    }

    @Test fun cellsAreEscapedAndSpreadsheetFormulasNeutralised() {
        val preview = IntakePreview("p", 0, 0, emptyList(), emptyList(), emptyList(), listOf(
            Issue("=cmd|' /C calc'!A0", 7, "=HYPERLINK(\"http://example.invalid\",\"x\")"),
            Issue("volunteers", 8, "+1 sau, \"citat\"\nrând nou"),
            Issue("volunteers", 9, "@SUM(1)"), Issue("volunteers", 10, "-2+3"), Issue("volunteers", 11, "\tTab")
        ), Counts(0, 0, 0, 0, 0))
        val text = issuesCsv(preview).toString(Charsets.UTF_8)
        assertTrue(text.contains("'=cmd|' /C calc'!A0"), text)
        assertTrue(text.contains("\"'=HYPERLINK(\"\"http://example.invalid\"\",\"\"x\"\")\""), text)
        assertTrue(text.contains("\"'+1 sau, \"\"citat\"\"\nrând nou\""), text)
        for (marker in listOf("'@SUM(1)", "'-2+3", "'\tTab")) assertTrue(text.contains(marker), marker)
        for (line in text.split("\r\n").drop(1).filter { it.isNotBlank() && !it.startsWith("\"") && it.length > 1 }) {
            val firstCell = line.substringBefore(',')
            assertFalse(firstCell.firstOrNull() in setOf('=', '+', '-', '@'), line)
        }
    }

    @Test fun emptyReportStillHasAHeader() {
        val clean = ImportService(Store())
        val id = clean.preview("E1", "owner", "name,email,availability\nAna,ana@example.invalid,sat 8-20".toByteArray(),
            "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nA,Sâmbătă,08:00,20:00,Info,0,2".toByteArray()).previewId
        val text = clean.issuesReport("E1", "owner", id).toString(Charsets.UTF_8)
        assertEquals("\uFEFFFișier,Rând,Tip problemă,Explicație,Corecție sugerată\r\n", text)
    }

    @Test fun warningsPointToTheOffendingSourceRow() {
        val clean = ImportService(Store())
        val data = "timestamp,name,email,availability\n" +
            "not-a-date,Ana,ana@example.invalid,sat 8-12\n" +
            "2026-11-20 09:00,Ana Maria,ana@example.invalid,sun 8-12\n" +
            "2026-11-20 09:00,Solo,solo@example.invalid,sat 8-12\n" +
            "broken,Solo,solo2@example.invalid,sat 8-12"
        val shiftFile = "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nA,Sâmbătă,08:00,20:00,Info,0,2\n" +
            "B,Duminică,08:00,20:00,Info,0,2"
        val id = clean.preview("E1", "owner", data.toByteArray(), shiftFile.toByteArray()).previewId
        val rows = clean.issuesReport("E1", "owner", id).toString(Charsets.UTF_8).trim().split("\r\n")
        assertTrue(rows.any { it.startsWith("voluntari,2,DATA_INVALIDA") }, rows.toString())
        assertTrue(rows.none { it.startsWith("voluntari,3,DATA_INVALIDA") }, rows.toString())
        assertTrue(rows.any { it.startsWith("voluntari,5,DATA_INVALIDA") }, rows.toString())
        val group = rows.filter { "NUME_DIFERITE" in it || "DISPONIBILITATE_MODIFICATA" in it }
        assertTrue(group.isNotEmpty() && group.all { it.contains("GRUP_") && it.contains("2; 3") }, group.toString())
    }
}
