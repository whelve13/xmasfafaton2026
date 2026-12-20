package com.project.volunteer.users.controller

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.enrollment.AttendanceStatus
import com.project.volunteer.enrollment.Enrollment
import com.project.volunteer.enrollment.EnrollmentStatus
import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.event.Event
import com.project.volunteer.event.EventStatus
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.shifts.planner.AttendanceService
import com.project.volunteer.shifts.planner.MyEvent
import com.project.volunteer.users.User
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import java.security.Principal as JavaPrincipal
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

data class PublicProfileResponse(
    val id: String,
    val firstName: String,
    val lastName: String,
    val role: String,
    val primaryCategory: String?,
    val biography: String?,
    val memberSince: String,
    val publicProfileVisible: Boolean,
    val stats: PublicProfileStats,
    val projects: List<PublicParticipationItem>
)

data class PublicProfileStats(
    val totalProjects: Int,
    val verifiedAttendances: Int,
    val totalVerifiedMinutes: Int
)

data class PublicParticipationItem(
    val eventId: String,
    val title: String,
    val description: String,
    val category: String,
    val startTime: String?,
    val location: String?,
    val enrollmentStatus: String,
    val attendanceStatus: String,
    val verifiedMinutes: Int,
    val shiftsCompleted: Int,
    val enrolledAt: String
)

data class ProfileVisibilityRequest(
    val publicProfileVisible: Boolean
)

data class ProfileVisibilityResponse(
    val publicProfileVisible: Boolean
)

private val NON_PUBLIC_EVENT_STATUSES = setOf(
    EventStatus.DRAFT,
    EventStatus.PENDING_APPROVAL,
    EventStatus.REJECTED
)

private val CONFIRMED_ATTENDANCE_STATUSES = setOf(
    AttendanceStatus.PRESENT,
    AttendanceStatus.LATE
)

private val CONFIRMED_SHIFT_STATUSES = setOf("PRESENT", "LATE")

