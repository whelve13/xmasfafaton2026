@file:Suppress("TooManyFunctions")

package com.project.volunteer.event

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.event.repository.EventRepositoryCustomImpl
import com.project.volunteer.graphql.model.CreateEventDetailsInputGQL
import com.project.volunteer.graphql.model.CreateEventInputGQL
import com.project.volunteer.graphql.model.CreateEventStatusGQL
import com.project.volunteer.graphql.model.EventCategoryGQL
import com.project.volunteer.graphql.model.EventDescriptionInputGQL
import com.project.volunteer.graphql.model.EventDetailsGQL
import com.project.volunteer.graphql.model.EventDressCodeGQL
import com.project.volunteer.graphql.model.EventGQL
import com.project.volunteer.graphql.model.EventStatusGQL
import com.project.volunteer.graphql.model.EventTitleInputGQL
import java.time.Instant
import com.project.volunteer.graphql.model.UpdateEventDetailsInputGQL
import com.project.volunteer.graphql.model.UpdateEventInputGQL
import com.project.volunteer.graphql.model.EventFileGQL
import com.project.volunteer.graphql.model.EventFileTypeGQL
import com.project.volunteer.graphql.model.EventFilterInputGQL
import com.project.volunteer.graphql.model.PagedEventDataGQL
import com.project.volunteer.graphql.model.UpdateEventStatusGQL
import kotlin.Int


fun Event.toEventApi(language: LanguageApi): EventApi {
    return EventApi(
        id = id ?: error(IllegalStateException("ID is null")),
        details = details.toEventDetailsApi(language),
        category = category.toEventCategoryApi(),
        storageFolderId = storageFolderId,
        status = status.toEventStatusApi(),
        createdAt = createdAt,
        createdBy = createdBy,
        lastModifiedAt = lastModifiedAt,
        lastModifiedBy = lastModifiedBy,
    )
}

fun EventDetails.toEventDetailsApi(language: LanguageApi): EventDetailsApi {
    return EventDetailsApi(
        title = title.translated(language),
        description = description.translated(language),
        startTime = startTime,
        endTime = endTime,
        location = location,
        nrVolunteers = nrVolunteers,
        contactPhone = contactPhone,
        contactEmail = contactEmail,
        dressCode = dressCode.toEventDressCodeApi(),
    )
}

fun CreateEventApi.toEntity(): Event {
    return Event(
        details = details.toEventDetails(),
        category = category.toEventCategory(),
        storageFolderId = storageFolderId,
        status = status.toEventStatus(),
        createdBy = createdBy,
        lastModifiedBy = createdBy
    )
}

fun CreateEventDetailsApi.toEventDetails(): EventDetails {
    return EventDetails(
        title = title.toEventTitle(),
        description = description.toEventDescription(),
        startTime = startTime,
        endTime = endTime,
        location = location,
        nrVolunteers = nrVolunteers,
        contactPhone = contactPhone,
        contactEmail = contactEmail,
        dressCode = dressCode.toEventDressCode(),
    )
}

fun UpdateEventInputGQL.toUpdateEventApi(): UpdateEventApi {
    return UpdateEventApi(
        details = details.toUpdateEventDetailsApi(),
        category = category.toEventCategoryApi(),
        status = status.toEventStatusApi()
    )
}

fun EventFilterInputGQL.toEventFilterApi(): EventFilterApi {
    return EventFilterApi(
        page = page,
        size = size,
        statuses = statuses?.map { it.toEventStatusApi() } ?: emptyList(),
        categories = categories?.map { it.toEventCategoryApi() } ?: emptyList()
    )
}

fun PagedEventDataApi.toPageEventDataGql(): PagedEventDataGQL {
    return PagedEventDataGQL(
        page,
        size,
        total,
        events.map { it.toEventGql() }
    )
}

fun UpdateEventDetailsInputGQL.toUpdateEventDetailsApi(): UpdateEventDetailsApi {
    return UpdateEventDetailsApi(
        title = title.toEventTitleApi(),
        description = description.toEventDescriptionApi(),
        startTime = Instant.parse(startTime),
        endTime = endTime?.let { Instant.parse(it) },
        location = location,
        nrVolunteers = nrVolunteers,
        contactPhone = contactPhone,
        contactEmail = contactEmail,
        dressCode = dressCode.toEventDressCodeApi()
    )
}

