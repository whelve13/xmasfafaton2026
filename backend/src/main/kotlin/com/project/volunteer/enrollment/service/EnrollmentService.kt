package com.project.volunteer.enrollment.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.enrollment.CreateEnrollmentApi
import com.project.volunteer.enrollment.EnrolledVolunteerView
import com.project.volunteer.enrollment.EnrollmentImportSummary
import com.project.volunteer.enrollment.EnrollmentResponseApi
import com.project.volunteer.enrollment.GenericStatusApi
import org.springframework.security.access.prepost.PreAuthorize

interface EnrollmentService {
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun enroll(request: CreateEnrollmentApi, language: LanguageApi): EnrollmentResponseApi

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO')")
    fun confirmEnrollment(enrollmentId: String): GenericStatusApi

    fun getByEventId(eventId: String): List<EnrollmentResponseApi>

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO')")
    fun getEventEnrolledVolunteers(eventId: String, principal: Principal): List<EnrolledVolunteerView>

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO')")
    fun importEnrollmentsFromCsv(
        eventId: String,
        csvBytes: ByteArray,
        language: LanguageApi,
        principal: Principal
    ): EnrollmentImportSummary

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun unenroll(eventId: String): GenericStatusApi

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun getCurrentUserEnrollments(userId: String): List<EnrollmentResponseApi>

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun getEventEnrollmentById(eventId: String, userId: String): EnrollmentResponseApi?
}
