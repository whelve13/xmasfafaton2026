package com.project.volunteer.shifts.intake

import com.mongodb.client.MongoClients
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.repository.UserRepository
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.mockito.Mockito
import org.springframework.data.mongodb.core.MongoTemplate

/**
 * Runs only against a disposable loopback MongoDB, supplied as -Dion.test.uri or ION_TEST_URI.
 * Uses its own database and drops it afterwards.
 */
class MongoIntegrationTest {
    private val root = Path.of("../fixtures")
    private val shifts = Files.readAllBytes(root.resolve("intake/demo.csv"))
    private val signup = Files.readAllBytes(root.resolve("signup.csv"))

    private fun uri() = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()

    private fun withStore(block: (MongoTemplate, MongoIntakeStore) -> Unit) {
        val uri = uri()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ion.test.uri not provided")
        MongoClients.create(uri).use { client ->
            val name = "ion_reliability_" + UUID.randomUUID().toString().take(8)
            try {
                val mongo = MongoTemplate(client, name)
                val store = MongoIntakeStore(mongo, Mockito.mock(EventRepository::class.java),
                    Mockito.mock(UserRepository::class.java))
                block(mongo, store)
            } finally { client.getDatabase(name).drop() }
        }
    }

    private fun serviceFor(store: MongoIntakeStore) = ImportService(object : IntakeStore by store {
        override fun requireOrganizer(event: String, actor: String) = Unit
    })

    private fun find(mongo: MongoTemplate, event: String): Document? =
        mongo.getCollection("shiftEvents").find(Document("_id", event)).first()
    private fun doc(mongo: MongoTemplate, event: String): Document = find(mongo, event)!!

    @Test fun previewCancelAndFailedValidationWriteNothing() = withStore { mongo, store ->
        val service = serviceFor(store)
        val event = "e1"
        val preview = service.preview(event, "owner", signup, shifts)
        service.preview(event, "owner", signup, shifts)
        assertNull(find(mongo, event))
        val bad = Correction(preview.people[0].personId, email = "broken")
        assertFailsWith<IntakeError> {
            service.commit(event, "owner", CommitRequest(preview.previewId, 0, listOf(bad)))
        }
        assertNull(find(mongo, event))
        service.commit(event, "owner", CommitRequest(preview.previewId, 0))
        assertEquals(1L, doc(mongo, event).getLong("revision"))
    }

    @Test fun otherModulesSectionsBlockImportsAndSurviveLegitimateWrites() = withStore { mongo, store ->
        val service = serviceFor(store)
        val event = "e2"
        val first = service.preview(event, "owner", signup, shifts)
        service.commit(event, "owner", CommitRequest(first.previewId, 0))
        val docs = mongo.getCollection("shiftEvents")
        // Unrelated fields owned by others are kept when intake writes with empty guarded sections.
        docs.updateOne(Document("_id", event), Document("\$set", Document("plan", Document("note", "kept"))
            .append("assignments", emptyList<Any>())))
        val bigger = shifts.toString(Charsets.UTF_8).replace("Hală,2,2", "Hală,2,5").toByteArray()
        val again = service.preview(event, "owner", signup, bigger)
        service.commit(event, "owner", CommitRequest(again.previewId, 1))
        assertEquals(2L, doc(mongo, event).getLong("revision"))
        assertEquals("kept", doc(mongo, event).get("plan", Document::class.java).getString("note"))

        val sections = listOf("assignments" to listOf("A-1"), "marks" to listOf("m"), "attendance" to Document("a", 1),
            "publication" to Document("slug", "x"), "published" to true)
        for ((key, value) in sections) {
            docs.updateOne(Document("_id", event), Document("\$set", Document(key, value)))
            val before = doc(mongo, event)
            val next = service.preview(event, "owner", signup, shifts.toString(Charsets.UTF_8)
                .replace("Hală,2,5", "Hală,2,4").replace("Hală,2,2", "Hală,2,4").toByteArray())
            val error = assertFailsWith<IntakeError> {
                service.commit(event, "owner", CommitRequest(next.previewId, next.revision))
            }
            assertEquals(409, error.status, key)
            assertEquals(before, doc(mongo, event), key)
            docs.updateOne(Document("_id", event), Document("\$unset", Document(key, "")))
        }
    }

