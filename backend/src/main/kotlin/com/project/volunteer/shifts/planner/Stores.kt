package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.replacement.ReplacementRecord
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.mapping.MongoId
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update

internal fun stale(): Nothing = throw IntakeError(
    "STALE_REVISION", "The plan changed. Reload it and try again.", HTTP_CONFLICT
)

internal const val HTTP_CONFLICT = 409

// Shares the shiftEvents document with the intake feature. Only the keys named here are written,
// so the intake revision, people and shifts are never touched.
@Document("shiftEvents")
data class PlanDocument(
    @MongoId val eventId: String,
    val planVersion: Long = 0,
    val assignments: List<Assignment> = emptyList(),
    val attendance: List<Attendance> = emptyList(),
    val coordinators: List<Coordinator> = emptyList(),
    val links: List<AccountLink> = emptyList(),
    val publication: Publication? = null,
    val customShifts: List<Shift> = emptyList(),
    val removedShifts: List<String> = emptyList(),
    val qrSecret: String? = null,
    val swaps: List<Swap> = emptyList(),
    val swapApproval: Boolean = false,
    val replacements: List<ReplacementRecord> = emptyList()
) {
    fun toState() = PlanState(
        planVersion, assignments, attendance, coordinators, links, publication, customShifts, removedShifts, qrSecret,
        swaps, swapApproval, replacements
    )
}

class MongoPlanStore(private val mongo: MongoTemplate) : PlanStore {
    override fun read(event: String) =
        mongo.findById(event, PlanDocument::class.java)?.toState() ?: PlanState()

    override fun save(event: String, expected: Long, intakeRevision: Long, next: PlanState) {
        // One conditional update checks the event, the plan version and the intake revision together.
        val guard = Criteria.where("eventId").`is`(event).and("revision").`is`(intakeRevision)
            .and("planVersion").`in`(if (expected == 0L) listOf(null, 0L) else listOf(expected))
        val update = Update().set("planVersion", expected + 1).set("assignments", next.assignments)
            .set("attendance", next.attendance).set("coordinators", next.coordinators)
            .set("links", next.links).set("publication", next.publication)
            .set("customShifts", next.customShifts).set("removedShifts", next.removedShifts)
            .set("qrSecret", next.qrSecret).set("swaps", next.swaps).set("swapApproval", next.swapApproval)
            .set("replacements", next.replacements)
        try {
            if (mongo.updateFirst(Query(guard), update, PlanDocument::class.java).matchedCount == 0L) stale()
        } catch (_: DuplicateKeyException) {
            stale()
        }
    }

    private fun events(field: String, value: String) =
        mongo.find(Query(Criteria.where(field).`is`(value)), PlanDocument::class.java).map { it.eventId }

    override fun linkedEvents(userId: String) = events("links.userId", userId)

    override fun coordinatedEvents(userId: String) = events("coordinators.userId", userId)

    override fun publishedEvent(publicId: String) = events("publication.publicId", publicId).firstOrNull()

    override fun plannedEvents() = mongo.find(
        Query(Criteria.where("assignments.0").exists(true)), PlanDocument::class.java
    ).map { it.eventId }
}

// currentRevision lets the local store refuse plans built on older intake data. The check and the write
// are not one atomic step across the two memory stores, so this is best effort for local runs only.
class MemoryPlanStore(private val currentRevision: (String) -> Long? = { null }) : PlanStore {
    private val states = mutableMapOf<String, PlanState>()

    @Synchronized
    override fun read(event: String) = states[event] ?: PlanState()

    @Synchronized
    override fun save(event: String, expected: Long, intakeRevision: Long, next: PlanState) {
        if (read(event).version != expected) stale()
        if (currentRevision(event)?.let { it != intakeRevision } == true) stale()
        states[event] = next.copy(version = expected + 1)
    }

    private fun events(match: (PlanState) -> Boolean) =
        synchronized(this) { states.filterValues(match).keys.sorted() }

    override fun linkedEvents(userId: String) = events { s -> s.links.any { it.userId == userId } }

    override fun coordinatedEvents(userId: String) = events { s -> s.coordinators.any { it.userId == userId } }

    override fun publishedEvent(publicId: String) =
        events { it.publication?.publicId == publicId }.firstOrNull()

    override fun plannedEvents() = events { it.assignments.isNotEmpty() }
}
