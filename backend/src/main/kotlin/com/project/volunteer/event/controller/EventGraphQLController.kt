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
        return eventService.getAll(locale.toLanguageApi()).map { it.toEventGql() }
    }

    @QueryMapping
    fun getLastThreeActiveEvents(locale: Locale): List<EventGQL> {
        // Public query: organizer contact details are only shown to signed-in users.
        return eventService.getLastThreeActiveEvents(locale.toLanguageApi()).map { it.withoutContacts().toEventGql() }
    }

    @QueryMapping
    fun getEventById(@Argument id: String, locale: Locale): EventGQL {
        return eventService.getById(id, locale.toLanguageApi()).toEventGql()
    }

    @QueryMapping
    fun getEventFiles(@Argument eventId: String): List<EventFileGQL> {
        return eventFileService.getAllByEventId(eventId)
            .map { it.toEventFileResponseApi().toEventFileGql() }
    }

    @SchemaMapping(typeName = "Event", field = "files")
    fun files(event: EventGQL): List<EventFileGQL> {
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
        return eventService.getFilteredEvents(input.toEventFilterApi(), locale.toLanguageApi()).toPageEventDataGql()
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











