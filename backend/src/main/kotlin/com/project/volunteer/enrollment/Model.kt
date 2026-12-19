package com.project.volunteer.enrollment

import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import java.time.Instant

@Schema(name = "CreateEnrollment")
data class CreateEnrollmentApi(
    @field:NotBlank(message = "event ID required")
    val eventId: String
)

@Schema(name = "EnrollmentResponse")
data class EnrollmentResponseApi(
    val id: String,
    val eventId: String,
    val userId: String,
    val status: String
)

@Schema(name = "GenericStatus", enumAsRef = true)
enum class GenericStatusApi {
    OK,
    NOK
}

@JsonInclude(JsonInclude.Include.NON_NULL)
data class EnrolledVolunteerView(
    val enrollmentId: String,
    val userId: String?,
    val fullName: String,
    val source: EnrollmentSource,
    val status: AttendanceStatus,
    val checkedInAt: Instant?,
    val email: String? = null
)

data class EnrollmentImportSummary(
    val totalRows: Int,
    val duplicatesMerged: Int,
    val newlyEnrolled: Int,
    val alreadyEnrolled: Int,
    val emailsSent: Int,
    val emailsFailed: Int,
    val warnings: List<String>
)
