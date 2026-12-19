package com.project.volunteer.enrollment.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.enrollment.AttendanceStatus
import com.project.volunteer.enrollment.CreateEnrollmentApi
import com.project.volunteer.enrollment.EnrolledVolunteerView
import com.project.volunteer.enrollment.Enrollment
import com.project.volunteer.enrollment.EnrollmentConflictException
import com.project.volunteer.enrollment.EnrollmentForbiddenException
import com.project.volunteer.enrollment.EnrollmentImportSummary
import com.project.volunteer.enrollment.EnrollmentNotFoundException
import com.project.volunteer.enrollment.EnrollmentResponseApi
import com.project.volunteer.enrollment.EnrollmentSource
import com.project.volunteer.enrollment.EnrollmentStatus
import com.project.volunteer.enrollment.EnrollmentStatusHistory
import com.project.volunteer.enrollment.GenericStatusApi
import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.enrollment.toEnrollmentResponseApi
import com.project.volunteer.enrollment.toEntity
import com.project.volunteer.event.Event
import com.project.volunteer.event.EventNotFoundException
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.event.service.EventService
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.shifts.intake.emailKey
import com.project.volunteer.shifts.intake.phoneKey
import com.project.volunteer.users.repository.UserRepository
import com.project.volunteer.users.service.UserService
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service

