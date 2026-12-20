package com.project.volunteer.shifts.intake

import com.project.volunteer.config.jwt.Principal
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.multipart.support.MissingServletRequestPartException

@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class IntakeController(private val service: ImportService) {

    private fun actor(principal: java.security.Principal?): String =
        (principal as? Principal)?.userId
            ?: throw IntakeError("LOGIN", "Autentificați-vă.", java.net.HttpURLConnection.HTTP_UNAUTHORIZED)

    @PostMapping("/preview", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun preview(
        @PathVariable eventId: String,
        @RequestPart volunteers: MultipartFile,
        @RequestPart shifts: MultipartFile,
        principal: java.security.Principal?
    ): ResponseEntity<IntakePreview> {
        val id = actor(principal)
        if (volunteers.size > MAX_BYTES || shifts.size > MAX_BYTES) invalid("Limita este de 1 MB per fișier.")
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.preview(eventId, id, volunteers.bytes, shifts.bytes))
    }

    @PostMapping("/import", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun commit(@PathVariable eventId: String, @RequestBody request: CommitRequest,
        principal: java.security.Principal?) =
        service.commit(eventId, actor(principal), request)

    @GetMapping("/roster-data")
    fun rosterData(@PathVariable eventId: String, principal: java.security.Principal?) =
        ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.currentPeople(eventId, actor(principal)))

    @GetMapping("/imported-shifts")
    fun importedShifts(@PathVariable eventId: String, principal: java.security.Principal?) =
        ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.currentShifts(eventId, actor(principal)))

    @PutMapping("/roster-data", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun updateRosterData(
        @PathVariable eventId: String,
        @RequestBody request: UpdateRosterRequest,
        principal: java.security.Principal?
    ) = ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(service.updateRoster(eventId, actor(principal), request))

    @PostMapping("/preview/{previewId}/ai-suggest")
    fun suggestWithAi(
        @PathVariable eventId: String,
        @PathVariable previewId: String,
        principal: java.security.Principal?
    ): ResponseEntity<AiSuggestResponse> = ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(service.suggestAvailability(eventId, actor(principal), previewId))

    // Problems found in this organizer's own preview. Contains no names, contacts, ages, notes or raw answers.
    @GetMapping("/preview/{previewId}/issues.csv")
    fun issues(@PathVariable eventId: String, @PathVariable previewId: String,
        principal: java.security.Principal?): ResponseEntity<ByteArray> {
        val csv = service.issuesReport(eventId, actor(principal), previewId)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("probleme-import.csv").build().toString())
            .header("X-Content-Type-Options", "nosniff")
            .body(csv)
    }

    @ExceptionHandler(IntakeError::class)
    fun problem(error: IntakeError) = ResponseEntity.status(error.status)
        .body(buildMap<String, Any> {
            put("code", error.code)
            put("message", error.message)
            error.revision?.let { put("revision", it) }
        })

    @ExceptionHandler(MissingServletRequestPartException::class, HttpMessageNotReadableException::class)
    fun malformed() = ResponseEntity.badRequest().body(mapOf(
        "code" to "INVALID_INPUT", "message" to "Verificați ambele fișiere și formatul corecțiilor."
    ))
}