    @Test fun competingWritesAllowExactlyOneWinnerAndEventsStayIsolated() = withStore { mongo, store ->
        val service = serviceFor(store)
        val cy = "name,email,availability\nCy,cy@example.test,Saturday 09:00-10:00".toByteArray()
        val volunteers = listOf(signup, cy)
        val previews = (0 until 6).map { service.preview("e3", "owner", volunteers[it % 2], shifts) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(6)
        try {
            val codes = previews.map { p ->
                pool.submit<Int> {
                    start.await()
                    try { service.commit("e3", "owner", CommitRequest(p.previewId, 0)); 200 }
                    catch (e: IntakeError) { e.status }
                }
            }.also { start.countDown() }.map { it.get() }
            assertEquals(1, codes.count { it == 200 }, codes.toString())
            assertTrue(codes.all { it == 200 || it == 409 }, codes.toString())
        } finally { pool.shutdownNow() }
        assertEquals(1L, doc(mongo, "e3").getLong("revision"))
        val saved = store.read("e3").records.map { it.displayName }.toSet()
        val demo = setOf("Alex", "Sam", "Rae", "Kim", "No contact, Pat")
        assertTrue(saved == demo || saved == setOf("Cy"), saved.toString())
        // A different event never sees e3's people.
        assertEquals(IntakeSnapshot(), store.read("e4"))
        assertNull(find(mongo, "e4"))
    }

    @Test fun reorderedReuploadKeepsManualCorrectionsInMongo() = withStore { _, store ->
        val service = serviceFor(store)
        val first = service.preview("e5", "owner", signup, shifts)
        val sam = first.people.first { it.displayName == "Sam" }.personId
        service.commit("e5", "owner", CommitRequest(first.previewId, 0,
            listOf(Correction(sam, displayName = "Sam Fixed"))))
        val lines = String(signup, Charsets.UTF_8).trim().lines()
        val reversed = (listOf(lines.first()) + lines.drop(1).reversed()).joinToString("\n").toByteArray()
        val again = service.preview("e5", "owner", reversed, shifts)
        assertEquals("Sam Fixed", again.people.first { it.personId == sam }.displayName)
        val result = service.commit("e5", "owner", CommitRequest(again.previewId, 1))
        assertEquals(0, result.added)
        assertEquals("Sam Fixed", store.read("e5").records.first { it.personId == sam }.displayName)
    }

    @Test fun manualFlagsPersistAndLegacyRecordsAreDerived() = withStore { mongo, store ->
        val service = serviceFor(store)
        val first = service.preview("e6", "owner", signup, shifts)
        val sam = first.people.first { it.displayName == "Sam" }.personId
        val rae = first.people.first { it.displayName == "Rae" }.personId
        service.commit("e6", "owner", CommitRequest(first.previewId, 0, listOf(
            Correction(sam, skip = true), Correction(rae, windows = listOf(Window("SAT", "10:00", "11:00"))))))
        val saved = store.read("e6")
        assertEquals(setOf(sam), saved.manualSkips)
        assertEquals(setOf(rae), saved.manualWindows)
        // A record written before the flags existed: skip of a complete person is manual, edited windows are detected.
        mongo.getCollection("shiftEvents").updateOne(Document("_id", "e6"), Document("\$unset",
            Document("people.\$[].manualWindows", "").append("people.\$[].manualSkip", "")))
        val legacy = store.read("e6")
        assertEquals(setOf(sam), legacy.manualSkips)
        assertEquals(setOf(rae), legacy.manualWindows)
    }
}
