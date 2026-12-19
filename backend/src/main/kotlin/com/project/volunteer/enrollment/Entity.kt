package com.project.volunteer.enrollment

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

@Document
data class Enrollment(
    @Id
    val id: String?,
    val eventId: String,
    val userId: String? = null,
    @Indexed(expireAfter = "365d")
    val enrolledAt: Instant = Instant.now(),
    val status: EnrollmentStatus,
    val statusHistory: List<EnrollmentStatusHistory>? = null,
    val checkedInAt: Instant? = null,
    val attendanceStatus: AttendanceStatus = AttendanceStatus.PENDING,
    val guestName: String? = null,
    val guestEmail: String? = null,
    val guestPhone: String? = null,
    val source: EnrollmentSource = EnrollmentSource.PORTAL
)

enum class EnrollmentStatus {
    ENROLLED,
    CONFIRMED,
    COMPLETED
}

enum class AttendanceStatus {
    PENDING,
    PRESENT,
    LATE,
    ABSENT
}

enum class EnrollmentSource {
    PORTAL,
    CSV,
    BOTH
}

data class EnrollmentStatusHistory(
    val status: EnrollmentStatus,
    val occurredAt: Instant,
    val actor: String
)
