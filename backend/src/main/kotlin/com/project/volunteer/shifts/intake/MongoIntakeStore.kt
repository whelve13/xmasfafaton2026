package com.project.volunteer.shifts.intake

import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.ReviewFlag
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.mapping.MongoId
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update

// Match EventService.update. Even admins must own the event to access private signups.
private val organizerRoles = setOf(UserRole.NGO, UserRole.MODERATOR, UserRole.ADMIN)

// Keep the persistence adapter replaceable when the shared shift repository lands.
// Planner reads the flat Person fields. Private import details stay within the people section.
data class StoredPerson(
    val personId: String, val displayName: String, val preferredPost: String?,
    val windows: List<Window>, val email: String?, val phone: String?, val age: Int?,
    val notes: String?, val sourceRows: List<Int>, val review: List<ReviewFlag>,
    val intake: PersonReview?, val skipped: Boolean = false,
    // Null on records written before these flags existed.
    val manualWindows: Boolean? = null, val manualSkip: Boolean? = null,
    val shirtSize: String? = null
) {
    constructor(p: Person, original: PersonReview, skip: Boolean, manualWindows: Boolean, manualSkip: Boolean) : this(
        p.personId, p.displayName, p.preferredPost, p.windows, p.email, p.phone, p.age,
        p.notes, p.sourceRows, p.review, original, skip, manualWindows, manualSkip, p.shirtSize
    )
}

@Document("shiftEvents")
data class IntakeDocument(
    @MongoId val eventId: String,
    val revision: Long,
    val shifts: List<IntakeShift> = emptyList(),
    val people: List<StoredPerson> = emptyList()
)

class MongoIntakeStore(
    private val mongo: MongoTemplate,
    private val events: EventRepository,
    private val users: UserRepository
) : IntakeStore {
    override fun requireOrganizer(event: String, actor: String) {
        val user = users.findById(actor).orElse(null)
        if (user?.status != UserStatus.ACTIVE || user.role !in organizerRoles ||
            events.findByIdAndCreatedBy(event, actor).isEmpty) {
            throw IntakeError("FORBIDDEN", "Doar organizatorul evenimentului poate importa date.",
                java.net.HttpURLConnection.HTTP_FORBIDDEN)
        }
    }

    override fun read(event: String): IntakeSnapshot {
        val doc = mongo.findById(event, IntakeDocument::class.java) ?: return IntakeSnapshot()
        val records = doc.people.map { it.intake ?: conflict() }
        val parser = Availability(doc.shifts)
        // Older records: a skip of a complete record was manual; edited windows differ from the parsed ones.
        fun complete(r: PersonReview) = r.displayName.isNotBlank() && r.windows.isNotEmpty() &&
            (r.email.isNotBlank() || r.phone.isNotBlank())
        val flags = doc.people.zip(records)
        return IntakeSnapshot(doc.revision, doc.shifts, records, doc.people.filter { it.skipped }.map { it.personId },
            flags.filter { (s, r) -> s.manualWindows ?: (r.windows != parser.parseAvailability(r.availability)) }
                .map { it.second.personId }.toSet(),
            flags.filter { (s, r) -> s.manualSkip ?: (s.skipped && complete(r)) }.map { it.second.personId }.toSet())
    }

    override fun save(event: String, expected: Long, next: IntakeSnapshot) {
        // One conditional document update. Do not replace other modules' fields or invalidate marks.
        val guard = Criteria.where("eventId").`is`(event).and("revision").`is`(expected)
        for (key in listOf("assignments", "marks", "attendance", "publication", "published")) {
            guard.and(key).`in`(listOf(null, emptyList<Any>(), emptyMap<String, Any>()))
        }
        val update = Update().set("revision", next.revision).set("shifts", next.shifts)
            .set("people", next.records.map {
                val skip = it.personId in next.skipped
                StoredPerson(it.toPerson(skip), it, skip, it.personId in next.manualWindows,
                    it.personId in next.manualSkips)
            })
        try {
            val result = if (expected == 0L) mongo.upsert(Query(guard), update, IntakeDocument::class.java)
                else mongo.updateFirst(Query(guard), update, IntakeDocument::class.java)
            if (result.matchedCount == 0L && result.upsertedId == null) conflict()
        } catch (_: DuplicateKeyException) {
            conflict()
        }
    }
}
