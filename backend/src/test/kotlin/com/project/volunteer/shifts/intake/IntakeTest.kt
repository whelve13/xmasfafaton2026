package com.project.volunteer.shifts.intake

import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class IntakeTest {
    private val shifts = """ID,Zi,Început,Sfârșit,Post,Minim,Maxim
        |A,Sâmbătă,08:00,20:00,Info,0,2
        |B,Duminică,08:00,23:00,Info,1,3""".trimMargin().toByteArray()
    private val signup = "name,email,phone,availability\nA,a@example.test,,Saturday morning".toByteArray()
    private val fixtureRoot = Path.of("..", "fixtures")

    @Test fun quotedFieldsAndPhysicalLines() {
        val input = "\uFEFFNume complet;Telefon;Disponibilitate;Observații\r\n" +
            "\"Ana; \"\"A\"\"\";069 123 456;Sâmbătă;\"a,\r\nb\"\r\nB;069456789"
        val draft = prepare(input.toByteArray(), shifts)
        assertEquals("Ana; \"A\"", draft.people.first().displayName)
        assertEquals("a,\nb", draft.people.first().notes)
        assertEquals(listOf(4, 4), draft.issues.map { it.row })
        assertEquals(4, draft.people.last().sources.single().row)
        assertTrue(draft.people.last().windows.isEmpty())
    }

    @Test fun handlesBadFilesAndContinuesAfterInvalidShifts() {
        assertFailsWith<IntakeError> { prepare(byteArrayOf(-61, 40), shifts) }
        assertFailsWith<IntakeError> { prepare("name,phone\nA,123".toByteArray(), shifts) }
        val more = "\nA,sat,8,12,P,1,1\nC,sun,22,23,P,4,2\nD,Fri,8,9,P,1,2\nE,sat,09:60,12,P,1,2\nF,sat,11,11,P,1,2"
        val result = prepare(signup, shifts + more.toByteArray())
        assertEquals(2, result.shifts.size)
        assertEquals(listOf(4,5,6,7,8), result.issues.map { it.row })
    }

    @Test fun phoneAndEmailAreIndependentLinks() {
        assertEquals("+37369502816", phoneKey("069 502 816"))
        assertEquals("+37369502816", phoneKey("+373 69 502 816"))
        assertEquals("+12025550101", phoneKey("+1 202-555-0101"))
        assertEquals(null, phoneKey("123"))
        assertEquals(null, emailKey("invalid"))
        val data = """name,email,phone,availability
            |One,A@EXAMPLE.TEST,,Saturday
            |Two,,069502816,Sunday
            |Bridge, a@example.test ,+37369502816,Sunday
            |Unlinked,,123,
            |Other,,123,""".trimMargin()
        val result = prepare(data.toByteArray(), shifts)
        assertEquals(listOf(3,1,1), result.people.map { it.sources.size })
        assertEquals(setOf("email","telefon"), result.people.first().matches.toSet())
        assertEquals(1, result.counts.identities)
    }

    @Test fun latestNonBlankWinsRegardlessOfOrder() {
        val header = "timestamp,name,phone,availability,age\n"
        val rows = listOf("2026-11-20 12:00,New,069123456,sun,",
            "2026-11-19 08:00,Old,+37369123456,sat,21")
        for (order in listOf(rows, rows.reversed())) {
            val p = prepare((header + order.joinToString("\n")).toByteArray(), shifts).people.single()
            assertEquals("New", p.displayName)
            assertEquals("21", p.age)
            assertEquals("SUN", p.windows.single().day)
            assertEquals(2, p.warnings.size)
        }
    }

    @Test fun intervalsPreservePreciseBoundsAndUncertainty() {
        val a = Availability(prepare(signup, shifts).shifts)
        val morning = listOf(Window("SAT","08:00","12:00"))
        for (s in listOf("sambata dimineata", "суббота утро", "Sat morning", "sâmb. 8–12")) {
            assertEquals(morning, a.parseAvailability(s), s)
        }
        assertEquals(listOf(Window("SUN","08:00","23:00")), a.parseAvailability("воскресенье весь день"))
        assertEquals(listOf(Window("SAT","10:00","16:00")), a.parseAvailability("sâmbătă 10-16"))
        assertEquals(listOf(Window("SAT","09:00","13:00")), a.parseAvailability("Sambata de la 9 pana la 13"))
        assertEquals(listOf(Window("SUN","12:00","20:00")), a.parseAvailability("duminică între 12 și 20"))
        assertEquals(listOf(Window("SAT","08:00","16:00")), a.parseAvailability("sat 8-12; sat 12-16"))
        assertEquals(listOf(Window("SAT","08:00","12:00"), Window("SUN","16:00","20:00")),
            a.parseAvailability("sâmbătă 8:00–12:00, duminică 16-20"))
        for (s in listOf("după 16:00 ambele zile", "Sat + Sun, all day", "sâmbătă și duminică după prânz"))
            assertEquals(2, a.parseAvailability(s).size, s)
        for (s in listOf("", "vineri seara", "după ora 14", "depinde", "nu pot sâmbătă", "dimineața",
            "sat 19-10", "sat 09:70-10:00", "sat 9-12, depinde")) assertTrue(a.parseAvailability(s).isEmpty(), s)
    }

    private class Store : IntakeStore {
        var state = IntakeSnapshot()
        var writes = 0
        var locked = false
        override fun requireOrganizer(event: String, actor: String) {
            if (actor !in listOf("owner", "second")) throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (locked || state.revision != expected) conflict()
            state = next
            writes++
        }
    }

    @Test fun demoAndRetry() {
        val store = Store()
        val service = ImportService(store)
        val volunteers = Files.readAllBytes(fixtureRoot.resolve("signup.csv"))
        val demo = Files.readAllBytes(fixtureRoot.resolve("intake/demo.csv"))
        val shortage = Files.readAllBytes(fixtureRoot.resolve("intake/shortage.csv"))
        assertEquals(3, prepare(volunteers, shortage).shifts.size)
        val d = service.preview("e","owner", volunteers, demo)
        assertEquals(0, store.writes)
        assertEquals(3, d.people.first().sources.size)
        assertEquals("09:00", d.people.first().windows.single().start)
        val result = service.commit("e","owner", CommitRequest(d.previewId, 0))
        assertEquals(ImportResult(1,3,3,2,2), result)
        val ids = store.state.roster().map { it.personId }
        store.locked = true
        val again = service.preview("e","owner", volunteers, demo)
        assertEquals(0, service.commit("e","owner", CommitRequest(again.previewId, 1)).added)
        assertEquals(ids, store.state.roster().map { it.personId })
        assertEquals(1, store.writes)
        val replacement = service.preview("e","owner", volunteers, shortage)
        assertFailsWith<IntakeError> { service.commit("e","owner", CommitRequest(replacement.previewId, 1)) }
        assertEquals(1, store.writes)
    }

    @Test fun actorEventRevisionAndExpiryAreBound() {
        val store = Store()
        val service = ImportService(store)
        val d = service.preview("e","owner", signup, shifts)
        val request = CommitRequest(d.previewId, 0)
        assertEquals(403, assertFailsWith<IntakeError> { service.preview("e","coordinator",signup,shifts) }.status)
        assertEquals(403, assertFailsWith<IntakeError> { service.commit("e","volunteer",request) }.status)
        assertEquals(409, assertFailsWith<IntakeError> { service.commit("e","second",request) }.status)
        assertEquals(409, assertFailsWith<IntakeError> { service.commit("other","owner",request) }.status)
        assertFailsWith<IntakeError> { service.commit("e","owner",request.copy(expectedRevision = 1)) }
        val clock = object : Clock() {
            var now = Instant.EPOCH
            override fun instant() = now
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
        }
        val expiring = ImportService(store,clock)
        val old = expiring.preview("e","owner", signup, shifts)
        clock.now = Instant.ofEpochSecond(901)
        assertFailsWith<IntakeError> { expiring.commit("e","owner", CommitRequest(old.previewId,0)) }
        assertEquals(0, store.writes)
    }

    @Test fun editsPersistAndStalePreviewCannotOverwrite() {
        val store = Store()
        val service = ImportService(store)
        val draft = service.preview("e","owner",signup,shifts)
        val id = draft.people.single().personId
        val edit = Correction(id, "Corrected", windows = listOf(Window("SUN","11:00","13:00")))
        val request = CommitRequest(draft.previewId,0,listOf(edit))
        assertFailsWith<IntakeError> {
            service.commit("e","owner",request.copy(corrections = listOf(edit.copy(personId = "bad"))))
        }
        service.commit("e","owner",request)
        assertEquals("Corrected", store.state.roster().single().displayName)
        assertEquals("SUN", store.state.roster().single().windows.single().day)
        assertFailsWith<IntakeError> { service.commit("e","owner",request) }
        assertEquals("Corrected", service.preview("e","owner",signup,shifts).people.single().displayName)
    }

    @Test fun localChallengeFilesWhenPresent() {
        val volunteers = Path.of("../voluntari.csv")
        val shiftsFile = Path.of("../ture.csv")
        assumeTrue(Files.exists(volunteers) && Files.exists(shiftsFile))
        val v = Files.readAllBytes(volunteers)
        val s = Files.readAllBytes(shiftsFile)
        val store = Store()
        val service = ImportService(store)
        val d = service.preview("e","owner",v,s)
        assertEquals(120,d.people.size)
        assertEquals(30,d.people.count { it.sources.size == 2 })
        assertEquals(90,d.people.count { it.sources.size == 1 })
        assertEquals(14,d.shifts.size)
        val rows = d.people.flatMap { it.sources }
        assertEquals(150,rows.size)
        assertEquals(listOf(4,8,2,43), listOf(Signup::email,Signup::phone,Signup::availability,Signup::preferredPost)
            .map { field -> rows.count { field(it).isBlank() } })
        val phrases = rows.map { it.availability }.filter { it.isNotBlank() }.distinct()
        assertEquals(44,phrases.size)
        assertEquals(37,phrases.count { Availability(d.shifts).parseAvailability(it).isNotEmpty() })
        service.commit("e","owner", CommitRequest(d.previewId, 0))
        val repeat = service.preview("e","owner",v,s)
        assertEquals(0, service.commit("e","owner", CommitRequest(repeat.previewId, 1)).added)
        assertEquals(1, store.writes)
    }
}