fun UpdateEventDetailsApi.toEventDetails(): EventDetails {
    return EventDetails(
        title = title.toEventTitle(),
        description = description.toEventDescription(),
        startTime = startTime,
        endTime = endTime,
        location = location,
        nrVolunteers = nrVolunteers,
        contactPhone = contactPhone,
        contactEmail = contactEmail,
        dressCode = dressCode.toEventDressCode()
    )
}

fun Event.toUpdatedEntity(input: UpdateEventApi, modifiedBy: String): Event {
    return this.copy(
        details = input.details.toEventDetails(),
        category = input.category.toEventCategory(),
        status = input.status.toEventStatus(),
        lastModifiedAt = Instant.now(),
        lastModifiedBy = modifiedBy
    )
}

fun Event.toApprovedEvent(userId: String): Event {
    val  statusHistory = this.statusHistory ?: listOf()

    return this.copy(
        status = EventStatus.PUBLISHED,
        lastModifiedBy = userId,
        lastModifiedAt = Instant.now(),
        statusHistory = statusHistory.plus(
            EventStatusHistory(
                status = this.status,
                actor = userId
            )
        ))
}

fun Event.toRejectedEvent(userId: String): Event {
    val  statusHistory = this.statusHistory ?: listOf()
    return this.copy(
        status = EventStatus.REJECTED,
        lastModifiedBy = userId,
        lastModifiedAt = Instant.now(),
        statusHistory = statusHistory.plus(
            EventStatusHistory(
                status = this.status,
                actor = userId
            )
        ))
}

fun EventTitleApi.toEventTitle(): EventTitle {
    return EventTitle(
        ro = ro,
        en = en,
        ru = ru
    )
}

fun EventDescriptionApi.toEventDescription(): EventDescription {
    return EventDescription(
        ro = ro,
        en = en,
        ru = ru
    )
}

fun EventStatus.toEventStatusApi(): EventStatusApi {
    return when (this) {
        EventStatus.DRAFT -> EventStatusApi.DRAFT
        EventStatus.PENDING_APPROVAL -> EventStatusApi.PENDING_APPROVAL
        EventStatus.PUBLISHED -> EventStatusApi.PUBLISHED
        EventStatus.APPLICATIONS_CLOSED -> EventStatusApi.APPLICATIONS_CLOSED
        EventStatus.FULL -> EventStatusApi.FULL
        EventStatus.IN_PROGRESS -> EventStatusApi.IN_PROGRESS
        EventStatus.COMPLETED -> EventStatusApi.COMPLETED
        EventStatus.CANCELLED -> EventStatusApi.CANCELLED
        EventStatus.POSTPONED -> EventStatusApi.POSTPONED
        EventStatus.REJECTED -> EventStatusApi.REJECTED
    }
}

