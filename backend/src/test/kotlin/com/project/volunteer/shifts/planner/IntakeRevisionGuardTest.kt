package com.project.volunteer.shifts.planner

import com.mongodb.client.MongoClients
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.shifts.intake.Correction
import com.project.volunteer.shifts.intake.CommitRequest
import com.project.volunteer.shifts.intake.ImportResult
import com.project.volunteer.shifts.intake.ImportService
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.MongoIntakeStore
import com.project.volunteer.users.repository.UserRepository
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bson.Document
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.mockito.Mockito
import org.springframework.data.mongodb.core.MongoTemplate

private const val WAIT_SECONDS = 20L
private const val OWNER = "o"

/**
 * An import may commit while the planner is between "read the intake data" and "save the plan".
 * Latches park a planner request right after it read the intake snapshot, so the interleaving is exact.
 * Every check reads the persisted MongoDB document, not just the API view. Needs ION_TEST_URI.
 */
class IntakeRevisionGuardTest {
    private val root = java.nio.file.Path.of("../fixtures")
    private val signup = String(Files.readAllBytes(root.resolve("signup.csv")))
    private val demo = String(Files.readAllBytes(root.resolve("intake/demo.csv")))

    // Rae removed, Sam moved to 10:00-12:00 so S1 (09:00-10:00) no longer fits him.
    private val changed = signup.lines().filterNot { it.startsWith("Rae,") }.joinToString("\n")
        .replace("Saturday 09:00-10:00", "Saturday 10:00-12:00")

    private class Rig(val mongo: MongoTemplate, parties: Int = 1) {
        private val arrived = CountDownLatch(parties)
        private val release = CountDownLatch(1)
        private val parkNext = ThreadLocal<Boolean>()
        private val pool = Executors.newCachedThreadPool()
        private val base = MongoIntakeStore(mongo, Mockito.mock(EventRepository::class.java),
            Mockito.mock(UserRepository::class.java))
        private val open = object : IntakeStore by base {
            override fun requireOrganizer(event: String, actor: String) = Unit
        }

        // The planner reads through this wrapper; a parked request keeps the snapshot it already read.
        val intake = object : IntakeStore by open {
            override fun read(event: String): IntakeSnapshot {
                val snapshot = open.read(event)
                if (parkNext.get() == true) {
                    parkNext.set(false)
                    arrived.countDown()
                    check(release.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "not released" }
                }
                return snapshot
            }
        }
        val store = MongoPlanStore(mongo)
        val kit = PlanKit(intake, store)
        private val access = PlanAccess(intake, store, object : Accounts {
            override fun byEmail(email: String): Account? = null
            override fun byId(id: String): Account? = null
        }, kit, { _, _ -> null })
        val plans = PlanService(kit, access)
        val publication = PublicationService(kit, access, store, { "T" })
        private val importer = ImportService(open)

        fun import(event: String, volunteers: String, shifts: String, revision: Long,
            skipRae: Boolean = false): ImportResult {
            val preview = importer.preview(event, OWNER, volunteers.toByteArray(), shifts.toByteArray())
            val skips = if (skipRae) {
                listOf(Correction(preview.people.first { it.displayName == "Rae" }.personId, skip = true))
            } else emptyList()
            return importer.commit(event, OWNER, CommitRequest(preview.previewId, revision, skips))
        }

        fun parked(block: () -> Unit): java.util.concurrent.Future<Result<Unit>> = pool.submit<Result<Unit>> {
            parkNext.set(true)
            runCatching(block)
        }

        fun waitUntilParked() = assertTrue(arrived.await(WAIT_SECONDS, TimeUnit.SECONDS), "planner never parked")
        fun letGo() = release.countDown()
        fun outcome(f: java.util.concurrent.Future<Result<Unit>>) = f.get(WAIT_SECONDS, TimeUnit.SECONDS)
        fun close() = pool.shutdownNow()

        fun doc(event: String) = mongo.getCollection("shiftEvents").find(Document("_id", event)).first()!!
        fun saved(event: String) = doc(event).getList("assignments", Document::class.java).orEmpty()
            .map { it.getString("shiftId") to it.getString("personId") }

        // Persisted seats that are orphaned, unavailable, overlapping or over capacity for the CURRENT intake data.
        fun problems(event: String): List<String> {
            val plan = kit.load(event)
            val raw = saved(event)
            val orphans = raw.filter { (s, p) -> s !in plan.shifts || p !in plan.people }.map { "orphan $it" }
            val illegal = plan.assignments.filter {
                plan.refusalFor(plan.assignments - it, it.shiftId, it.personId) != null
            }.map { "illegal ${it.shiftId}" }
            return orphans + illegal
        }
    }

    private fun rig(parties: Int = 1, block: (Rig) -> Unit) {
        val uri = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"), "ion.test.uri not provided")
        MongoClients.create(uri).use { client ->
            val name = "ion_guard_" + UUID.randomUUID().toString().take(8)
            val r = Rig(MongoTemplate(client, name), parties)
            try { block(r) } finally {
                r.letGo()
                r.close()
                client.getDatabase(name).drop()
            }
        }
    }

    private fun id(r: Rig, event: String, name: String) =
        r.intake.read(event).people().first { it.displayName == name }.personId

