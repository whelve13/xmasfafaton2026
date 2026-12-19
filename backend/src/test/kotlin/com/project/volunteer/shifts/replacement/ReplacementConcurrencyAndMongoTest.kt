package com.project.volunteer.shifts.replacement

import com.mongodb.client.MongoClients
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.MongoIntakeStore
import com.project.volunteer.shifts.planner.Account
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.AttendanceService
import com.project.volunteer.shifts.planner.Coordinator
import com.project.volunteer.shifts.planner.MarkRequest
import com.project.volunteer.shifts.planner.MongoPlanStore
import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanService
import com.project.volunteer.shifts.planner.PlanState
import com.project.volunteer.shifts.planner.PublicationService
import com.project.volunteer.shifts.planner.SeatRequest
import com.project.volunteer.shifts.planner.Status
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.springframework.data.mongodb.core.MongoTemplate

class ReplacementConcurrencyAndMongoTest {
    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-19T09:30:00Z"), ZoneOffset.UTC)

    private data class MongoEnv(
        val template: MongoTemplate,
        val intake: IntakeStore,
        val planStore: MongoPlanStore,
        val kit: PlanKit,
        val access: PlanAccess,
        val plans: PlanService,
        val attendance: AttendanceService,
        val publication: PublicationService,
        val service: ReplacementService,
        val h: ReplacementHarness
    )

    private fun withMongo(block: (MongoEnv) -> Unit) {
        val uri = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ion.test.uri not provided")
        MongoClients.create(uri).use { client ->
            val dbName = "ion_repl_" + UUID.randomUUID().toString().take(8)
            val template = MongoTemplate(client, dbName)
            try {
                val h = ReplacementHarness()
                val intake = object : IntakeStore {
                    val real = MongoIntakeStore(
                        template,
                        org.mockito.Mockito.mock(com.project.volunteer.event.repository.EventRepository::class.java),
                        org.mockito.Mockito.mock(com.project.volunteer.users.repository.UserRepository::class.java)
                    )
                    override fun requireOrganizer(event: String, actor: String) =
                        h.intake.requireOrganizer(event, actor)
                    override fun read(event: String) = real.read(event)
                    override fun save(event: String, expected: Long, next: IntakeSnapshot) =
                        real.save(event, expected, next)
                }
                val planStore = MongoPlanStore(template)
                val accounts = FakeAccountsMap(mapOf("coord@example.invalid" to Account("coord", "Cleo")))
                val kit = PlanKit(intake, planStore)
                val access = PlanAccess(intake, planStore, accounts, kit)
                val plans = PlanService(kit, access)
                val attendance = AttendanceService(kit, access, planStore, { "Demo Event" }, clock)
                val publication = PublicationService(kit, access, planStore, { "Demo Event" }, clock)
                val service = ReplacementService(kit, access, clock)

                intake.save(h.eventId, 0, h.defaultSnapshot)
                val initial = PlanState(
                    version = 0,
                    assignments = listOf(
                        Assignment("S1", h.ana.personId),
                        Assignment("S1", h.maria.personId),
                        Assignment("S1", h.alex.personId)
                    ),
                    attendance = listOf(
                        markOf("S1", h.ana.personId, Status.PRESENT),
                        markOf("S1", h.maria.personId, Status.PRESENT),
                        markOf("S1", h.alex.personId, Status.ABSENT)
                    ),
                    coordinators = listOf(Coordinator("coord", listOf("S1")))
                )
                planStore.save(h.eventId, 0, 1L, initial)
                block(MongoEnv(template, intake, planStore, kit, access, plans, attendance, publication, service, h))
            } finally {
                client.getDatabase(dbName).drop()
            }
        }
    }