@Service
@Suppress("LongParameterList", "TooManyFunctions")
class EnrollmentServiceImpl(
    private val enrollmentRepository: EnrollmentRepository,
    private val eventRepository: EventRepository,
    private val eventService: EventService,
    private val userRepository: UserRepository,
    private val userService: UserService,
    private val emailService: EmailService
) : EnrollmentService {

    private val log = LoggerFactory.getLogger(EnrollmentServiceImpl::class.java)

    override fun enroll(request: CreateEnrollmentApi, language: LanguageApi): EnrollmentResponseApi {
        val event = eventService.getById(request.eventId, language)
        val authenticatedUser = currentPrincipal()
        val user = userService.getById(authenticatedUser.userId)
        val normalizedEmail = emailKey(user.email)

        if (enrollmentRepository.existsByEventIdAndUserId(event.id, user.id)) {
            throw EnrollmentConflictException("Already enrolled in this event")
        }

        val existingGuest = normalizedEmail?.let {
            enrollmentRepository.findByEventIdAndGuestEmail(event.id, it)
        }
        if (existingGuest != null) {
            val linked = existingGuest.copy(
                userId = user.id,
                source = EnrollmentSource.BOTH
            )
            return enrollmentRepository.save(linked).toEnrollmentResponseApi()
        }

        val enrollment = enrollmentRepository.save(request.toEntity(user.id)).toEnrollmentResponseApi()

        emailService.sendEnrollmentConfirmation(
            enrollmentId = enrollment.id,
            email = user.email,
            language = language
        )

        return enrollment
    }

    override fun confirmEnrollment(enrollmentId: String): GenericStatusApi {
        val principal = currentPrincipal()
        return confirmEnrollmentAt(enrollmentId, principal, Instant.now())
    }

    internal fun confirmEnrollmentAt(
        enrollmentId: String,
        principal: Principal,
        now: Instant
    ): GenericStatusApi {
        val enrollment = throwingGetById(enrollmentId)
        val event = findEventOrThrow(enrollment.eventId)
        requireOrganizerOrModerator(event, principal)

        // Idempotent: do not overwrite an existing check-in status or timestamp.
        if (enrollment.checkedInAt != null) {
            return GenericStatusApi.OK
        }

        val attendance = if (!now.isAfter(event.details.startTime)) {
            AttendanceStatus.PRESENT
        } else {
            AttendanceStatus.LATE
        }

        val history = enrollment.statusHistory.orEmpty() + EnrollmentStatusHistory(
            status = EnrollmentStatus.CONFIRMED,
            occurredAt = now,
            actor = principal.userId
        )

        enrollmentRepository.save(
            enrollment.copy(
                status = EnrollmentStatus.CONFIRMED,
                checkedInAt = now,
                attendanceStatus = attendance,
                statusHistory = history
            )
        )
        return GenericStatusApi.OK
    }

    override fun getEventEnrolledVolunteers(
        eventId: String,
        principal: Principal
    ): List<EnrolledVolunteerView> = getEventEnrolledVolunteersAt(eventId, principal, Instant.now())

    internal fun getEventEnrolledVolunteersAt(
        eventId: String,
        principal: Principal,
        now: Instant
    ): List<EnrolledVolunteerView> {
        val event = findEventOrThrow(eventId)
        requireOrganizerOrModerator(event, principal)

        // Only the owning NGO receives email addresses; moderators and others never get PII.
        val isOwningNgo = event.createdBy == principal.userId && principal.hasRealmRole("NGO")
        val enrollments = enrollmentRepository.findByEventId(eventId)
        val userIds = enrollments.mapNotNull { it.userId }.distinct()
        val usersById = if (userIds.isEmpty()) {
            emptyMap()
        } else {
            userRepository.findAllById(userIds).associateBy { it.id }
        }

        return enrollments.map { enrollment ->
            val user = enrollment.userId?.let { usersById[it] }
            val fullName = when {
                user != null -> "${user.firstName} ${user.lastName}".trim()
                !enrollment.guestName.isNullOrBlank() -> enrollment.guestName
                else -> "Volunteer"
            }
            val resolvedEmail = if (isOwningNgo) {
                user?.email ?: enrollment.guestEmail
            } else {
                null
            }
            EnrolledVolunteerView(
                enrollmentId = enrollment.id ?: error(IllegalStateException("Enrollment ID is null")),
                userId = enrollment.userId,
                fullName = fullName,
                source = enrollment.source,
                status = computeEffectiveStatus(enrollment, event.details.endTime, now),
                checkedInAt = enrollment.checkedInAt,
                email = resolvedEmail
            )
        }.sortedBy { it.fullName.lowercase() }
    }

    override fun importEnrollmentsFromCsv(
        eventId: String,
        csvBytes: ByteArray,
        language: LanguageApi,
        principal: Principal
    ): EnrollmentImportSummary {
        val event = findEventOrThrow(eventId)
        requireOrganizerOrModerator(event, principal)

        val parsed = parseAndDeduplicateEnrollmentCsv(csvBytes)
        val warnings = parsed.warnings.toMutableList()
        val seen = loadExistingContacts(eventId)

        var newlyEnrolled = 0
        var alreadyEnrolled = 0
        var emailsSent = 0
        var emailsFailed = 0

        for (candidate in parsed.volunteers) {
            val email = candidate.email
            if (email == null) {
                warnings += "Row ${candidate.firstRow}: missing or invalid email — skipped."
                continue
            }

            val matchedUser = userRepository.findByEmail(email).orElse(null)
            if (seen.contains(matchedUser?.id, email, candidate.phone)) {
                alreadyEnrolled++
            } else {
                val saved = saveCsvEnrollment(eventId, candidate, email, matchedUser)
                newlyEnrolled++
                seen.record(matchedUser?.id, email, candidate.phone)

                saved.id?.let { enrollmentId ->
                    if (sendQrEmailSafely(eventId, enrollmentId, email, language)) {
                        emailsSent++
                    } else {
                        emailsFailed++
                        warnings += "Row ${candidate.firstRow}: enrolled, but confirmation email failed to send."
                    }
                }
            }
        }

        return EnrollmentImportSummary(
            totalRows = parsed.totalRows,
            duplicatesMerged = parsed.duplicatesMerged,
            newlyEnrolled = newlyEnrolled,
            alreadyEnrolled = alreadyEnrolled,
            emailsSent = emailsSent,
            emailsFailed = emailsFailed,
            warnings = warnings
        )
    }

    private fun saveCsvEnrollment(
        eventId: String,
        candidate: DeduplicatedCsvVolunteer,
        email: String,
        matchedUser: com.project.volunteer.users.User?
    ): Enrollment {
        val resolvedName = candidate.name.ifBlank {
            matchedUser?.let { "${it.firstName} ${it.lastName}".trim() } ?: "Volunteer"
        }
        return enrollmentRepository.save(
            Enrollment(
                id = null,
                eventId = eventId,
                userId = matchedUser?.id,
                status = EnrollmentStatus.ENROLLED,
                attendanceStatus = AttendanceStatus.PENDING,
                guestName = resolvedName,
                guestEmail = email,
                guestPhone = candidate.phone,
                source = if (matchedUser != null) EnrollmentSource.BOTH else EnrollmentSource.CSV
            )
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun sendQrEmailSafely(
        eventId: String,
        enrollmentId: String,
        email: String,
        language: LanguageApi
    ): Boolean = try {
        // EmailService generates and attaches the presence confirmation QR code.
        emailService.sendEnrollmentConfirmation(
            enrollmentId = enrollmentId,
            email = email,
            language = language
        )
        true
    } catch (ex: Exception) {
        log.error(
            "Failed to send enrollment QR email for eventId={} enrollmentId={}: {}",
            eventId,
            enrollmentId,
            ex.message
        )
        false
    }

    private fun loadExistingContacts(eventId: String): ExistingContacts {
        val existingEnrollments = enrollmentRepository.findByEventId(eventId)
        val userIds = existingEnrollments.mapNotNull { it.userId }.toMutableSet()
        val usersById = if (userIds.isEmpty()) {
            emptyMap()
        } else {
            userRepository.findAllById(userIds).associateBy { it.id }
        }
        val emails = existingEnrollments.mapNotNull { enrollment ->
            enrollment.guestEmail?.let(::emailKey)
                ?: enrollment.userId?.let { usersById[it]?.email }?.let(::emailKey)
        }.toMutableSet()
        val phones = existingEnrollments.mapNotNull { enrollment ->
            enrollment.guestPhone?.let(::phoneKey)
                ?: enrollment.userId?.let { usersById[it]?.phoneNumber }?.let(::phoneKey)
        }.toMutableSet()
        return ExistingContacts(userIds, emails, phones)
    }

    private class ExistingContacts(
        private val userIds: MutableSet<String>,
        private val emails: MutableSet<String>,
        private val phones: MutableSet<String>
    ) {
        fun contains(userId: String?, email: String, phone: String?): Boolean =
            (userId != null && userId in userIds) || email in emails || (phone != null && phone in phones)

        fun record(userId: String?, email: String, phone: String?) {
            emails += email
            phone?.let { phones += it }
            userId?.let { userIds += it }
        }
    }

    override fun unenroll(eventId: String): GenericStatusApi {
        val authenticatedUser = currentPrincipal()
        val enrollment = enrollmentRepository.findByEventIdAndUserId(eventId, authenticatedUser.userId)
            ?: throw EnrollmentNotFoundException()

        if (enrollment.status != EnrollmentStatus.ENROLLED) {
            throw EnrollmentConflictException("Cannot unenroll after event confirmation")
        }
        enrollmentRepository.delete(enrollment)
        return GenericStatusApi.OK
    }

    override fun getByEventId(eventId: String): List<EnrollmentResponseApi> {
        return enrollmentRepository.findByEventId(eventId)
            .map { it.toEnrollmentResponseApi() }
    }

    override fun getCurrentUserEnrollments(userId: String): List<EnrollmentResponseApi> {
        return enrollmentRepository.findByUserId(userId).map { it.toEnrollmentResponseApi() }
    }

    override fun getEventEnrollmentById(eventId: String, userId: String): EnrollmentResponseApi? {
        return enrollmentRepository.findByEventIdAndUserId(eventId, userId)?.toEnrollmentResponseApi()
    }

    private fun findEventOrThrow(eventId: String): Event =
        eventRepository.findById(eventId)
            .orElseThrow { EventNotFoundException("Event not found: $eventId") }

    private fun requireOrganizerOrModerator(event: Event, principal: Principal) {
        val isModeratorOrAdmin = principal.hasRealmRole("MODERATOR") || principal.hasRealmRole("ADMIN")
        val isOwningNgo = principal.hasRealmRole("NGO") && event.createdBy == principal.userId
        if (!isModeratorOrAdmin && !isOwningNgo) {
            throw EnrollmentForbiddenException()
        }
    }

    private fun throwingGetById(enrollmentId: String): Enrollment =
        enrollmentRepository.findById(enrollmentId)
            .orElseThrow { EnrollmentNotFoundException() }

    private fun currentPrincipal(): Principal =
        SecurityContextHolder.getContext().authentication as? Principal
            ?: throw EnrollmentForbiddenException("Authentication required")

    companion object {
        fun computeEffectiveStatus(
            enrollment: Enrollment,
            eventEndTime: Instant?,
            now: Instant
        ): AttendanceStatus {
            if (enrollment.checkedInAt != null) {
                return enrollment.attendanceStatus
            }
            return if (eventEndTime != null && now.isAfter(eventEndTime)) {
                AttendanceStatus.ABSENT
            } else {
                AttendanceStatus.PENDING
            }
        }
    }
}
