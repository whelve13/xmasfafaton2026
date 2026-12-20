package com.project.volunteer.enrollment.repository

import com.project.volunteer.enrollment.Enrollment
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository

@Repository
interface EnrollmentRepository : MongoRepository<Enrollment, String> {
    fun findByEventIdAndUserId(eventId: String, userId: String): Enrollment?
    fun findByEventIdAndGuestEmail(eventId: String, guestEmail: String): Enrollment?
    fun existsByEventIdAndUserId(eventId: String, userId: String): Boolean
    fun findByEventId(eventId: String): List<Enrollment>
    fun findByUserId(userId: String): List<Enrollment>
}