    @Test fun mongoPersistsReplacementAndMissingFieldReadsAsEmpty() = withMongo { env ->
        val rawBefore = env.template.getCollection("shiftEvents")
            .find(Document("_id", env.h.eventId)).first()!!
        rawBefore.remove("replacements")
        env.template.getCollection("shiftEvents").replaceOne(Document("_id", env.h.eventId), rawBefore)
        assertTrue(env.planStore.read(env.h.eventId).replacements.isEmpty())

        val ver = env.planStore.read(env.h.eventId).version
        val first = env.service.confirmReplacement(
            env.h.eventId, "S1", "owner",
            ConfirmReplacementBody(env.h.alex.personId, env.h.candPref.personId, ver, 1L)
        )
        assertTrue(first.created)
        val rawAfter = env.template.getCollection("shiftEvents")
            .find(Document("_id", env.h.eventId)).first()!!
        val storedList = rawAfter.getList("replacements", Document::class.java)
        assertEquals(1, storedList.size)
        assertEquals(env.h.candPref.personId, storedList[0].getString("replacementPersonId"))
        assertEquals(env.h.alex.personId, storedList[0].getString("replacedPersonId"))

        // Idempotent confirm on real MongoDB does not bump planVersion or duplicate
        val afterVer = env.planStore.read(env.h.eventId).version
        val retry = env.service.confirmReplacement(
            env.h.eventId, "S1", "owner",
            ConfirmReplacementBody(env.h.alex.personId, env.h.candPref.personId, afterVer, 1L)
        )
        assertFalse(retry.created)
        assertEquals(afterVer, env.planStore.read(env.h.eventId).version)
        assertEquals(1, env.planStore.read(env.h.eventId).replacements.size)
    }

