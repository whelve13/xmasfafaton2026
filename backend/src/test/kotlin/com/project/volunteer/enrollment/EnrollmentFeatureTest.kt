package com.project.volunteer.enrollment

import com.fasterxml.jackson.databind.ObjectMapper
import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.enrollment.service.EnrollmentServiceImpl
import com.project.volunteer.event.Event
import com.project.volunteer.event.EventCategory
import com.project.volunteer.event.EventDescription
import com.project.volunteer.event.EventDetails
import com.project.volunteer.event.EventDressCode
import com.project.volunteer.event.EventStatus
import com.project.volunteer.event.EventTitle
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.event.service.EventService
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.users.User
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import com.project.volunteer.users.service.UserService
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt

class EnrollmentFeatureTest {

    private val eventStart = Instant.parse("2026-12-20T09:00:00Z")
    private val eventEnd = Instant.parse("2026-12-20T12:00:00Z")
    private val ownerId = "ngo-1"
    private val otherNgoId = "ngo-2"
    private val moderatorId = "mod-1"

    private val sampleEvent = Event(
        id = "evt-1",
        details = EventDetails(
            title = EventTitle(ro = "Eveniment Test", en = "Test Event"),
            description = EventDescription(ro = "Descriere", en = "Description"),
            startTime = eventStart,
            endTime = eventEnd,
            location = "Chisinau",
            nrVolunteers = 10,
            dressCode = EventDressCode.CASUAL
        ),
        category = EventCategory.SOCIAL,
        status = EventStatus.PUBLISHED,
        createdBy = ownerId,
        lastModifiedBy = ownerId
    )

    private fun fakePrincipal(userId: String, role: String): Principal {
        val jwt = Jwt.withTokenValue("tok-$userId")
            .header("alg", "none")
            .claim("sub", userId)
            .claim("email", "$userId@example.test")
            .build()
        return Principal(
            userId = userId,
            email = "$userId@example.test",
            firstName = "Test",
            lastName = role,
            rawJwt = jwt,
            authorities = listOf(SimpleGrantedAuthority("ROLE_$role"))
        )
    }

    private fun setupHarness(
        initialEnrollments: List<Enrollment> = emptyList(),
        users: List<User> = emptyList()
    ): Harness {
        val enrollmentStore = initialEnrollments.toMutableList()
        val sentEmails = mutableListOf<Pair<String, String>>()
        val failEmails = mutableSetOf<String>()

        val eventService = Proxy.newProxyInstance(
            EventService::class.java.classLoader,
            arrayOf(EventService::class.java)
        ) { _, method, _ -> error("Unexpected EventService call: ${method.name}") } as EventService

        val userService = Proxy.newProxyInstance(
            UserService::class.java.classLoader,
            arrayOf(UserService::class.java)
        ) { _, method, _ -> error("Unexpected UserService call: ${method.name}") } as UserService

        val service = EnrollmentServiceImpl(
            enrollmentRepository = enrollmentRepository(enrollmentStore),
            eventRepository = eventRepository(),
            eventService = eventService,
            userRepository = userRepository(users),
            userService = userService,
            emailService = emailService(sentEmails, failEmails)
        )
        return Harness(service, enrollmentStore, sentEmails, failEmails)
    }

    private fun enrollmentRepository(enrollmentStore: MutableList<Enrollment>): EnrollmentRepository {
        var nextId = 1
        return Proxy.newProxyInstance(
            EnrollmentRepository::class.java.classLoader,
            arrayOf(EnrollmentRepository::class.java)
        ) { _, method, args ->
            when (method.name) {
                "save" -> {
                    val entity = args[0] as Enrollment
                    val saved = if (entity.id == null) entity.copy(id = "enr-${nextId++}") else entity
                    enrollmentStore.removeAll { it.id == saved.id }
                    enrollmentStore += saved
                    saved
                }
                "findById" -> Optional.ofNullable(enrollmentStore.firstOrNull { it.id == args[0] })
                "findByEventId" -> enrollmentStore.filter { it.eventId == args[0] }
                "findByEventIdAndUserId" -> enrollmentStore.firstOrNull {
                    it.eventId == args[0] && it.userId == args[1]
                }
                "findByEventIdAndGuestEmail" -> enrollmentStore.firstOrNull {
                    it.eventId == args[0] && it.guestEmail == args[1]
                }
                "existsByEventIdAndUserId" -> enrollmentStore.any {
                    it.eventId == args[0] && it.userId == args[1]
                }
                else -> error("Unexpected EnrollmentRepository call: ${method.name}")
            }
        } as EnrollmentRepository
    }

