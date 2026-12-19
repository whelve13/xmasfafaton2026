package com.project.volunteer.event.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.event.EventConflictException
import com.project.volunteer.event.EventFile
import com.project.volunteer.event.EventFileType
import com.project.volunteer.event.EventNotFoundException
import com.project.volunteer.event.rejectSignupSheets
import com.project.volunteer.event.repository.EventFileRepository
import com.project.volunteer.storage.StorageNotFoundException
import com.project.volunteer.storage.service.StorageService
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile

@Service
class EventFileServiceImpl(
    private val eventFileRepository: EventFileRepository,
    private val storageService: StorageService,
    private val eventService: EventService
) : EventFileService {

    companion object {
        private const val MAX_COVER_COUNT = 1
        private const val MAX_GALLERY_COUNT = 3
        private const val MAX_ATTACHMENT_COUNT = 2
    }

    override fun getById(id: String): EventFile {
        return eventFileRepository.findById(id)
            .orElseThrow {
                StorageNotFoundException("File not found: $id")
            }
    }

    override fun getAllByEventId(eventId: String): List<EventFile> {
        return eventFileRepository.findAllByEventId(eventId)
    }

    @SuppressWarnings("TooGenericExceptionCaught")
    override fun upload(
        eventId: String,
        type: EventFileType,
        index: Int,
        file: MultipartFile,
        language: LanguageApi
    ): EventFile {

        rejectSignupSheets(listOf(file))
        val event = eventService.getById(eventId, language)
        requireOwnerOrAdmin(event.createdBy)
        validateFileLimit(eventId, type)

        val folderId = event.storageFolderId
            ?: throw StorageNotFoundException("Storage folder not found for event: $eventId")

        val uploaded = storageService.upload(file = file, folderId = folderId)

        return try {
            eventFileRepository.save(
                EventFile(
                    eventId = eventId,
                    type = type,
                    storageFileId = uploaded.fileId,
                    originalName = uploaded.name,
                    contentType = uploaded.contentType,
                    size = uploaded.size,
                    index = index
                )
            )
        } catch (exception: Exception) {
            runCatching {
                storageService.delete(uploaded.fileId)
            }
            throw exception
        }
    }

    @SuppressWarnings("TooGenericExceptionCaught")
    override fun uploadBatch(
        eventId: String,
        type: EventFileType,
        files: List<MultipartFile>,
        language: LanguageApi
    ): List<EventFile> {
        if (files.isEmpty()) return emptyList()

        rejectSignupSheets(files)
        val event = eventService.getById(eventId, language)
        requireOwnerOrAdmin(event.createdBy)
        validateFileLimit(eventId, type, files.size)

        val folderId = event.storageFolderId
            ?: throw StorageNotFoundException("Storage folder not found for event: $eventId")

        val existingFiles = eventFileRepository.findAllByEventId(eventId).filter { it.type == type }
        val startIndex = if (existingFiles.isEmpty()) 0 else (existingFiles.maxOf { it.index } + 1)

        val uploadedFileIds = mutableListOf<String>()
        val savedFiles = mutableListOf<EventFile>()

        return try {
            files.forEachIndexed { i, file ->
                val uploaded = storageService.upload(file = file, folderId = folderId)
                uploadedFileIds.add(uploaded.fileId)

                val saved = eventFileRepository.save(
                    EventFile(
                        eventId = eventId,
                        type = type,
                        storageFileId = uploaded.fileId,
                        originalName = uploaded.name,
                        contentType = uploaded.contentType,
                        size = uploaded.size,
                        index = startIndex + i
                    )
                )
                savedFiles.add(saved)
            }
            savedFiles
        } catch (exception: Exception) {
            uploadedFileIds.forEach { fileId ->
                runCatching { storageService.delete(fileId) }
            }
            savedFiles.forEach { saved ->
                runCatching { eventFileRepository.delete(saved) }
            }
            throw exception
        }
    }

    override fun delete(eventId: String, fileId: String) {
        requireOwnerOrAdmin(ownerOf(eventId))
        val file = eventFileRepository.findByIdAndEventId(fileId, eventId)
            ?: throw EventNotFoundException("File not found: $fileId for event: $eventId")

        runCatching {
            storageService.delete(file.storageFileId)
        }
        eventFileRepository.delete(file)
    }

    private fun validateFileLimit(
        eventId: String,
        type: EventFileType,
        incomingCount: Int = 1
    ) {
        val maxAllowed = when (type) {
            EventFileType.COVER -> MAX_COVER_COUNT
            EventFileType.GALLERY -> MAX_GALLERY_COUNT
            EventFileType.ATTACHMENT -> MAX_ATTACHMENT_COUNT
        }

        val currentCount = eventFileRepository.countByEventIdAndType(eventId, type)
        if (currentCount + incomingCount > maxAllowed) {
            throw EventConflictException(
                "Maximum limit of $maxAllowed file(s) reached for type $type"
            )
        }

    }
    override fun deleteBatch(eventId: String, fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        requireOwnerOrAdmin(ownerOf(eventId))
        val files = eventFileRepository.findAllById(fileIds)
            .filter { it.eventId == eventId }
        files.forEach { file ->
            runCatching {
                storageService.delete(file.storageFileId)
            }
        }
        eventFileRepository.deleteAll(files)
    }

    private fun ownerOf(eventId: String): String? =
        eventService.getById(eventId, LanguageApi.RO).createdBy

    private fun requireOwnerOrAdmin(ownerId: String?) {
        val auth = SecurityContextHolder.getContext().authentication
        val roles = auth?.authorities.orEmpty().map { it.authority }
        val allowed = auth != null && auth.isAuthenticated && (
            "ROLE_ADMIN" in roles ||
                ("ROLE_NGO" in roles || "ROLE_MODERATOR" in roles) && ownerId != null && auth.name == ownerId
            )
        if (!allowed) throw AccessDeniedException("Access denied")
    }
}