@SuppressWarnings("CyclomaticComplexMethod")
fun EventCategory.toEventCategoryApi(): EventCategoryApi {
    return when (this) {
        EventCategory.SOCIAL -> EventCategoryApi.SOCIAL
        EventCategory.ANIMAL_CARE -> EventCategoryApi.ANIMAL_CARE
        EventCategory.CHILDREN_AND_YOUTH -> EventCategoryApi.CHILDREN_AND_YOUTH
        EventCategory.EDUCATION -> EventCategoryApi.EDUCATION
        EventCategory.ENVIRONMENT -> EventCategoryApi.ENVIRONMENT
        EventCategory.HEALTH -> EventCategoryApi.HEALTH
        EventCategory.DISABILITY_SUPPORT -> EventCategoryApi.DISABILITY_SUPPORT
        EventCategory.ELDERLY_CARE -> EventCategoryApi.ELDERLY_CARE
        EventCategory.DISASTER -> EventCategoryApi.DISASTER
        EventCategory.POVERTY -> EventCategoryApi.POVERTY
        EventCategory.CULTURE -> EventCategoryApi.CULTURE
        EventCategory.SPORT -> EventCategoryApi.SPORT
        EventCategory.FESTIVALS -> EventCategoryApi.FESTIVALS
        EventCategory.TECHNOLOGY -> EventCategoryApi.TECHNOLOGY
        EventCategory.BUSINESS -> EventCategoryApi.BUSINESS
        EventCategory.EMPLOYMENT -> EventCategoryApi.EMPLOYMENT
        EventCategory.SCIENCE -> EventCategoryApi.SCIENCE
        EventCategory.AGRICULTURE -> EventCategoryApi.AGRICULTURE
        EventCategory.CONSTRUCTION -> EventCategoryApi.CONSTRUCTION
        EventCategory.RELIGION -> EventCategoryApi.RELIGION
        EventCategory.HUMAN_RIGHTS -> EventCategoryApi.HUMAN_RIGHTS
        EventCategory.LEGAL -> EventCategoryApi.LEGAL
        EventCategory.SAFETY -> EventCategoryApi.SAFETY
        EventCategory.FAMILY -> EventCategoryApi.FAMILY
        EventCategory.LGBTQ_PLUS -> EventCategoryApi.LGBTQ_PLUS
        EventCategory.REFUGEE_SUPPORT -> EventCategoryApi.REFUGEE_SUPPORT
        EventCategory.INTERNATIONAL_VOLUNTEERING -> EventCategoryApi.INTERNATIONAL_VOLUNTEERING
        EventCategory.TOURISM -> EventCategoryApi.TOURISM
        EventCategory.HERITAGE -> EventCategoryApi.HERITAGE
        EventCategory.MEDIA -> EventCategoryApi.MEDIA
        EventCategory.GARDENING -> EventCategoryApi.GARDENING
        EventCategory.PEACE -> EventCategoryApi.PEACE
        EventCategory.ADDICTION_RECOVERY -> EventCategoryApi.ADDICTION_RECOVERY
        EventCategory.OTHER -> EventCategoryApi.OTHER
    }
}

fun EventStatusApi.toEventStatus(): EventStatus {
    return when (this) {
        EventStatusApi.DRAFT -> EventStatus.DRAFT
        EventStatusApi.PENDING_APPROVAL -> EventStatus.PENDING_APPROVAL
        EventStatusApi.PUBLISHED -> EventStatus.PUBLISHED
        EventStatusApi.APPLICATIONS_CLOSED -> EventStatus.APPLICATIONS_CLOSED
        EventStatusApi.FULL -> EventStatus.FULL
        EventStatusApi.IN_PROGRESS -> EventStatus.IN_PROGRESS
        EventStatusApi.COMPLETED -> EventStatus.COMPLETED
        EventStatusApi.CANCELLED -> EventStatus.CANCELLED
        EventStatusApi.POSTPONED -> EventStatus.POSTPONED
        EventStatusApi.REJECTED -> EventStatus.REJECTED
    }
}

