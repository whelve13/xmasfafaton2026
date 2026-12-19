package com.project.volunteer.enrollment.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.enrollment.CreateEnrollmentApi
import com.project.volunteer.enrollment.EnrollmentResponseApi
import com.project.volunteer.enrollment.GenericStatusApi
import com.project.volunteer.graphql.model.GenericPayloadGQL
import org.springframework.security.access.prepost.PreAuthorize

interface EnrollmentService {
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun enroll(request: CreateEnrollmentApi, language: LanguageApi): EnrollmentResponseApi
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO')")
    fun confirmEnrollment(enrollmentId: String): GenericStatusApi
    fun getByEventId(eventId: String): List<EnrollmentResponseApi>
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun unenroll(eventId: String): GenericStatusApi
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun getCurrentUserEnrollments(userId: String): List<EnrollmentResponseApi>
    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun getEventEnrollmentById(eventId: String, userId: String): EnrollmentResponseApi?
}


