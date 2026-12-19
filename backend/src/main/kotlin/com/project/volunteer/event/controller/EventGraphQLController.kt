package com.project.volunteer.event.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.config.toLanguageApi
import com.project.volunteer.event.service.EventFileService
import com.project.volunteer.event.service.EventService
import com.project.volunteer.event.toCreateEventApi
import com.project.volunteer.event.toEventFileGql
import com.project.volunteer.event.toEventFileResponseApi
import com.project.volunteer.event.toEventFilterApi
import com.project.volunteer.event.toEventGql
import com.project.volunteer.event.toPageEventDataGql
import com.project.volunteer.event.EventNotFoundException
import com.project.volunteer.event.EventStatusApi
import com.project.volunteer.event.EventViewer
import com.project.volunteer.event.toUpdateEventApi
import com.project.volunteer.event.withoutContacts
import com.project.volunteer.graphql.model.CreateEventInputGQL
import com.project.volunteer.graphql.model.EventFileGQL
import com.project.volunteer.graphql.model.EventFilterInputGQL
import com.project.volunteer.graphql.model.EventGQL
import com.project.volunteer.graphql.model.PagedEventDataGQL
import com.project.volunteer.graphql.model.UpdateEventInputGQL
import java.util.*
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller

@SuppressWarnings("TooManyFunctions")
@Controller
class EventGraphQLController(
    private val eventService: EventService,
    private val eventFileService: EventFileService
) {
    @QueryMapping
    fun getAllEvents(locale: Locale): List<EventGQL> {
        val viewer = EventViewer.current()
        return eventService.getAll(locale.toLanguageApi()).filter { viewer.canSee(it) }.map { it.toEventGql() }
    }

    @QueryMapping
    fun getLastThreeActiveEvents(locale: Locale): List<EventGQL> {
        // Public query: organizer contact details are only shown to signed-in users.
        return eventService.getLastThreeActiveEvents(locale.toLanguageApi()).map { it.withoutContacts().toEventGql() }
    }

    @QueryMapping
    fun getEventById(@Argument id: String, locale: Locale): EventGQL {
        val event = eventService.getById(id, locale.toLanguageApi())
        // Hidden events look exactly like missing ones.
        if (!EventViewer.current().canSee(event)) throw EventNotFoundException("Event not found: $id")
        return event.toEventGql()
    }

    @QueryMapping
    fun getEventFiles(@Argument eventId: String, locale: Locale): List<EventFileGQL> {
        val event = eventService.getById(eventId, locale.toLanguageApi())
        if (!EventViewer.current().canSee(event)) return emptyList()
        return eventFileService.getAllByEventId(eventId)
            .map { it.toEventFileResponseApi().toEventFileGql() }
    }

    @SchemaMapping(typeName = "Event", field = "files")
    fun files(event: EventGQL): List<EventFileGQL> {
        if (!EventViewer.current().canSee(event.status.name, event.createdBy)) return emptyList()
        return eventFileService.getAllByEventId(event.id)
            .map { it.toEventFileResponseApi().toEventFileGql() }
    }

    @QueryMapping
    fun getCurrentUserEvents(
        principal: Principal,
        locale: Locale
    ): List<EventGQL> {
        return eventService.getCurrentUserEvents(
            principal.userId,
            locale.toLanguageApi()
        ).map { it.toEventGql() }
    }

    @QueryMapping
    fun getEventsCreatedByCurrentUser(
        principal: Principal,
        locale: Locale
    ): List<EventGQL> {
        return eventService.getEventsCreatedBy(principal.userId, locale.toLanguageApi())
            .map { it.toEventGql() }
    }

    @MutationMapping
    fun createEvent(
        @Argument input: CreateEventInputGQL,
        principal: Principal,
        locale: Locale
    ): EventGQL {
        return eventService.create(
            input.toCreateEventApi(createdBy = principal.userId),
            locale.toLanguageApi()
        ).toEventGql()
    }

    @MutationMapping
    fun updateEvent(
        @Argument id: String,
        @Argument input: UpdateEventInputGQL,
        principal: Principal,
        locale: Locale
    ): EventGQL {
        return eventService.update(
            id = id,
            event = input.toUpdateEventApi(),
            language = locale.toLanguageApi(),
            userId = principal.userId
        ).toEventGql()
    }

    @QueryMapping
    fun getFilteredEvents(
        @Argument input: EventFilterInputGQL,
        locale: Locale
    ): PagedEventDataGQL {
        val viewer = EventViewer.current()
        var filter = input.toEventFilterApi()
        if (!viewer.privileged) {
            // Everyone except moderators and admins only browses published events.
            val allowed = filter.statuses.filter { it.name in EventViewer.PUBLIC_STATUSES }
            val statuses = if (filter.statuses.isEmpty()) {
                EventStatusApi.entries.filter { it.name in EventViewer.PUBLIC_STATUSES }
            } else {
                allowed
            }
            if (statuses.isEmpty()) return PagedEventDataGQL(filter.page, filter.size, 0, emptyList())
            filter = filter.copy(statuses = statuses)
        }
        return eventService.getFilteredEvents(filter, locale.toLanguageApi()).toPageEventDataGql()
    }

    @MutationMapping
    fun approveEvent(
        @Argument eventId: String,
        principal: Principal,
        locale: Locale,
    ): EventGQL {
        return eventService.approveEvent(eventId, principal.userId, locale.toLanguageApi()).toEventGql()
    }

    @MutationMapping
    fun rejectEvent(
        @Argument eventId: String,
        principal: Principal,
        locale: Locale,
    ): EventGQL {
        return eventService.rejectEvent(eventId, principal.userId, locale.toLanguageApi()).toEventGql()
    }
}