    @Test fun importDuringGenerateIsRecomputedOnFreshData() = rig { r ->
        r.import("E", signup, demo, 0)
        val run = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        r.import("E", changed, demo, 1)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess, "generate should retry on fresh data: ${r.outcome(run)}")
        assertEquals(emptyList(), r.problems("E"))
        assertEquals(2L, r.doc("E").getLong("revision"))
        // Sam no longer fits S1 and Rae is gone, so only Alex remains and S2 is short.
        assertEquals(listOf("S2" to id(r, "E", "Alex")), r.saved("E"))
    }

    @Test fun importDuringManualAssignRefusesTheNowIllegalSeat() = rig { r ->
        r.import("E", signup, demo, 0)
        val sam = id(r, "E", "Sam")
        val run = r.parked { r.plans.assign("E", OWNER, SeatRequest("S1", sam)) }
        r.waitUntilParked()
        r.import("E", changed, demo, 1)
        r.letGo()
        val error = r.outcome(run).exceptionOrNull() as? IntakeError
        assertEquals("NOT_AVAILABLE", error?.code, "expected a refusal, got ${r.outcome(run)}")
        assertEquals(409, error?.status)
        assertEquals(emptyList(), r.saved("E"))
    }

    @Test fun capacityReductionDuringGenerateIsRespected() = rig { r ->
        r.import("E", signup, demo, 0)
        val run = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        r.import("E", signup, demo.replace("Hală,2,2", "Hală,1,1"), 1)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess, "${r.outcome(run)}")
        assertEquals(1, r.saved("E").count { it.first == "S2" })
        assertEquals(emptyList(), r.problems("E"))
    }

    @Test fun twoSimultaneousGenerationsLeaveOneValidPlan() = rig(2) { r ->
        r.import("E", signup, demo, 0)
        val a = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        val b = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        r.letGo()
        assertTrue(r.outcome(a).isSuccess && r.outcome(b).isSuccess, "${r.outcome(a)} ${r.outcome(b)}")
        assertEquals(3, r.saved("E").size)
        assertEquals(3, r.saved("E").toSet().size)
        assertEquals(emptyList(), r.problems("E"))
        assertEquals(1L, r.doc("E").getLong("planVersion"))
    }

    @Test fun unchangedImportDoesNotDisturbAGeneration() = rig { r ->
        r.import("E", signup, demo, 0)
        val run = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        assertEquals(0, r.import("E", signup, demo, 1).added)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess)
        assertEquals(3, r.saved("E").size)
        assertEquals(1L, r.doc("E").getLong("planVersion"))
        assertEquals(1L, r.doc("E").getLong("revision"))
    }

    @Test fun importsAreRefusedAfterPlanningAndAssignmentsSurvive() = rig { r ->
        r.import("E", signup, demo, 0)
        r.plans.generate("E", OWNER, GenerateRequest())
        val before = r.doc("E")
        val error = kotlin.runCatching { r.import("E", changed, demo, 1) }.exceptionOrNull() as? IntakeError
        assertEquals(409, error?.status)
        assertEquals(before.get("assignments"), r.doc("E").get("assignments"))
        assertEquals(before.get("people"), r.doc("E").get("people"))
        assertEquals(1L, r.doc("E").getLong("revision"))
    }

    @Test fun eventsAreIsolated() = rig { r ->
        r.import("A", signup, demo, 0)
        r.import("B", signup, demo, 0)
        val run = r.parked { r.plans.generate("A", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        r.import("B", changed, demo, 1)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess)
        assertEquals(3, r.saved("A").size)
        assertEquals(1L, r.doc("A").getLong("revision"))
        assertEquals(2L, r.doc("B").getLong("revision"))
        assertTrue(r.doc("B").getList("assignments", Document::class.java).isNullOrEmpty())
    }

    @Test fun publicationIsNeverBuiltFromStaleShifts() = rig { r ->
        r.import("E", signup, demo, 0)
        val run = r.parked { r.publication.publish("E", OWNER) }
        r.waitUntilParked()
        r.import("E", signup, demo.replace("Hală,2,2", "Hală,1,1"), 1)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess, "${r.outcome(run)}")
        val frozen = r.doc("E").get("publication", Document::class.java).getList("shifts", Document::class.java)
        assertEquals(1, frozen.first { it.getString("shiftId") == "S2" }.getInteger("max"))
    }

    @Test fun manualSkipsAndExclusionsSurviveAGenerationRace() = rig { r ->
        r.import("E", signup, demo, 0, skipRae = true)
        val rae = id(r, "E", "Rae")
        val run = r.parked { r.plans.generate("E", OWNER, GenerateRequest()) }
        r.waitUntilParked()
        assertEquals(0, r.import("E", signup, demo, 1).added)
        r.letGo()
        assertTrue(r.outcome(run).isSuccess)
        val seated = r.saved("E").map { it.second }
        assertTrue(rae !in seated)
        assertTrue(listOf("Kim", "No contact, Pat").none { id(r, "E", it) in seated })
        assertEquals(setOf(rae), r.intake.read("E").manualSkips)
    }

    @Test fun reorderedReimportAfterPlanningExplainsThatAPlanExists() = rig { r ->
        r.import("E", signup, demo, 0)
        r.plans.generate("E", OWNER, GenerateRequest())
        val rows = signup.lines()
        val reordered = (listOf(rows.first()) + rows.drop(1).reversed()).joinToString("\n")
        val before = r.doc("E")
        val error = kotlin.runCatching { r.import("E", reordered, demo, 1) }.exceptionOrNull() as? IntakeError
        assertEquals(409, error?.status)
        assertEquals("PLAN_EXISTS", error?.code)
        assertTrue(error?.message.orEmpty().contains("există deja un plan"))
        assertEquals(before.get("assignments"), r.doc("E").get("assignments"))
        assertEquals(1L, r.doc("E").getLong("revision"))
    }

    @Test fun staleRevisionIsNotReportedAsAnExistingPlan() = rig { r ->
        r.import("E", signup, demo, 0)
        val error = kotlin.runCatching { r.import("E", changed, demo, 0) }.exceptionOrNull() as? IntakeError
        assertEquals("STALE_REVISION", error?.code)
    }
}