@SuppressWarnings("CyclomaticComplexMethod")
fun EventCategoryApi.toEventCategory(): EventCategory {
    return when (this) {
        EventCategoryApi.SOCIAL -> EventCategory.SOCIAL
        EventCategoryApi.ANIMAL_CARE -> EventCategory.ANIMAL_CARE
        EventCategoryApi.CHILDREN_AND_YOUTH -> EventCategory.CHILDREN_AND_YOUTH
        EventCategoryApi.EDUCATION -> EventCategory.EDUCATION
        EventCategoryApi.ENVIRONMENT -> EventCategory.ENVIRONMENT
        EventCategoryApi.HEALTH -> EventCategory.HEALTH
        EventCategoryApi.DISABILITY_SUPPORT -> EventCategory.DISABILITY_SUPPORT
        EventCategoryApi.ELDERLY_CARE -> EventCategory.ELDERLY_CARE
        EventCategoryApi.DISASTER -> EventCategory.DISASTER
        EventCategoryApi.POVERTY -> EventCategory.POVERTY
        EventCategoryApi.CULTURE -> EventCategory.CULTURE
        EventCategoryApi.SPORT -> EventCategory.SPORT
        EventCategoryApi.FESTIVALS -> EventCategory.FESTIVALS
        EventCategoryApi.TECHNOLOGY -> EventCategory.TECHNOLOGY
        EventCategoryApi.BUSINESS -> EventCategory.BUSINESS
        EventCategoryApi.EMPLOYMENT -> EventCategory.EMPLOYMENT
        EventCategoryApi.SCIENCE -> EventCategory.SCIENCE
        EventCategoryApi.AGRICULTURE -> EventCategory.AGRICULTURE
        EventCategoryApi.CONSTRUCTION -> EventCategory.CONSTRUCTION
        EventCategoryApi.RELIGION -> EventCategory.RELIGION
        EventCategoryApi.HUMAN_RIGHTS -> EventCategory.HUMAN_RIGHTS
        EventCategoryApi.LEGAL -> EventCategory.LEGAL
        EventCategoryApi.SAFETY -> EventCategory.SAFETY
        EventCategoryApi.FAMILY -> EventCategory.FAMILY
        EventCategoryApi.LGBTQ_PLUS -> EventCategory.LGBTQ_PLUS
        EventCategoryApi.REFUGEE_SUPPORT -> EventCategory.REFUGEE_SUPPORT
        EventCategoryApi.INTERNATIONAL_VOLUNTEERING -> EventCategory.INTERNATIONAL_VOLUNTEERING
        EventCategoryApi.TOURISM -> EventCategory.TOURISM
        EventCategoryApi.HERITAGE -> EventCategory.HERITAGE
        EventCategoryApi.MEDIA -> EventCategory.MEDIA
        EventCategoryApi.GARDENING -> EventCategory.GARDENING
        EventCategoryApi.PEACE -> EventCategory.PEACE
        EventCategoryApi.ADDICTION_RECOVERY -> EventCategory.ADDICTION_RECOVERY
        EventCategoryApi.OTHER -> EventCategory.OTHER
    }
}

fun EventFile.toEventFileResponseApi(): EventFileApi {
    return EventFileApi(
        id = id ?: error(IllegalStateException("File id is null")),
        eventId = eventId,
        type = type.toEventFileTypeApi(),
        storageFileId = storageFileId,
        originalName = originalName,
        contentType = contentType,
        size = size,
        index = index,
        createdAt = createdAt,
    )
}

fun EventFileApi.toEventFileGql(): EventFileGQL {
    return EventFileGQL(
        id,
        eventId,
        type.toEventFileTypeGql(),
        storageFileId,
        originalName,
        contentType,
        size.toInt(),
        index,
        createdAt.toString()
    )
}

fun EventFileType.toEventFileTypeApi(): EventFileTypeApi {
    return when (this) {
        EventFileType.ATTACHMENT -> EventFileTypeApi.ATTACHMENT
        EventFileType.COVER -> EventFileTypeApi.COVER
        EventFileType.GALLERY -> EventFileTypeApi.GALLERY
    }
}

fun EventFileTypeApi.toEventFileTypeGql(): EventFileTypeGQL {
    return when (this) {
        EventFileTypeApi.COVER -> EventFileTypeGQL.COVER
        EventFileTypeApi.GALLERY -> EventFileTypeGQL.GALLERY
        EventFileTypeApi.ATTACHMENT -> EventFileTypeGQL.ATTACHMENT
    }
}

fun EventDressCode.toEventDressCodeApi(): EventDressCodeApi {
    return when (this) {
        EventDressCode.CASUAL -> EventDressCodeApi.CASUAL
        EventDressCode.FORMAL -> EventDressCodeApi.FORMAL
        EventDressCode.COSTUME -> EventDressCodeApi.COSTUME
    }
}

fun EventDressCodeApi.toEventDressCode(): EventDressCode {
    return when (this) {
        EventDressCodeApi.CASUAL -> EventDressCode.CASUAL
        EventDressCodeApi.FORMAL -> EventDressCode.FORMAL
        EventDressCodeApi.COSTUME -> EventDressCode.COSTUME
    }
}

fun CreateEventInputGQL.toCreateEventApi(createdBy: String): CreateEventApi {
    return CreateEventApi(
        details = details.toCreateEventDetailsApi(),
        category = category.toEventCategoryApi(),
        status = status.toEventStatusApi(),
        createdBy = createdBy,
    )
}