    @Test fun concurrentMongoConfirmationsForLastSlotAllowExactlyOneWinner() = withMongo { env ->
        val ver = env.planStore.read(env.h.eventId).version
        val pool = Executors.newFixedThreadPool(2)
        try {
            val start = CountDownLatch(1)
            val tasks = listOf(env.h.candPref.personId, env.h.candLight.personId).map { cid ->
                Callable {
                    start.await()
                    runCatching {
                        env.service.confirmReplacement(
                            env.h.eventId, "S1", "owner",
                            ConfirmReplacementBody(env.h.alex.personId, cid, ver, 1L)
                        )
                    }
                }
            }
            val futures = tasks.map { pool.submit(it) }
            start.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, results.count { it.isSuccess })
            assertEquals(1, results.count { it.isFailure })
            val failure = results.first { it.isFailure }.exceptionOrNull() as IntakeError
            assertEquals(409, failure.status)
            assertEquals(1, env.planStore.read(env.h.eventId).replacements.size)
            val cov = env.service.liveCoverage(env.h.eventId, "S1", "owner")
            assertEquals(3, cov.expectedEffectiveStaffing)
            assertTrue(cov.expectedEffectiveStaffing <= cov.maxAllowed)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun importDuringConfirmRejectsStaleWriteAndBlocksRemovedVolunteer() = withMongo { env ->
        val ver = env.planStore.read(env.h.eventId).version
        val loaded = CountDownLatch(1)
        val imported = CountDownLatch(1)
        val interceptingIntake = object : IntakeStore by env.intake {
            private var paused = false
            override fun read(event: String): IntakeSnapshot {
                val snap = env.intake.read(event)
                if (!paused && Thread.currentThread().name.startsWith("confirm-worker")) {
                    paused = true
                    loaded.countDown()
                    imported.await(5, TimeUnit.SECONDS)
                }
                return snap
            }
        }
        val raceKit = PlanKit(interceptingIntake, env.planStore)
        val raceAccess = PlanAccess(interceptingIntake, env.planStore, FakeAccountsMap(emptyMap()), raceKit)
        val raceService = ReplacementService(raceKit, raceAccess, clock)

        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "confirm-worker") }
        try {
            val future = executor.submit(Callable {
                runCatching {
                    raceService.confirmReplacement(
                        env.h.eventId, "S1", "owner",
                        ConfirmReplacementBody(env.h.alex.personId, env.h.candPref.personId, ver, 1L)
                    )
                }
            })
            assertTrue(loaded.await(5, TimeUnit.SECONDS))
            // Advance intake revision and remove candPref directly in shiftEvents (simulating concurrent reimport)
            val docs = env.template.getCollection("shiftEvents")
            val match = Document("_id", env.h.eventId)
            val doc = docs.find(match).first()!!
            val filteredPeople = doc.getList("people", Document::class.java)
                .filter { it.getString("personId") != env.h.candPref.personId }
            docs.updateOne(
                match,
                Document("\$set", Document("revision", 2L).append("people", filteredPeople))
            )
            imported.countDown()

            val outcome = future.get(5, TimeUnit.SECONDS)
            assertTrue(outcome.isFailure)
            val err = outcome.exceptionOrNull() as IntakeError
            assertEquals(409, err.status)
            assertTrue(err.code in setOf("STALE_REVISION", "NOT_ELIGIBLE"))
            assertEquals(0, env.planStore.read(env.h.eventId).replacements.size)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun plannerCannotDoubleBookActiveReplacementAndHoursAndPublicationIncludeIt() = withMongo { env ->
        val ver = env.planStore.read(env.h.eventId).version
        env.service.confirmReplacement(
            env.h.eventId, "S1", "owner",
            ConfirmReplacementBody(env.h.alex.personId, env.h.candPref.personId, ver, 1L)
        )

        // Planner cannot assign active replacement onto overlapping shift S3
        val clash = assertFailsWith<IntakeError> {
            env.plans.assign(env.h.eventId, "owner", SeatRequest("S3", env.h.candPref.personId))
        }
        assertEquals(409, clash.status)
        assertEquals("OVERLAP", clash.code)

        // Roster includes confirmed replacement awaiting check-in (PENDING, 0 min)
        val rosterBefore = env.attendance.shiftRoster(env.h.eventId, "coord", "S1")
        assertEquals(4, rosterBefore.rows.size)
        val replRowBefore = rosterBefore.rows.first { it.personId == env.h.candPref.personId }
        assertEquals("PENDING", replRowBefore.status)
        assertEquals(0, replRowBefore.minutes)
        assertEquals(360, env.attendance.hours(env.h.eventId, "owner").totalMinutes)

        // Publish before check-in, then check in replacement LATE 09:30 -> 150 min
        val pub = env.publication.publish(env.h.eventId, "owner")
        val publicId = pub.publicId ?: error("Expected publicId")
        assertEquals(360, env.publication.schedule(publicId).totals.workedMinutes)

        env.attendance.mark(
            env.h.eventId, "coord",
            MarkRequest("S1", env.h.candPref.personId, "LATE", arrival = "09:30", departure = "12:00")
        )
        assertEquals(510, env.attendance.hours(env.h.eventId, "owner").totalMinutes)
        assertEquals(510, env.publication.schedule(publicId).totals.workedMinutes)
        val covAfter = env.service.liveCoverage(env.h.eventId, "S1", "owner")
        assertEquals(3, covAfter.actualAttendanceCount)
        assertEquals(0, covAfter.replacementsAwaitingCheckIn)
        assertEquals(100, covAfter.actualCoveragePercent)

        // Original ABSENT volunteer stays at 0 minutes and cannot overflow max capacity
        val hoursAfter = env.attendance.hours(env.h.eventId, "owner")
        assertEquals(0, hoursAfter.people.first { it.personId == env.h.alex.personId }.minutes)
        val overflow = assertFailsWith<IntakeError> {
            env.attendance.mark(env.h.eventId, "coord", MarkRequest("S1", env.h.alex.personId, "PRESENT"))
        }
        assertEquals(409, overflow.status)
        assertEquals("CAPACITY_EXCEEDED_WITH_REPLACEMENT", overflow.code)
    }
}
