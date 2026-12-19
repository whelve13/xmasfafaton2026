package com.project.volunteer.shifts.notify

import com.mongodb.client.MongoClients
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.springframework.data.mongodb.core.MongoTemplate

class ReminderLogTest {
    private class MutableClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    }

    private fun verifyClaims(log: ReminderLog, clock: MutableClock) {
        val failed = assertNotNull(log.claim("failed"))
        assertNull(log.claim("failed"))
        log.release(failed)
        val retried = assertNotNull(log.claim("failed"))
        log.release(failed)
        assertNull(log.claim("failed"))
        log.complete(retried)
        assertNull(log.claim("failed"))

        val abandoned = assertNotNull(log.claim("abandoned"))
        clock.now = clock.now.plus(Duration.ofHours(2))
        val recovered = assertNotNull(log.claim("abandoned"))
        log.complete(abandoned)
        log.release(abandoned)
        assertNull(log.claim("abandoned"))
        log.release(recovered)
        assertNotNull(log.claim("abandoned"))
        assertNull(log.claim("failed"))
    }

    @Test fun memoryClaimsTrackSuccessFailureAndExpiredLeases() {
        val clock = MutableClock(Instant.parse("2026-12-19T05:00:00Z"))
        verifyClaims(MemoryReminderLog(clock), clock)
    }

    @Test fun mongoClaimsTrackSuccessFailureAndExpiredLeasesAndRespectLegacyRecords() {
        val uri = System.getenv("ION_TEST_URI").orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ION_TEST_URI not provided")
        MongoClients.create(uri).use { client ->
            val name = "notification_test_" + UUID.randomUUID().toString().take(8)
            try {
                val clock = MutableClock(Instant.parse("2026-12-19T05:00:00Z"))
                val mongo = MongoTemplate(client, name)
                mongo.getCollection("shiftReminders").insertOne(Document("_id", "legacy").append("sentAt", 1L))
                val log = MongoReminderLog(mongo, clock)
                assertNull(log.claim("legacy"))
                verifyClaims(log, clock)
                val second = MongoReminderLog(mongo, clock)
                assertNull(second.claim("failed"))
                assertNull(second.claim("abandoned"))
            } finally {
                client.getDatabase(name).drop()
            }
        }
    }
}