fun CreateEventDetailsInputGQL.toCreateEventDetailsApi(): CreateEventDetailsApi {
    return CreateEventDetailsApi(
        title = title.toEventTitleApi(),
        description = description.toEventDescriptionApi(),
        startTime = Instant.parse(startTime),
        endTime = endTime?.let { Instant.parse(it) },
        location = location,
        nrVolunteers = nrVolunteers,
        contactPhone = contactPhone,
        contactEmail = contactEmail,
        dressCode = dressCode.toEventDressCodeApi()
    )
}

fun EventTitleInputGQL.toEventTitleApi(): EventTitleApi =
    EventTitleApi(ro = ro, en = en, ru = ru)

fun EventDescriptionInputGQL.toEventDescriptionApi(): EventDescriptionApi =
    EventDescriptionApi(ro = ro, en = en, ru = ru)

fun EventApi.withoutContacts(): EventApi =
    copy(details = details.copy(contactPhone = null, contactEmail = null))

fun EventApi.toEventGql(): EventGQL {
    return EventGQL(
        id,
        details.toEventDetailsGql(),
        category.toEventCategoryGql(),
        storageFolderId,
        status.toEventStatusGql(),
        createdAt?.toString(),
        createdBy,
        lastModifiedAt?.toString(),
        lastModifiedBy,
        emptyList()
    )
}

fun EventDetailsApi.toEventDetailsGql(): EventDetailsGQL {
    return EventDetailsGQL(
        title,
        description,
        startTime.toString(),
        endTime?.toString(),
        location,
        nrVolunteers,
        contactPhone,
        contactEmail,
        dressCode.toEventDressCodeGql()
    )
}

fun EventDressCodeGQL.toEventDressCodeApi(): EventDressCodeApi {
    return when (this) {
        EventDressCodeGQL.CASUAL -> EventDressCodeApi.CASUAL
        EventDressCodeGQL.FORMAL -> EventDressCodeApi.FORMAL
        EventDressCodeGQL.COSTUME -> EventDressCodeApi.COSTUME
    }
}

fun EventDressCodeApi.toEventDressCodeGql(): EventDressCodeGQL {
    return when (this) {
        EventDressCodeApi.CASUAL -> EventDressCodeGQL.CASUAL
        EventDressCodeApi.FORMAL -> EventDressCodeGQL.FORMAL
        EventDressCodeApi.COSTUME -> EventDressCodeGQL.COSTUME
    }
}

fun EventStatusGQL.toEventStatusApi(): EventStatusApi {
    return when (this) {
        EventStatusGQL.DRAFT -> EventStatusApi.DRAFT
        EventStatusGQL.PENDING_APPROVAL -> EventStatusApi.PENDING_APPROVAL
        EventStatusGQL.PUBLISHED -> EventStatusApi.PUBLISHED
        EventStatusGQL.APPLICATIONS_CLOSED -> EventStatusApi.APPLICATIONS_CLOSED
        EventStatusGQL.FULL -> EventStatusApi.FULL
        EventStatusGQL.IN_PROGRESS -> EventStatusApi.IN_PROGRESS
        EventStatusGQL.COMPLETED -> EventStatusApi.COMPLETED
        EventStatusGQL.CANCELLED -> EventStatusApi.CANCELLED
        EventStatusGQL.POSTPONED -> EventStatusApi.POSTPONED
        EventStatusGQL.REJECTED -> EventStatusApi.REJECTED
    }
}

fun CreateEventStatusGQL.toEventStatusApi(): EventStatusApi {
    return when (this) {
        CreateEventStatusGQL.PENDING_APPROVAL -> EventStatusApi.PENDING_APPROVAL
        CreateEventStatusGQL.DRAFT -> EventStatusApi.DRAFT
    }
}

fun UpdateEventStatusGQL.toEventStatusApi(): EventStatusApi {
    return when (this) {
        UpdateEventStatusGQL.PENDING_APPROVAL -> EventStatusApi.PENDING_APPROVAL
        UpdateEventStatusGQL.DRAFT -> EventStatusApi.DRAFT
        UpdateEventStatusGQL.PUBLISHED -> EventStatusApi.PUBLISHED
        UpdateEventStatusGQL.REJECTED -> EventStatusApi.REJECTED
    }
}

