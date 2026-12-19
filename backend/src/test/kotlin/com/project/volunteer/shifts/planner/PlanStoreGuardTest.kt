package com.project.volunteer.shifts.planner

import com.mongodb.client.MongoClients
import com.project.volunteer.shifts.intake.IntakeError
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.springframework.data.mongodb.core.MongoTemplate

private const val EVENT = "G1"

/** The plan store refuses a save when either the plan version or the intake revision is not the expected one. */
class PlanStoreGuardTest {
    private val seat = Assignment("S1", "p1", Source.AUTO)

    private fun mongo(block: (MongoTemplate, MongoPlanStore) -> Unit) {
        val uri = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ion.test.uri not provided")
        MongoClients.create(uri).use { client ->
            val name = "ion_store_" + UUID.randomUUID().toString().take(8)
            val template = MongoTemplate(client, name)
            try {
                template.getCollection("shiftEvents").insertOne(
                    Document("_id", EVENT).append("eventId", EVENT).append("revision", 3L)
                )
                block(template, MongoPlanStore(template))
            } finally {
                client.getDatabase(name).drop()
            }
        }
    }

    private fun assignments(template: MongoTemplate) = template.getCollection("shiftEvents")
        .find(Document("_id", EVENT)).first()!!.getList("assignments", Document::class.java).orEmpty()

    @Test fun mongoRefusesAStaleIntakeRevisionAndKeepsTheDocument() = mongo { template, store ->
        val error = assertFailsWith<IntakeError> { store.save(EVENT, 0, 2, PlanState(assignments = listOf(seat))) }
        assertEquals("STALE_REVISION", error.code)
        assertEquals(409, error.status)
        assertEquals(0, assignments(template).size)
    }

    @Test fun mongoAcceptsTheCurrentRevisionAndCountersStayIndependent() = mongo { template, store ->
        store.save(EVENT, 0, 3, PlanState(assignments = listOf(seat)))
        assertEquals(1, store.read(EVENT).version)
        assertEquals(1, assignments(template).size)
        val doc = template.getCollection("shiftEvents").find(Document("_id", EVENT)).first()!!
        assertEquals(3L, doc.getLong("revision"))
        assertEquals(1L, doc.getLong("planVersion"))
        val error = assertFailsWith<IntakeError> { store.save(EVENT, 0, 3, PlanState()) }
        assertEquals("STALE_REVISION", error.code)
    }

    @Test fun mongoRefusesAnEventWithoutImportedData() = mongo { _, store ->
        assertFailsWith<IntakeError> { store.save("missing", 0, 0, PlanState(assignments = listOf(seat))) }
    }

    @Test fun memoryStoreRefusesAStaleRevisionWhenItCanSeeTheIntake() {
        var revision = 1L
        val store = MemoryPlanStore { revision }
        revision = 2
        val error = assertFailsWith<IntakeError> { store.save(EVENT, 0, 1, PlanState(assignments = listOf(seat))) }
        assertEquals("STALE_REVISION", error.code)
        assertEquals(0, store.read(EVENT).assignments.size)
        store.save(EVENT, 0, 2, PlanState(assignments = listOf(seat)))
        assertEquals(1, store.read(EVENT).version)
    }

    @Test fun memoryStoreWithoutIntakeKeepsWorkingOnTheVersionAlone() {
        val store = MemoryPlanStore()
        store.save(EVENT, 0, 7, PlanState(assignments = listOf(seat)))
        assertFailsWith<IntakeError> { store.save(EVENT, 0, 7, PlanState()) }
    }
}
