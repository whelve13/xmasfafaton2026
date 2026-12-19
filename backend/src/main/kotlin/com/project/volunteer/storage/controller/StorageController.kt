package com.project.volunteer.storage.controller

import com.project.volunteer.event.service.EventFileService
import com.project.volunteer.storage.service.StorageService
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/files")
class StorageController(
    private val eventFileService: EventFileService,
    private val storageService: StorageService
) {

    @GetMapping("/{id}/content")
    fun download(
        @PathVariable id: String
    ): ResponseEntity<Resource> {

        val file = eventFileService.getById(id)
        val resource = storageService.load(file.storageFileId)
        val mediaType = runCatching { MediaType.parseMediaType(file.contentType) }
            .getOrDefault(MediaType.APPLICATION_OCTET_STREAM)
        val contentLength = runCatching { resource.contentLength() }
            .getOrNull()
            ?.takeIf { it >= 0 }
            ?: file.size

        return ResponseEntity.ok()
            .contentType(mediaType)
            .contentLength(contentLength)
            .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline()
                    .filename(
                        file.originalName,
                        StandardCharsets.UTF_8
                    )
                    .build()
                    .toString()
            )
            .body(resource)
    }

    @PostMapping(
        "/test-upload",
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE]
    )
    fun testUpload(
        @RequestParam("file") file: MultipartFile
    ): ResponseEntity<Any> {

        val rootFolderId = storageService.getOrCreateRootFolderId()

        val uploadedFile = storageService.upload(
            file = file,
            folderId = rootFolderId
        )

        return ResponseEntity.ok(uploadedFile)
    }
}