fun EventStatusApi.toEventStatusGql(): EventStatusGQL {
    return when (this) {
        EventStatusApi.DRAFT -> EventStatusGQL.DRAFT
        EventStatusApi.PENDING_APPROVAL -> EventStatusGQL.PENDING_APPROVAL
        EventStatusApi.PUBLISHED -> EventStatusGQL.PUBLISHED
        EventStatusApi.APPLICATIONS_CLOSED -> EventStatusGQL.APPLICATIONS_CLOSED
        EventStatusApi.FULL -> EventStatusGQL.FULL
        EventStatusApi.IN_PROGRESS -> EventStatusGQL.IN_PROGRESS
        EventStatusApi.COMPLETED -> EventStatusGQL.COMPLETED
        EventStatusApi.CANCELLED -> EventStatusGQL.CANCELLED
        EventStatusApi.POSTPONED -> EventStatusGQL.POSTPONED
        EventStatusApi.REJECTED -> EventStatusGQL.REJECTED
    }
}

@SuppressWarnings("CyclomaticComplexMethod")
fun EventCategoryApi.toEventCategoryGql(): EventCategoryGQL {
    return when (this) {
        EventCategoryApi.SOCIAL -> EventCategoryGQL.SOCIAL
        EventCategoryApi.ANIMAL_CARE -> EventCategoryGQL.ANIMAL_CARE
        EventCategoryApi.CHILDREN_AND_YOUTH -> EventCategoryGQL.CHILDREN_AND_YOUTH
        EventCategoryApi.EDUCATION -> EventCategoryGQL.EDUCATION
        EventCategoryApi.ENVIRONMENT -> EventCategoryGQL.ENVIRONMENT
        EventCategoryApi.HEALTH -> EventCategoryGQL.HEALTH
        EventCategoryApi.DISABILITY_SUPPORT -> EventCategoryGQL.DISABILITY_SUPPORT
        EventCategoryApi.ELDERLY_CARE -> EventCategoryGQL.ELDERLY_CARE
        EventCategoryApi.DISASTER -> EventCategoryGQL.DISASTER
        EventCategoryApi.POVERTY -> EventCategoryGQL.POVERTY
        EventCategoryApi.CULTURE -> EventCategoryGQL.CULTURE
        EventCategoryApi.SPORT -> EventCategoryGQL.SPORT
        EventCategoryApi.FESTIVALS -> EventCategoryGQL.FESTIVALS
        EventCategoryApi.TECHNOLOGY -> EventCategoryGQL.TECHNOLOGY
        EventCategoryApi.BUSINESS -> EventCategoryGQL.BUSINESS
        EventCategoryApi.EMPLOYMENT -> EventCategoryGQL.EMPLOYMENT
        EventCategoryApi.SCIENCE -> EventCategoryGQL.SCIENCE
        EventCategoryApi.AGRICULTURE -> EventCategoryGQL.AGRICULTURE
        EventCategoryApi.CONSTRUCTION -> EventCategoryGQL.CONSTRUCTION
        EventCategoryApi.RELIGION -> EventCategoryGQL.RELIGION
        EventCategoryApi.HUMAN_RIGHTS -> EventCategoryGQL.HUMAN_RIGHTS
        EventCategoryApi.LEGAL -> EventCategoryGQL.LEGAL
        EventCategoryApi.SAFETY -> EventCategoryGQL.SAFETY
        EventCategoryApi.FAMILY -> EventCategoryGQL.FAMILY
        EventCategoryApi.LGBTQ_PLUS -> EventCategoryGQL.LGBTQ_PLUS
        EventCategoryApi.REFUGEE_SUPPORT -> EventCategoryGQL.REFUGEE_SUPPORT
        EventCategoryApi.INTERNATIONAL_VOLUNTEERING -> EventCategoryGQL.INTERNATIONAL_VOLUNTEERING
        EventCategoryApi.TOURISM -> EventCategoryGQL.TOURISM
        EventCategoryApi.HERITAGE -> EventCategoryGQL.HERITAGE
        EventCategoryApi.MEDIA -> EventCategoryGQL.MEDIA
        EventCategoryApi.GARDENING -> EventCategoryGQL.GARDENING
        EventCategoryApi.PEACE -> EventCategoryGQL.PEACE
        EventCategoryApi.ADDICTION_RECOVERY -> EventCategoryGQL.ADDICTION_RECOVERY
        EventCategoryApi.OTHER -> EventCategoryGQL.OTHER
    }
}

