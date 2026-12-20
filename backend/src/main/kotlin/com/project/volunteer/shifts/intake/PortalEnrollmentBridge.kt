package com.project.volunteer.shifts.intake

import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.users.repository.UserRepository
import java.util.UUID

/**
 * Functional hook so intake and planner can idempotently sync portal enrollments
 * into shiftEvents without coupling unit tests to MongoDB repositories.
 */
fun interface PortalEnrollmentSync {
    fun sync(eventId: String): Boolean

    companion object {
        val NONE = PortalEnrollmentSync { false }
    }
}

/**
 * Idempotently merges Portal Enrollment records into IntakeSnapshot.records.
 * Never bumps revision when no new volunteers were added.
 */
class PortalEnrollmentBridge(
    private val intake: IntakeStore,
    private val enrollments: EnrollmentRepository,
    private val users: UserRepository,
    private val onAccountLink: (eventId: String, personId: String, userId: String) -> Unit = { _, _, _ -> }
) : PortalEnrollmentSync {

    override fun sync(eventId: String): Boolean {
        val eventEnrollments = enrollments.findByEventId(eventId)
        if (eventEnrollments.isEmpty()) return false

        val current = intake.read(eventId)
        val records = current.records.toMutableList()
        val defaultWindows = current.shifts
            .groupBy { it.day }
            .map { (day, list) -> Window(day, list.minOf { it.start }, list.maxOf { it.end }) }
            .sortedBy { it.day }

        var changed = false
        for (enrollment in eventEnrollments) {
            val user = enrollment.userId?.let { users.findById(it).orElse(null) }
            val displayName = listOfNotNull(
                user?.let { "${it.firstName} ${it.lastName}".trim() }?.takeIf { it.isNotBlank() },
                enrollment.guestName?.trim()?.takeIf { it.isNotBlank() }
            ).firstOrNull() ?: "Volunteer"
            val normEmail = emailKey(user?.email ?: enrollment.guestEmail.orEmpty()).orEmpty()
            val normPhone = phoneKey(user?.phoneNumber ?: enrollment.guestPhone.orEmpty()).orEmpty()

            val existing = records.firstOrNull { r ->
                (normEmail.isNotEmpty() && emailKey(r.email) == normEmail) ||
                    (normPhone.isNotEmpty() && phoneKey(r.phone) == normPhone)
            }

            val personId = if (existing != null) {
                existing.personId
            } else {
                val createdId = "p_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                records += PersonReview(
                    personId = createdId,
                    displayName = displayName,
                    email = normEmail,
                    phone = normPhone,
                    age = "",
                    shirt = "",
                    notes = "",
                    preferredPost = "",
                    availability = "",
                    windows = defaultWindows,
                    sources = emptyList(),
                    matches = emptyList(),
                    warnings = emptyList()
                )
                changed = true
                createdId
            }

            if (enrollment.userId != null) {
                onAccountLink(eventId, personId, enrollment.userId)
            }
        }

        if (!changed) return false
        intake.save(
            eventId,
            current.revision,
            current.copy(revision = current.revision + 1, records = records)
        )
        return true
    }
}
