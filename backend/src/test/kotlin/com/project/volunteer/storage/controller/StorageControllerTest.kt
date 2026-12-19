package com.project.volunteer.storage.controller

import com.project.volunteer.GlobalExceptionHandler
import com.project.volunteer.event.EventFile
import com.project.volunteer.event.EventFileType
import com.project.volunteer.event.service.EventFileService
import com.project.volunteer.storage.StorageNotFoundException
import com.project.volunteer.storage.service.StorageService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class StorageControllerTest {

    private val eventFileService: EventFileService = mock(EventFileService::class.java)
    private val storageService: StorageService = mock(StorageService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(StorageController(eventFileService, storageService))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    @Test
    fun downloadReturnsImageWithHeaders() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val eventFile = EventFile(
            id = "file-1",
            eventId = "event-1",
            type = EventFileType.COVER,
            storageFileId = "507f1f77bcf86cd799439011",
            originalName = "cover.png",
            contentType = "image/png",
            size = bytes.size.toLong(),
            index = 0
        )
        `when`(eventFileService.getById("file-1")).thenReturn(eventFile)
        `when`(storageService.load("507f1f77bcf86cd799439011")).thenReturn(ByteArrayResource(bytes))

        mockMvc.perform(get("/api/v1/files/file-1/content"))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.IMAGE_PNG))
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.size.toLong()))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, public"))
            .andExpect(
                header().string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "inline; filename=\"cover.png\"; filename*=UTF-8''cover.png"
                )
            )
            .andExpect(content().bytes(bytes))
    }

    @Test
    fun downloadReturns404WhenMetadataMissing() {
        `when`(eventFileService.getById("missing")).thenThrow(StorageNotFoundException("File not found: missing"))

        mockMvc.perform(get("/api/v1/files/missing/content"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun downloadReturns404WhenGridFsBlobMissing() {
        val eventFile = EventFile(
            id = "file-legacy",
            eventId = "event-1",
            type = EventFileType.COVER,
            storageFileId = "legacy-uuid:file",
            originalName = "cover.png",
            contentType = "image/png",
            size = 42,
            index = 0
        )
        `when`(eventFileService.getById("file-legacy")).thenReturn(eventFile)
        `when`(storageService.load("legacy-uuid:file"))
            .thenThrow(StorageNotFoundException("File not found: legacy-uuid:file"))

        mockMvc.perform(get("/api/v1/files/file-legacy/content"))
            .andExpect(status().isNotFound)
    }
}
