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


// Keep the persistence adapter replaceable when the shared shift repository lands.
// Planner reads the flat Person fields. Private import details stay within the people section.
data class StoredPerson(
    val personId: String, val displayName: String, val preferredPost: String?,
    val windows: List<Window>, val email: String?, val phone: String?, val age: Int?,
    val notes: String?, val sourceRows: List<Int>, val review: List<ReviewFlag>,
    val intake: PersonReview?, val skipped: Boolean = false
) {
    constructor(p: Person, original: PersonReview, skip: Boolean) : this(
        p.personId, p.displayName, p.preferredPost, p.windows, p.email, p.phone, p.age,
        p.notes, p.sourceRows, p.review, original, skip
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
        if (user?.role != UserRole.NGO || user.status != UserStatus.ACTIVE ||
            events.findByIdAndCreatedBy(event, actor).isEmpty) {
            throw IntakeError("FORBIDDEN", "Doar organizatorul evenimentului poate importa date.",
                java.net.HttpURLConnection.HTTP_FORBIDDEN)
        }
    }

    override fun read(event: String): IntakeSnapshot {
        val doc = mongo.findById(event, IntakeDocument::class.java) ?: return IntakeSnapshot()
        return IntakeSnapshot(doc.revision, doc.shifts, doc.people.map { it.intake ?: conflict() },
            doc.people.filter { it.skipped }.map { it.personId })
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
                StoredPerson(it.toPerson(skip), it, skip)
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
