package com.project.volunteer.shifts.intake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ReimportTest {
    private class Store : IntakeStore {
        var state = IntakeSnapshot()
        var writes = 0
        override fun requireOrganizer(event: String, actor: String) {
            if (actor != "owner") throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (state.revision != expected) conflict()
            state = next
            writes++
        }
    }

    private val shifts = """ID,Zi,Început,Sfârșit,Post,Minim,Maxim
        |A,Sâmbătă,08:00,20:00,Info,0,2
        |B,Duminică,08:00,23:00,Info,1,3""".trimMargin()
    private val header = "timestamp,name,email,phone,availability,preferred post"
    private val rows = listOf(
        "2026-11-20 09:00,One,one@example.invalid,,sat 09-12,Info",
        "2026-11-20 09:01,Two,two@example.invalid,,sat 10-12,Info",
        "2026-11-20 09:02,Three,three@example.invalid,,depinde,",
        "2026-11-20 09:03,Pat Nocontact,,,sat 09-12,",
        "2026-11-20 09:04,Merged,merged@example.invalid,,sat 09-12,",
        "2026-11-20 09:05,Merged,merged@example.invalid,069123456,sat 09-12,"
    )

    private fun csv(list: List<String>) = (header + "\n" + list.joinToString("\n")).toByteArray()

    @Test fun manualCorrectionsSurviveReorderedUpload() {
        val store = Store()
        val service = ImportService(store)
        val first = service.preview("e", "owner", csv(rows), shifts.toByteArray())
        fun id(name: String) = first.people.first { it.displayName == name }.personId
        val corrections = listOf(
            Correction(id("One"), displayName = "One Fixed", windows = listOf(Window("SUN", "10:00", "12:00"))),
            Correction(id("Two"), skip = true),
            Correction(id("Three"), windows = listOf(Window("SAT", "14:00", "16:00"))),
            Correction(id("Pat Nocontact"), email = "pat@example.invalid")
        )
        service.commit("e", "owner", CommitRequest(first.previewId, 0, corrections))
        val before = store.state

        val shuffled = rows.reversed()
        val second = service.preview("e", "owner", csv(shuffled), shifts.toByteArray())
        assertEquals(before.records.map { it.personId }.toSet(), second.people.map { it.personId }.toSet())
        val one = second.people.first { it.personId == id("One") }
        assertEquals("One Fixed", one.displayName)
        assertEquals(listOf(Window("SUN", "10:00", "12:00")), one.windows)
        assertEquals(listOf(id("Two")), second.previouslySkipped)
        val three = second.people.first { it.personId == id("Three") }
        assertEquals(listOf(Window("SAT", "14:00", "16:00")), three.windows)
        assertEquals("pat@example.invalid", second.people.first { it.personId == id("Pat Nocontact") }.email)
        // Row references describe the newly uploaded file (header is line 1).
        for (p in second.people) {
            val expected = p.sources.map { s ->
                shuffled.indexOfFirst { it.contains(s.name) && it.startsWith(s.timestamp) } + 2
            }
            assertEquals(expected, p.sources.map { it.row }, p.displayName)
        }
        val result = service.commit("e", "owner", CommitRequest(second.previewId, 1))
        assertEquals(0, result.added)
        assertEquals(before.roster().map { it.personId }.toSet(), store.state.roster().map { it.personId }.toSet())
        assertEquals(before.skipped, store.state.skipped)
        assertEquals(before.records.associate { it.personId to it.displayName },
            store.state.records.associate { it.personId to it.displayName })
        assertEquals(before.records.associate { it.personId to it.windows },
            store.state.records.associate { it.personId to it.windows })
        val rowsOf = store.state.people().flatMap { it.sourceRows }.sorted()
        assertEquals((2..7).toList(), rowsOf)
    }

    @Test fun identicalReuploadWritesNothing() {
        val store = Store()
        val service = ImportService(store)
        val a = service.preview("e", "owner", csv(rows), shifts.toByteArray())
        service.commit("e", "owner", CommitRequest(a.previewId, 0))
        val b = service.preview("e", "owner", csv(rows), shifts.toByteArray())
        assertEquals(0, service.commit("e", "owner", CommitRequest(b.previewId, 1)).added)
        assertEquals(1, store.writes)
    }

    @Test fun genuinelyChangedSourcesAreNotMaskedBySavedCorrections() {
        val store = Store()
        val service = ImportService(store)
        val first = service.preview("e", "owner", csv(rows), shifts.toByteArray())
        val one = first.people.first { it.displayName == "One" }.personId
        service.commit("e", "owner", CommitRequest(first.previewId, 0,
            listOf(Correction(one, windows = listOf(Window("SUN", "10:00", "12:00"))))))
        val changed = rows.toMutableList().also { it[0] = it[0].replace("sat 09-12", "sat 14-16") }
        val second = service.preview("e", "owner", csv(changed), shifts.toByteArray())
        assertEquals(listOf(Window("SAT", "14:00", "16:00")), second.people.first { it.personId == one }.windows)
    }

    @Test fun capacityChangesKeepCorrections() {
        val store = Store()
        val service = ImportService(store)
        val first = service.preview("e", "owner", csv(rows), shifts.toByteArray())
        val one = first.people.first { it.displayName == "One" }.personId
        val fix = Correction(one, displayName = "One Fixed")
        service.commit("e", "owner", CommitRequest(first.previewId, 0, listOf(fix)))
        val capacity = shifts.replace("Info,0,2", "Info,0,9")
        assertEquals("One Fixed", service.preview("e", "owner", csv(rows), capacity.toByteArray())
            .people.first { it.personId == one }.displayName)
    }

    @Test fun shiftHourChangesKeepManualCorrectionsAndRecomputeParsedAvailability() {
        val store = Store()
        val service = ImportService(store)
        val data = csv(listOf(
            "2026-11-20 09:00,Ana,,,sat morning,",
            "2026-11-20 09:01,Bob,bob@example.invalid,,sat 10-12,",
            "2026-11-20 09:02,Cy,cy@example.invalid,,sat morning,",
            "2026-11-20 09:03,Di,di@example.invalid,,sat morning,"
        ))
        val first = service.preview("e", "owner", data, shifts.toByteArray())
        fun id(n: String) = first.people.first { it.displayName == n }.personId
        val manual = listOf(Window("SUN", "10:00", "11:00"))
        service.commit("e", "owner", CommitRequest(first.previewId, 0, listOf(
            Correction(id("Ana"), displayName = "Ana Fixed", email = "ana@example.invalid"),
            Correction(id("Bob"), skip = true),
            Correction(id("Di"), windows = manual))))
        val later = shifts.replace("08:00,20:00", "09:00,20:00").replace("08:00,23:00", "09:00,23:00")
        val second = service.preview("e", "owner", data, later.toByteArray())
        fun person(n: String) = second.people.first { it.personId == id(n) }
        assertEquals("Ana Fixed", person("Ana").displayName)
        assertEquals("ana@example.invalid", person("Ana").email)
        assertEquals(listOf(id("Bob")), second.previouslySkipped)
        // Parsed availability follows the new opening hour; a manual interval stays as the organizer set it.
        assertEquals(listOf(Window("SAT", "09:00", "12:00")), person("Cy").windows)
        assertEquals(listOf(Window("SAT", "09:00", "12:00")), person("Ana").windows)
        assertEquals(manual, person("Di").windows)
        assertEquals(0, service.commit("e", "owner", CommitRequest(second.previewId, 1)).added)
    }

    @Test fun differentContactlessPersonAtTheSameRowGetsANewIdentity() {
        val store = Store()
        val service = ImportService(store)
        fun upload(name: String) = csv(listOf("2026-11-20 09:00,$name,,,sat 9-12,"))
        val first = service.preview("e", "owner", upload("Ana"), shifts.toByteArray())
        val ana = first.people.single().personId
        val fix = Correction(ana, email = "ana@example.invalid")
        service.commit("e", "owner", CommitRequest(first.previewId, 0, listOf(fix)))
        val second = service.preview("e", "owner", upload("Dana"), shifts.toByteArray())
        val dana = second.people.single()
        assertNotEquals(ana, dana.personId)
        val result = service.commit("e", "owner", CommitRequest(second.previewId, 1,
            listOf(Correction(dana.personId, email = "dana@example.invalid"))))
        assertEquals(1, result.added)
        assertEquals(listOf("Dana"), store.state.roster().map { it.displayName })
        // Identical anonymous rows stay matched one to one when they move.
        val twins = listOf("2026-11-20 09:00,Twin,,,sat 9-12,", "2026-11-20 09:00,Twin,,,sat 9-12,",
            "2026-11-20 09:00,Solo,,,sat 9-12,")
        val service2 = ImportService(Store())
        val a = service2.preview("f", "owner", csv(twins), shifts.toByteArray())
        fun mail(id: String) = "${id.takeLast(6)}@example.invalid"
        val edits = a.people.map { Correction(it.personId, email = mail(it.personId)) }
        service2.commit("f", "owner", CommitRequest(a.previewId, 0, edits))
        val b = service2.preview("f", "owner", csv(twins.reversed()), shifts.toByteArray())
        assertEquals(a.people.map { it.personId }.toSet(), b.people.map { it.personId }.toSet())
        assertEquals(3, b.people.map { it.personId }.toSet().size)
        for (p in b.people) assertEquals(mail(p.personId), p.email)
    }

    @Test fun manualAvailabilitySurvivesRepeatedScheduleChanges() {
        val service = ImportService(Store())
        val data = csv(listOf("2026-11-20 09:00,Ana,ana@example.invalid,,sat morning,",
            "2026-11-20 09:01,Cy,cy@example.invalid,,sat morning,"))
        fun hours(open: String) = shifts.replace("08:00,20:00", "$open,20:00").replace("08:00,23:00", "$open,23:00")
        val first = service.preview("e", "owner", data, hours("08:00").toByteArray())
        val ana = first.people.first { it.displayName == "Ana" }.personId
        val cy = first.people.first { it.displayName == "Cy" }.personId
        val manual = listOf(Window("SAT", "09:00", "12:00"))
        service.commit("e", "owner", CommitRequest(first.previewId, 0, listOf(
            Correction(ana, windows = manual),
            // The existing frontend echoes windows it did not change; that is not a manual override.
            Correction(cy, displayName = "Cy Fixed", windows = first.people.first { it.personId == cy }.windows))))
        var revision = 1L
        for (open in listOf("09:00", "08:00", "10:00", "08:00")) {
            val p = service.preview("e", "owner", data, hours(open).toByteArray())
            assertEquals(manual, p.people.first { it.personId == ana }.windows, open)
            val cyNow = p.people.first { it.personId == cy }
            assertEquals("Cy Fixed", cyNow.displayName)
            assertEquals(listOf(Window("SAT", open, "12:00")), cyNow.windows, open)
            service.commit("e", "owner", CommitRequest(p.previewId, revision, listOf(
                Correction(ana, windows = p.people.first { it.personId == ana }.windows),
                Correction(cy, windows = cyNow.windows))))
            revision++
        }
    }

    @Test fun automaticExclusionsClearWhenResolvedButManualSkipsStay() {
        val store = Store()
        val service = ImportService(store)
        val data = csv(listOf("2026-11-20 09:00,Ana,ana@example.invalid,,sat morning,",
            "2026-11-20 09:01,Bob,bob@example.invalid,,sat 14-16,",
            "2026-11-20 09:02,Cy,cy@example.invalid,,sat 14-16,"))
        val late = shifts.replace("08:00,20:00", "13:00,20:00")
        val first = service.preview("e", "owner", data, late.toByteArray())
        fun id(n: String) = first.people.first { it.displayName == n }.personId
        service.commit("e", "owner", CommitRequest(first.previewId, 0, listOf(Correction(id("Bob"), skip = true))))
        assertEquals(setOf("Cy"), store.state.roster().map { it.displayName }.toSet())
        val second = service.preview("e", "owner", data, shifts.toByteArray())
        assertEquals(listOf(id("Bob")), second.previouslySkipped)
        assertEquals(listOf(Window("SAT", "08:00", "12:00")), second.people.first { it.personId == id("Ana") }.windows)
        val result = service.commit("e", "owner", CommitRequest(second.previewId, 1))
        assertEquals(setOf("Ana", "Cy"), store.state.roster().map { it.displayName }.toSet())
        assertEquals(1, result.added)
        assertEquals(listOf(id("Bob")), store.state.skipped)
        // Same-hours reupload after the fix stays stable.
        assertEquals(listOf(id("Bob")), service.preview("e", "owner", data, shifts.toByteArray()).previouslySkipped)
    }
}