    private fun eventRepository(): EventRepository {
        return Proxy.newProxyInstance(
            EventRepository::class.java.classLoader,
            arrayOf(EventRepository::class.java)
        ) { _, method, args ->
            when (method.name) {
                "findById" -> if (args[0] == sampleEvent.id) Optional.of(sampleEvent) else Optional.empty()
                else -> error("Unexpected EventRepository call: ${method.name}")
            }
        } as EventRepository
    }

    private fun userRepository(users: List<User>): UserRepository {
        val usersById = users.associateBy { it.id }
        return Proxy.newProxyInstance(
            UserRepository::class.java.classLoader,
            arrayOf(UserRepository::class.java)
        ) { _, method, args ->
            when (method.name) {
                "findByEmail" -> Optional.ofNullable(users.firstOrNull { it.email.equals(args[0] as String, true) })
                "findAllById" -> (args[0] as Iterable<*>).mapNotNull { usersById[it] }
                else -> error("Unexpected UserRepository call: ${method.name}")
            }
        } as UserRepository
    }

    private fun emailService(
        sentEmails: MutableList<Pair<String, String>>, failEmails: MutableSet<String>
    ): EmailService {
        return Proxy.newProxyInstance(
            EmailService::class.java.classLoader,
            arrayOf(EmailService::class.java)
        ) { _, method, args ->
            when (method.name) {
                "sendEnrollmentConfirmation" -> {
                    val enrollmentId = args[0] as String
                    val email = args[1] as String
                    if (email in failEmails) error("SMTP down")
                    sentEmails += enrollmentId to email
                    null
                }
                else -> error("Unexpected EmailService call: ${method.name}")
            }
        } as EmailService
    }

    private data class Harness(
        val service: EnrollmentServiceImpl,
        val store: MutableList<Enrollment>,
        val sentEmails: MutableList<Pair<String, String>>,
        val failEmails: MutableSet<String>
    )

    @Test
    fun `csv import deduplicates transitively and skips already enrolled on reimport`() {
        val harness = setupHarness()
        val organizer = fakePrincipal(ownerId, "NGO")
        val csv = """
            Marca temporală,Nume complet,Email,Telefon,Vârsta,Disponibilitate
            11/20/2026 9:11,Alex Popa,alex@example.invalid,+373 69 111 222,22,sâmbătă dimineața
            11/20/2026 9:15,Alex Popa,Alex@EXAMPLE.invalid,069111223,22,sâmbătă dimineața
            11/20/2026 9:20,Alex Popa,,+37369111223,22,sâmbătă dimineața
            11/20/2026 9:25,Elena Barbu,elena@example.invalid,079222333,24,ambele zile
            11/20/2026 9:30,No Email,,079444555,19,duminică toată ziua
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val first = harness.service.importEnrollmentsFromCsv("evt-1", csv, LanguageApi.EN, organizer)
        assertEquals(5, first.totalRows)
        assertEquals(2, first.duplicatesMerged)
        assertEquals(2, first.newlyEnrolled)
        assertEquals(0, first.alreadyEnrolled)
        assertEquals(2, first.emailsSent)
        assertEquals(0, first.emailsFailed)
        assertTrue(first.warnings.any { it.contains("missing or invalid email") })

        // Re-importing the exact same CSV adds zero enrollments and sends zero emails.
        val second = harness.service.importEnrollmentsFromCsv("evt-1", csv, LanguageApi.EN, organizer)
        assertEquals(0, second.newlyEnrolled)
        assertEquals(2, second.alreadyEnrolled)
        assertEquals(0, second.emailsSent)
        assertEquals(2, harness.sentEmails.size)
    }

    @Test
    fun `csv import isolates per-row email failures without rolling back`() {
        val harness = setupHarness()
        harness.failEmails += "broken@example.invalid"
        val organizer = fakePrincipal(ownerId, "NGO")
        val csv = """
            Nume complet,Email,Telefon,Disponibilitate
            Good One,good@example.invalid,069100200,sâmbătă 08:00-12:00
            Broken One,broken@example.invalid,069100300,sâmbătă 08:00-12:00
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val summary = harness.service.importEnrollmentsFromCsv("evt-1", csv, LanguageApi.EN, organizer)
        assertEquals(2, summary.newlyEnrolled)
        assertEquals(1, summary.emailsSent)
        assertEquals(1, summary.emailsFailed)
        assertEquals(2, harness.store.size)
        assertFalse(summary.warnings.joinToString().contains("broken@example.invalid"))
    }