@SuppressWarnings("CyclomaticComplexMethod")
fun EventCategoryGQL.toEventCategoryApi(): EventCategoryApi {
    return when (this) {
        EventCategoryGQL.SOCIAL -> EventCategoryApi.SOCIAL
        EventCategoryGQL.ANIMAL_CARE -> EventCategoryApi.ANIMAL_CARE
        EventCategoryGQL.CHILDREN_AND_YOUTH -> EventCategoryApi.CHILDREN_AND_YOUTH
        EventCategoryGQL.EDUCATION -> EventCategoryApi.EDUCATION
        EventCategoryGQL.ENVIRONMENT -> EventCategoryApi.ENVIRONMENT
        EventCategoryGQL.HEALTH -> EventCategoryApi.HEALTH
        EventCategoryGQL.DISABILITY_SUPPORT -> EventCategoryApi.DISABILITY_SUPPORT
        EventCategoryGQL.ELDERLY_CARE -> EventCategoryApi.ELDERLY_CARE
        EventCategoryGQL.DISASTER -> EventCategoryApi.DISASTER
        EventCategoryGQL.POVERTY -> EventCategoryApi.POVERTY
        EventCategoryGQL.CULTURE -> EventCategoryApi.CULTURE
        EventCategoryGQL.SPORT -> EventCategoryApi.SPORT
        EventCategoryGQL.FESTIVALS -> EventCategoryApi.FESTIVALS
        EventCategoryGQL.TECHNOLOGY -> EventCategoryApi.TECHNOLOGY
        EventCategoryGQL.BUSINESS -> EventCategoryApi.BUSINESS
        EventCategoryGQL.EMPLOYMENT -> EventCategoryApi.EMPLOYMENT
        EventCategoryGQL.SCIENCE -> EventCategoryApi.SCIENCE
        EventCategoryGQL.AGRICULTURE -> EventCategoryApi.AGRICULTURE
        EventCategoryGQL.CONSTRUCTION -> EventCategoryApi.CONSTRUCTION
        EventCategoryGQL.RELIGION -> EventCategoryApi.RELIGION
        EventCategoryGQL.HUMAN_RIGHTS -> EventCategoryApi.HUMAN_RIGHTS
        EventCategoryGQL.LEGAL -> EventCategoryApi.LEGAL
        EventCategoryGQL.SAFETY -> EventCategoryApi.SAFETY
        EventCategoryGQL.FAMILY -> EventCategoryApi.FAMILY
        EventCategoryGQL.LGBTQ_PLUS -> EventCategoryApi.LGBTQ_PLUS
        EventCategoryGQL.REFUGEE_SUPPORT -> EventCategoryApi.REFUGEE_SUPPORT
        EventCategoryGQL.INTERNATIONAL_VOLUNTEERING -> EventCategoryApi.INTERNATIONAL_VOLUNTEERING
        EventCategoryGQL.TOURISM -> EventCategoryApi.TOURISM
        EventCategoryGQL.HERITAGE -> EventCategoryApi.HERITAGE
        EventCategoryGQL.MEDIA -> EventCategoryApi.MEDIA
        EventCategoryGQL.GARDENING -> EventCategoryApi.GARDENING
        EventCategoryGQL.PEACE -> EventCategoryApi.PEACE
        EventCategoryGQL.ADDICTION_RECOVERY -> EventCategoryApi.ADDICTION_RECOVERY
        EventCategoryGQL.OTHER -> EventCategoryApi.OTHER
    }
}

fun EventRepositoryCustomImpl.EventAggregationResult.toPagedEventDataApi(
    size: Int,
    page: Int,
    language: LanguageApi
): PagedEventDataApi {
    return PagedEventDataApi(
        events = events.map { it.toEventApi(language) },
        page = page,
        size = size,
        total = total,
    )
}
