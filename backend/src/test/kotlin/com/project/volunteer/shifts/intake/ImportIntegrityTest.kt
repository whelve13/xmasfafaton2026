package com.project.volunteer.shifts.intake

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ImportIntegrityTest {
    private class Store : IntakeStore {
        private var state = IntakeSnapshot()
        var writes = 0
        override fun requireOrganizer(event: String, actor: String) {
            if (actor !in setOf("owner", "second") || event !in setOf("e", "other"))
                throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
        @Synchronized override fun read(event: String) = state
        @Synchronized override fun save(event: String, expected: Long, next: IntakeSnapshot) {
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

    private val shifts = """ID,Zi,Început,Sfârșit,Post,Minim,Maxim
        |A,Sâmbătă,08:00,20:00,Info,0,2""".trimMargin().toByteArray()
    private val signup = ("name,email,availability\nAna,ana@example.test,sat 8-12\n" +
        "Bob,bob@example.test,sat 8-12").toByteArray()
    private val other = "name,email,availability\nCy,cy@example.test,sat 10-14".toByteArray()

    private fun status(block: () -> Unit) = assertFailsWith<IntakeError>(block = block).status

    @Test fun previewAndCancelledPreviewPersistNothing() {
        val store = Store()
        val service = ImportService(store)
        service.preview("e", "owner", signup, shifts)
        service.preview("e", "owner", other, shifts)
        assertEquals(0, store.writes)
        assertEquals(IntakeSnapshot(), store.read("e"))
        // A cancelled preview can never be committed by accident later: only the chosen one is.
        val chosen = service.preview("e", "owner", signup, shifts)
        service.commit("e", "owner", CommitRequest(chosen.previewId, 0))
        assertEquals(setOf("Ana", "Bob"), store.read("e").people().map { it.displayName }.toSet())
    }

    @Test fun previewsAreBoundToOrganizerEventAndExpiry() {
        val store = Store()
        val clock = TestClock()
        val service = ImportService(store, clock)
        val preview = service.preview("e", "owner", signup, shifts)
        val request = CommitRequest(preview.previewId, 0)
        assertEquals(409, status { service.commit("e", "second", request) })
        assertEquals(409, status { service.commit("other", "owner", request) })
        assertEquals(409, status { service.commit("e", "owner", request.copy(previewId = "unknown")) })
        assertEquals(403, status { service.commit("e", "intruder", request) })
        assertEquals(0, store.writes)
        clock.now = Instant.ofEpochMilli(900_000)
        assertEquals("EXPIRED", assertFailsWith<IntakeError> { service.commit("e", "owner", request) }.code)
        assertEquals(0, store.writes)
        clock.now = Instant.ofEpochMilli(899_999)
        val fresh = service.preview("e", "owner", signup, shifts)
        clock.now = Instant.ofEpochMilli(1_799_998)
        service.commit("e", "owner", CommitRequest(fresh.previewId, 0))
        assertEquals(1, store.writes)
    }

    @Test fun staleRevisionReturnsConflictWithCurrentRevision() {
        val store = Store()
        val service = ImportService(store)
        val first = service.preview("e", "owner", signup, shifts)
        val second = service.preview("e", "owner", other, shifts)
        service.commit("e", "owner", CommitRequest(first.previewId, 0))
        val error = assertFailsWith<IntakeError> { service.commit("e", "owner", CommitRequest(second.previewId, 0)) }
        assertEquals(409, error.status)
        assertEquals("STALE_REVISION", error.code)
        assertEquals(1L, error.revision)
        // The client may not claim a different revision than the one the preview was built on.
        val third = service.preview("e", "owner", other, shifts)
        assertEquals(409, status { service.commit("e", "owner", CommitRequest(third.previewId, 0)) })
        assertEquals(setOf("Ana", "Bob"), store.read("e").people().map { it.displayName }.toSet())
    }

    @Test fun competingImportsNeverMixOrOverwrite() {
        val store = Store()
        val service = ImportService(store)
        val files = listOf(signup, other)
        val previews = (0 until 8).map { service.preview("e", "owner", files[it % 2], shifts) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = previews.map { p ->
                pool.submit<Int> {
                    start.await()
                    try {
                        service.commit("e", "owner", CommitRequest(p.previewId, 0)); 200
                    } catch (e: IntakeError) { e.status }
                }
            }
            start.countDown()
            val codes = results.map { it.get() }
            assertEquals(1, codes.count { it == 200 }, codes.toString())
            assertEquals(7, codes.count { it == 409 }, codes.toString())
        } finally { pool.shutdownNow() }
        assertEquals(1, store.writes)
        val names = store.read("e").people().map { it.displayName }.toSet()
        assertTrue(names == setOf("Ana", "Bob") || names == setOf("Cy"), names.toString())
    }

    @Test fun failedValidationLeavesNoPartialWrites() {
        val store = Store()
        val service = ImportService(store)
        val preview = service.preview("e", "owner", signup, shifts)
        val ids = preview.people.map { it.personId }
        val good = Correction(ids[0], displayName = "Fixed")
        val bad = Correction(ids[1], email = "broken")
        fun rejected(edits: List<Correction>) = assertFailsWith<IntakeError> {
            service.commit("e", "owner", CommitRequest(preview.previewId, 0, edits))
        }
        rejected(listOf(good, bad))
        rejected(listOf(good, good))
        rejected(listOf(good.copy(email = preview.people[1].email)))
        rejected(ids.map { Correction(it, skip = true) })
        assertEquals(0, store.writes)
        assertEquals(IntakeSnapshot(), store.read("e"))
        service.commit("e", "owner", CommitRequest(preview.previewId, 0, listOf(good)))
        assertEquals(1, store.writes)
    }

    @Test fun errorsNeverEchoPersonalData() {
        val store = Store()
        val service = ImportService(store)
        val preview = service.preview("e", "owner", signup, shifts)
        val broken = Correction(preview.people[0].personId, email = "ana@broken")
        val errors = listOf(
            assertFailsWith<IntakeError> {
                service.commit("e", "owner", CommitRequest(preview.previewId, 0, listOf(broken)))
            },
            assertFailsWith<IntakeError> { service.commit("e", "second", CommitRequest(preview.previewId, 0)) },
            assertFailsWith<IntakeError> { service.commit("e", "owner", CommitRequest(preview.previewId, 9)) }
        )
        for (e in errors) for (needle in listOf("ana", "bob", "example.test"))
            assertTrue(!e.message.contains(needle), e.message)
    }
}
