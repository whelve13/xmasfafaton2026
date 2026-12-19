package com.project.volunteer.event.repository

import com.project.volunteer.event.EventFilterApi
import com.project.volunteer.event.repository.EventRepositoryCustomImpl.EventAggregationResult

interface EventRepositoryCustom {
    fun findByFilter(filter: EventFilterApi): EventAggregationResult
}
