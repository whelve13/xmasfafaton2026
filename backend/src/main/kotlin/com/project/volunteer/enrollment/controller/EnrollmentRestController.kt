package com.project.volunteer.enrollment.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.config.toLanguageApi
import com.project.volunteer.enrollment.EnrolledVolunteerView
import com.project.volunteer.enrollment.EnrollmentForbiddenException
import com.project.volunteer.enrollment.EnrollmentImportSummary
import com.project.volunteer.enrollment.service.EnrollmentService
import com.project.volunteer.shifts.intake.IntakeError
import java.security.Principal as JavaPrincipal
import java.util.Locale
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/events/{eventId}/enrollments")
class EnrollmentRestController(
    private val enrollmentService: EnrollmentService
) {

    @GetMapping
    fun listEnrolledVolunteers(
        @PathVariable eventId: String,
        principal: JavaPrincipal?
    ): ResponseEntity<List<EnrolledVolunteerView>> {
        val typed = principal as? Principal ?: throw EnrollmentForbiddenException("Authentication required")
        val volunteers = enrollmentService.getEventEnrolledVolunteers(eventId, typed)
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(volunteers)
    }

    @PostMapping("/import", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun importCsvEnrollments(
        @PathVariable eventId: String,
        @RequestParam("file") file: MultipartFile,
        locale: Locale,
        principal: JavaPrincipal?
    ): ResponseEntity<EnrollmentImportSummary> {
        val typed = principal as? Principal ?: throw EnrollmentForbiddenException("Authentication required")
        if (file.isEmpty) {
            throw IntakeError("EMPTY_FILE", "Please select a non-empty CSV file.", HttpStatus.BAD_REQUEST.value())
        }
        val summary = enrollmentService.importEnrollmentsFromCsv(
            eventId = eventId,
            csvBytes = file.bytes,
            language = locale.toLanguageApi(),
            principal = typed
        )
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(summary)
    }

    @ExceptionHandler(IntakeError::class)
    fun handleIntakeError(error: IntakeError): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(error.status).body(
            mapOf("code" to error.code, "message" to error.message)
        )
}
