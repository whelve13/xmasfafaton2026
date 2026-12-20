package com.project.volunteer.shifts.intake

import com.mongodb.client.MongoClients
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.shifts.planner.Account
import com.project.volunteer.shifts.planner.Accounts
import com.project.volunteer.shifts.planner.AttendanceService
import com.project.volunteer.shifts.planner.GenerateRequest
import com.project.volunteer.shifts.planner.MarkRequest
import com.project.volunteer.shifts.planner.MemoryPlanStore
import com.project.volunteer.shifts.planner.MongoPlanStore
import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanService
import com.project.volunteer.shifts.planner.PlanStore
import com.project.volunteer.shifts.planner.PublicationService
import com.project.volunteer.users.repository.UserRepository
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.mockito.Mockito
import org.springframework.data.mongodb.core.MongoTemplate

/** Import followed by planning, on memory storage and (when ION_TEST_URI is set) on real MongoDB. */
class PlannerIntegrationTest {
    private val root = Path.of("../fixtures")
    private val volunteers = Files.readAllBytes(root.resolve("signup.csv"))
    private val shifts = Files.readAllBytes(root.resolve("intake/demo.csv"))

    private class Wiring(val intake: IntakeStore, val plans: PlanStore) {
        val kit = PlanKit(intake, plans)
        val access = PlanAccess(intake, plans, object : Accounts {
            override fun byEmail(email: String): Account? = null
            override fun byId(id: String): Account? = null
        }, kit, { _, _ -> null })
        val planner = PlanService(kit, access)
        val attendance = AttendanceService(kit, access, plans, { "Demo" })
        val publication = PublicationService(kit, access, plans, { "Demo" })
        val importer = ImportService(intake)
    }

    private fun ownerOnly(store: IntakeStore) = object : IntakeStore by store {
        override fun requireOrganizer(event: String, actor: String) {
            if (actor != "owner") throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
    }

    private class Memory : IntakeStore {
        var state = IntakeSnapshot()
        override fun requireOrganizer(event: String, actor: String) = Unit
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (state.revision != expected) conflict()
            state = next
        }
    }

    private fun importAll(w: Wiring, event: String, data: ByteArray = volunteers, revision: Long = 0): ImportResult {
        val preview = w.importer.preview(event, "owner", data, shifts)
        return w.importer.commit(event, "owner", CommitRequest(preview.previewId, revision))
    }

    private fun seats(w: Wiring, event: String) =
        w.plans.read(event).assignments.map { it.shiftId to it.personId }.toSet()

    @Test fun memoryImportThenPlanRespectsAvailabilitySkipsAndExclusions() {
        val w = Wiring(ownerOnly(Memory()), MemoryPlanStore())
        val preview = w.importer.preview("E", "owner", volunteers, shifts)
        fun id(name: String) = preview.people.first { it.displayName == name }.personId
        // Rae is skipped by the organizer; Kim (no hours) and Pat (no contact) are excluded automatically.
        w.importer.commit("E", "owner", CommitRequest(preview.previewId, 0, listOf(Correction(id("Rae"), skip = true))))
        val view = w.planner.generate("E", "owner", GenerateRequest())
        assertEquals(1L, view.revision)
        assertEquals(1L, view.version)
        val assigned = seats(w, "E")
        assertEquals(setOf("S1" to id("Sam"), "S2" to id("Alex")), assigned)
        assertTrue(assigned.none { it.second in setOf(id("Rae"), id("Kim"), id("No contact, Pat")) })
        assertEquals(listOf("S2"), view.summary.uncovered)
        assertEquals(2, w.intake.read("E").roster().size)
    }

    @Test fun autoExcludedPeopleBecomeEligibleAfterTheirIssueIsFixed() {
        val w = Wiring(ownerOnly(Memory()), MemoryPlanStore())
        val first = w.importer.preview("E", "owner", volunteers, shifts)
        val kim = first.people.first { it.displayName == "Kim" }.personId
        w.importer.commit("E", "owner", CommitRequest(first.previewId, 0,
            listOf(Correction(kim, windows = listOf(Window("SAT", "09:00", "12:00"))))))
        w.planner.generate("E", "owner", GenerateRequest())
        assertTrue(seats(w, "E").any { it.second == kim })
    }