    @Test
    fun `qr check-in marks present before start, late after start, absent after end, and is idempotent`() {
        val early = Enrollment(id = "e-early", eventId = "evt-1", userId = "u1", status = EnrollmentStatus.ENROLLED)
        val late = Enrollment(id = "e-late", eventId = "evt-1", userId = "u2", status = EnrollmentStatus.ENROLLED)
        val unmarked = Enrollment(id = "e-miss", eventId = "evt-1", userId = "u3", status = EnrollmentStatus.ENROLLED)
        val harness = setupHarness(initialEnrollments = listOf(early, late, unmarked))
        val organizer = fakePrincipal(ownerId, "NGO")

        harness.service.confirmEnrollmentAt("e-early", organizer, eventStart.minusSeconds(60))
        val savedEarly = harness.store.first { it.id == "e-early" }
        assertEquals(AttendanceStatus.PRESENT, savedEarly.attendanceStatus)
        val originalTimestamp = savedEarly.checkedInAt

        // Second scan after start must NOT overwrite PRESENT or checkedInAt.
        harness.service.confirmEnrollmentAt("e-early", organizer, eventStart.plusSeconds(1800))
        val rescanEarly = harness.store.first { it.id == "e-early" }
        assertEquals(AttendanceStatus.PRESENT, rescanEarly.attendanceStatus)
        assertEquals(originalTimestamp, rescanEarly.checkedInAt)

        // Scan after start marks LATE.
        harness.service.confirmEnrollmentAt("e-late", organizer, eventStart.plusSeconds(300))
        assertEquals(AttendanceStatus.LATE, harness.store.first { it.id == "e-late" }.attendanceStatus)

        // Dynamic status for unmarked: PENDING before end, ABSENT after end.
        assertEquals(
            AttendanceStatus.PENDING,
            EnrollmentServiceImpl.computeEffectiveStatus(unmarked, eventEnd, eventStart.plusSeconds(600))
        )
        assertEquals(
            AttendanceStatus.ABSENT,
            EnrollmentServiceImpl.computeEffectiveStatus(unmarked, eventEnd, eventEnd.plusSeconds(1))
        )
    }

    @Test
    fun `moderator response strips email while owning ngo receives it and other ngo is forbidden`() {
        val portalUser = User(
            id = "u1",
            firstName = "Ana",
            lastName = "Rusu",
            email = "ana.private@example.invalid",
            passwordHash = "hash",
            phoneNumber = "+37369123456",
            role = UserRole.VOLUNTEER,
            status = UserStatus.ACTIVE,
            createdAt = eventStart
        )
        val enrollment = Enrollment(
            id = "e-1",
            eventId = "evt-1",
            userId = "u1",
            status = EnrollmentStatus.ENROLLED
        )
        val harness = setupHarness(initialEnrollments = listOf(enrollment), users = listOf(portalUser))
        val mapper = ObjectMapper().findAndRegisterModules()

        val modList = harness.service.getEventEnrolledVolunteersAt(
            "evt-1",
            fakePrincipal(moderatorId, "MODERATOR"),
            eventStart
        )
        assertEquals(1, modList.size)
        assertNull(modList[0].email)
        val modJson = mapper.writeValueAsString(modList)
        assertFalse(modJson.contains("email"))
        assertFalse(modJson.contains("phone"))
        assertFalse(modJson.contains("age"))
        assertFalse(modJson.contains("ana.private@example.invalid"))

        val ngoList = harness.service.getEventEnrolledVolunteersAt("evt-1", fakePrincipal(ownerId, "NGO"), eventStart)
        assertEquals("ana.private@example.invalid", ngoList[0].email)

        assertThrows<EnrollmentForbiddenException> {
            harness.service.getEventEnrolledVolunteersAt("evt-1", fakePrincipal(otherNgoId, "NGO"), eventStart)
        }
    }
}
