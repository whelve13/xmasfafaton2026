package com.project.volunteer.event.repository

import com.project.volunteer.event.EventFile
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository
import com.project.volunteer.event.EventFileType

@Repository
interface EventFileRepository : MongoRepository<EventFile, String> {
    fun findAllByEventId(eventId: String): List<EventFile>
    fun findByIdAndEventId(id: String, eventId: String): EventFile?
    fun countByEventIdAndType(eventId: String, type: EventFileType): Long
}