    private fun withMongo(block: (MongoTemplate) -> Unit) {
        val uri = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ion.test.uri not provided")
        MongoClients.create(uri).use { client ->
            val name = "ion_planner_" + UUID.randomUUID().toString().take(8)
            try { block(MongoTemplate(client, name)) } finally { client.getDatabase(name).drop() }
        }
    }

    private fun mongoWiring(mongo: MongoTemplate): Wiring {
        val store = MongoIntakeStore(mongo, Mockito.mock(EventRepository::class.java),
            Mockito.mock(UserRepository::class.java))
        return Wiring(ownerOnly(store), MongoPlanStore(mongo))
    }

    private fun document(mongo: MongoTemplate, event: String) =
        mongo.getCollection("shiftEvents").find(Document("_id", event)).first()!!

    @Test fun mongoSeparateCountersAndProtectionAfterPlanning() = withMongo { mongo ->
        val w = mongoWiring(mongo)
        val event = "E-MONGO"
        importAll(w, event)
        val ids = w.intake.read(event).roster().map { it.personId }
        w.planner.generate(event, "owner", GenerateRequest())
        var doc = document(mongo, event)
        assertEquals(1L, doc.getLong("revision"))
        assertEquals(1L, doc.getLong("planVersion"))
        assertEquals(3, w.plans.read(event).assignments.size)
        // Planning never rewrites people or shifts, and an identical re-upload is a no-op.
        val people = doc.getList("people", Document::class.java)
        assertEquals(5, people.size)
        assertEquals(0, importAll(w, event, revision = 1).added)
        assertEquals(doc.get("people"), document(mongo, event).get("people"))
        // A changed import is refused once assignments exist, and nothing changes.
        val changed = String(volunteers).replace("Rae,rae@example.invalid", "Raye,rae@example.invalid").toByteArray()
        val before = seats(w, event)
        val error = assertFailsWith<IntakeError> { importAll(w, event, data = changed, revision = 1) }
        assertEquals(409, error.status)
        assertEquals(before, seats(w, event))
        assertEquals(ids.toSet(), w.intake.read(event).roster().map { it.personId }.toSet())
        // Attendance and publication keep protecting the roster and survive.
        val sam = ids.first { id -> w.intake.read(event).people().first { it.personId == id }.displayName == "Sam" }
        w.attendance.mark(event, "owner", MarkRequest("S1", sam, "PRESENT"))
        w.publication.publish(event, "owner")
        assertFailsWith<IntakeError> { importAll(w, event, data = changed, revision = 1) }
        doc = document(mongo, event)
        assertEquals(1L, doc.getLong("revision"))
        assertEquals(1, doc.getList("attendance", Document::class.java).size)
        assertTrue(doc.get("publication") != null)
        assertEquals(before, seats(w, event))
    }

    @Test fun mongoEventsAreIsolatedAndPlannerNeedsAnImportedEvent() = withMongo { mongo ->
        val w = mongoWiring(mongo)
        importAll(w, "A")
        val missing = assertFailsWith<IntakeError> { w.planner.generate("B", "owner", GenerateRequest()) }
        assertEquals("NO_PLAN", missing.code)
        w.planner.generate("A", "owner", GenerateRequest())
        assertTrue(w.plans.read("B").assignments.isEmpty())
        assertEquals(403, assertFailsWith<IntakeError> { w.planner.view("A", "intruder") }.status)
        // Same files in another event: separate identities, separate plan.
        importAll(w, "B")
        assertTrue(w.intake.read("A").roster().map { it.personId }.toSet()
            .intersect(w.intake.read("B").roster().map { it.personId }.toSet()).isEmpty())
        assertTrue(w.plans.read("B").assignments.isEmpty())
    }

    @Test fun mongoManualSkipAndAutoExclusionFlagsAreSeenByThePlanner() = withMongo { mongo ->
        val w = mongoWiring(mongo)
        val first = w.importer.preview("E", "owner", volunteers, shifts)
        val rae = first.people.first { it.displayName == "Rae" }.personId
        w.importer.commit("E", "owner", CommitRequest(first.previewId, 0, listOf(Correction(rae, skip = true))))
        w.planner.generate("E", "owner", GenerateRequest())
        assertTrue(seats(w, "E").none { it.second == rae })
        assertEquals(setOf(rae), w.intake.read("E").manualSkips)
    }
}