@RestController
class PublicProfileController(
    private val users: UserRepository,
    private val enrollments: EnrollmentRepository,
    private val events: EventRepository,
    private val attendanceService: AttendanceService
) {

    @GetMapping("/api/v1/public/profiles/{userId}")
    fun getPublicProfile(
        @PathVariable userId: String,
        @RequestHeader(name = "Accept-Language", required = false) acceptLanguage: String?,
        principal: JavaPrincipal?
    ): ResponseEntity<PublicProfileResponse> {
        val user = loadActiveUser(userId)
        val isOwner = (principal as? Principal)?.userId == userId
        if (!user.publicProfileVisible && !isOwner) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "PROFILE_PRIVATE")
        }

        val language = parseLanguage(acceptLanguage)
        val projects = buildPublicProjects(userId, language)
        val stats = PublicProfileStats(
            totalProjects = projects.size,
            verifiedAttendances = projects.count { isVerifiedParticipation(it) },
            totalVerifiedMinutes = projects.sumOf { it.verifiedMinutes }
        )

        return ResponseEntity.ok(
            PublicProfileResponse(
                id = user.id ?: userId,
                firstName = user.firstName,
                lastName = user.lastName,
                role = user.role.name,
                primaryCategory = user.eventCategoryPreferences?.firstOrNull()?.name,
                biography = user.biography?.takeIf { it.isNotBlank() },
                memberSince = user.createdAt.toString(),
                publicProfileVisible = user.publicProfileVisible,
                stats = stats,
                projects = projects
            )
        )
    }

    @GetMapping("/api/v1/public/profiles/{userId}/projects/{eventId}")
    fun getPublicProfileProject(
        @PathVariable userId: String,
        @PathVariable eventId: String,
        @RequestHeader(name = "Accept-Language", required = false) acceptLanguage: String?,
        principal: JavaPrincipal?
    ): ResponseEntity<PublicParticipationItem> {
        val user = loadActiveUser(userId)
        val isOwner = (principal as? Principal)?.userId == userId
        if (!user.publicProfileVisible && !isOwner) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Project participation not found.")
        }

        val language = parseLanguage(acceptLanguage)
        val project = buildPublicProjects(userId, language)
            .firstOrNull { it.eventId == eventId }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Project participation not found.")

        return ResponseEntity.ok(project)
    }

    @GetMapping("/api/v1/profile/visibility")
    fun getVisibility(principal: JavaPrincipal?): ResponseEntity<ProfileVisibilityResponse> {
        val actorId = (principal as? Principal)?.userId
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required.")
        val user = loadActiveUser(actorId)
        return ResponseEntity.ok(ProfileVisibilityResponse(user.publicProfileVisible))
    }

    @PutMapping("/api/v1/profile/visibility")
    fun updateVisibility(
        @RequestBody request: ProfileVisibilityRequest,
        principal: JavaPrincipal?
    ): ResponseEntity<ProfileVisibilityResponse> {
        val actorId = (principal as? Principal)?.userId
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required.")
        val user = loadActiveUser(actorId)
        val updated = users.save(
            user.copy(
                publicProfileVisible = request.publicProfileVisible,
                updatedAt = Instant.now()
            )
        )
        return ResponseEntity.ok(ProfileVisibilityResponse(updated.publicProfileVisible))
    }

    private fun loadActiveUser(userId: String): User {
        val user = users.findById(userId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "User not found.")
        }
        if (user.status != UserStatus.ACTIVE) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "User not found.")
        }
        return user
    }

    private fun buildPublicProjects(userId: String, language: LanguageApi): List<PublicParticipationItem> {
        val userEnrollments = enrollments.findByUserId(userId)
        val enrollmentByEvent = linkedMapOf<String, Enrollment>()
        for (enrollment in userEnrollments) {
            enrollmentByEvent.putIfAbsent(enrollment.eventId, enrollment)
        }

        val shiftEventsByEvent = runCatching { attendanceService.mine(userId) }
            .getOrDefault(emptyList())
            .associateBy { it.eventId }

        val allEventIds = (enrollmentByEvent.keys + shiftEventsByEvent.keys).toSet()
        if (allEventIds.isEmpty()) return emptyList()

        val eventsById: Map<String, Event> = events.findAllById(allEventIds)
            .filter { it.id != null && it.status !in NON_PUBLIC_EVENT_STATUSES }
            .associateBy { it.id!! }

        return allEventIds.mapNotNull { eventId ->
            val event = eventsById[eventId] ?: return@mapNotNull null
            val enrollment = enrollmentByEvent[eventId]
            val shiftSummary = shiftEventsByEvent[eventId]
            toParticipationItem(event, enrollment, shiftSummary, language)
        }.sortedByDescending { item ->
            parseInstantOrEpoch(item.startTime) ?: parseInstantOrEpoch(item.enrolledAt) ?: Instant.EPOCH
        }
    }

    private fun toParticipationItem(
        event: Event,
        enrollment: Enrollment?,
        shiftSummary: MyEvent?,
        language: LanguageApi
    ): PublicParticipationItem {
        val completedShifts = shiftSummary?.shifts.orEmpty().filter { it.status in CONFIRMED_SHIFT_STATUSES }
        val verifiedMinutes = maxOf(0, shiftSummary?.totalMinutes ?: 0)
        val shiftsCompleted = completedShifts.size

        val resolvedAttendance = when {
            completedShifts.any { it.status == "PRESENT" } -> AttendanceStatus.PRESENT.name
            completedShifts.isNotEmpty() -> AttendanceStatus.LATE.name
            enrollment != null -> enrollment.attendanceStatus.name
            shiftSummary?.shifts.orEmpty().any { it.status == "ABSENT" } -> AttendanceStatus.ABSENT.name
            else -> AttendanceStatus.PENDING.name
        }

        val resolvedEnrollmentStatus = when {
            enrollment != null -> enrollment.status.name
            shiftsCompleted > 0 -> EnrollmentStatus.CONFIRMED.name
            else -> EnrollmentStatus.ENROLLED.name
        }

        return PublicParticipationItem(
            eventId = event.id!!,
            title = event.details.title.translated(language),
            description = event.details.description.translated(language),
            category = event.category.name,
            startTime = event.details.startTime.toString(),
            location = event.details.location?.takeIf { it.isNotBlank() },
            enrollmentStatus = resolvedEnrollmentStatus,
            attendanceStatus = resolvedAttendance,
            verifiedMinutes = verifiedMinutes,
            shiftsCompleted = shiftsCompleted,
            enrolledAt = (enrollment?.enrolledAt ?: event.createdAt ?: Instant.now()).toString()
        )
    }

    private fun isVerifiedParticipation(item: PublicParticipationItem): Boolean =
        item.shiftsCompleted > 0 ||
            item.attendanceStatus in CONFIRMED_ATTENDANCE_STATUSES.map { it.name } ||
            item.enrollmentStatus == EnrollmentStatus.CONFIRMED.name ||
            item.enrollmentStatus == EnrollmentStatus.COMPLETED.name

    private fun parseLanguage(header: String?): LanguageApi {
        val normalized = header?.trim()?.lowercase()?.take(2)
        return when (normalized) {
            "en" -> LanguageApi.EN
            "ru" -> LanguageApi.RU
            else -> LanguageApi.RO
        }
    }

    private fun parseInstantOrEpoch(raw: String?): Instant? =
        raw?.let { runCatching { Instant.parse(it) }.getOrNull() }
}
