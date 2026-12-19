package com.project.volunteer.event.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.enrollment.EnrollmentResponseApi
import com.project.volunteer.enrollment.service.EnrollmentService
import com.project.volunteer.event.CreateEventApi
import com.project.volunteer.event.Event
import com.project.volunteer.event.EventApi
import com.project.volunteer.event.EventFilterApi
import com.project.volunteer.event.EventNotFoundException
import com.project.volunteer.event.EventStatus
import com.project.volunteer.event.PagedEventDataApi
import com.project.volunteer.event.UpdateEventApi
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.event.toApprovedEvent
import com.project.volunteer.event.toEntity
import com.project.volunteer.event.toEventApi
import com.project.volunteer.event.toPagedEventDataApi
import com.project.volunteer.event.toRejectedEvent
import com.project.volunteer.event.toUpdatedEntity
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.storage.service.StorageService
import com.project.volunteer.users.repository.UserRepository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.mail.MailException
import org.springframework.stereotype.Service

@SuppressWarnings("TooManyFunctions")
@Service
class EventServiceImpl(
    private val eventRepository: EventRepository,
    @Lazy private val enrollmentService: EnrollmentService,
    private val userRepository: UserRepository,
    private val emailService: EmailService,
    private val storageService: StorageService,
) : EventService {

    private val log = LoggerFactory.getLogger(EventServiceImpl::class.java)

    companion object {
        private val FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("Europe/Chisinau"))
    }

    override fun getAll(language: LanguageApi): List<EventApi> {
        return eventRepository.findAll()
            .map { it.toEventApi(language) }
    }

    override fun getLastThreeActiveEvents(language: LanguageApi): List<EventApi> {
        return eventRepository.findTop3ByStatusInOrderByCreatedAtDesc(
            listOf(EventStatus.IN_PROGRESS, EventStatus.PUBLISHED, EventStatus.POSTPONED)
        )
            .map { it.toEventApi(language) }
    }

    override fun getById(id: String, language: LanguageApi): EventApi {
        return eventRepository.findById(id)
            .orElseThrow { EventNotFoundException("Event not found: $id") }
            .toEventApi(language)
    }

    override fun update(id: String, event: UpdateEventApi, language: LanguageApi, userId: String): EventApi {
        val existingEvent = eventRepository.findByIdAndCreatedBy(id, userId)
            .orElseThrow { EventNotFoundException("Event not found: $id or does not belong to the current user") }
        val updatedEvent = existingEvent.toUpdatedEntity(event, userId)
        return eventRepository.save(updatedEvent).toEventApi(language)
    }

    override fun getCurrentUserEvents(userId: String, language: LanguageApi): List<EventApi> {
        val eventIds = enrollmentService.getCurrentUserEnrollments(userId)
            .map { it.eventId }
        return eventRepository.findAllById(eventIds).map { it.toEventApi(language) }
    }

    override fun getEventsCreatedBy(userId: String, language: LanguageApi): List<EventApi> {
        return eventRepository.findAllByCreatedBy(userId).map { it.toEventApi(language) }
    }

    override fun getFilteredEvents(input: EventFilterApi, language: LanguageApi): PagedEventDataApi {
        return eventRepository.findByFilter(input)
            .toPagedEventDataApi(
                input.size,
                input.page,
                language
            )
    }

    @SuppressWarnings("TooGenericExceptionCaught")
    override fun create(event: CreateEventApi, language: LanguageApi): EventApi {
        val savedEvent = eventRepository.save(event.toEntity())

        return try {
            val rootFolderId = storageService.getOrCreateRootFolderId()

            val folderId = storageService.createFolder(
                name = savedEvent.id!!,
                parentFolderId = rootFolderId
            )

            eventRepository.save(
                savedEvent.copy(
                    storageFolderId = folderId
                )
            ).toEventApi(language)
        } catch (exception: Exception) {
            eventRepository.delete(savedEvent)
            throw exception
        }
    }

    override fun sendUpcomingEventReminders() {
        val windowStart = Instant.now().plus(24, ChronoUnit.HOURS)
        val windowEnd = windowStart.plus(1, ChronoUnit.HOURS)

        val eventsStartingTomorrow = eventRepository.findByStartTimeBetween(windowStart, windowEnd)

        for (event in eventsStartingTomorrow) {
            val eventId = event.id ?: continue
            val enrollments = enrollmentService.getByEventId(eventId)

            for (enrollment in enrollments) {
                notifyVolunteer(event, enrollment)
            }
        }
    }

    private fun notifyVolunteer(event: Event, enrollment: EnrollmentResponseApi) {
        val user = userRepository.findById(enrollment.userId).orElse(null) ?: return

        if (!user.notificationsEnabled) return

        val userLanguage = user.language
        try {
            emailService.sendEventReminder(
                email = user.email,
                eventTitle = event.details.title.translated(userLanguage),
                eventLocation = event.details.location ?: "N/A",
                eventStartTime = FORMATTER.format(event.details.startTime),
                enrollmentId = enrollment.id,
                language = userLanguage
            )
            log.info("Sent 24h reminder to {} for event {}", user.email, event.id)
        } catch (e: MailException) {
            log.error("Failed to send reminder to {}: {}", user.email, e.message)
        }
    }

    override fun approveEvent(id: String, userId: String, language: LanguageApi): EventApi {
        val event = eventRepository.findById(id)
            .orElseThrow { EventNotFoundException("Event not found: $id") }

        return eventRepository.save(event.toApprovedEvent(userId)).toEventApi(language)
    }

    override fun rejectEvent(id: String, userId: String, language: LanguageApi): EventApi {
        val event = eventRepository.findById(id)
            .orElseThrow { EventNotFoundException("Event not found: $id") }

       return eventRepository.save(event.toRejectedEvent(userId)).toEventApi(language)
    }
}
