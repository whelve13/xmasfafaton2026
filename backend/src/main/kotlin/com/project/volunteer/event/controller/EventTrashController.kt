package com.project.volunteer.event.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.event.EventStatus
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.repository.UserRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.security.Principal as JavaPrincipal

private const val TRASH_RETENTION_DAYS = 30L
private const val DAILY_CLEANUP_MS = 86_400_000L

@RestController
@RequestMapping("/api/v1/events")
class EventTrashController(
    private val events: EventRepository,
    private val users: UserRepository
) {
    private val log = LoggerFactory.getLogger(EventTrashController::class.java)

    private fun actorId(principal: JavaPrincipal?): String =
        (principal as? Principal)?.userId
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required.")

    private fun loadAuthorizedEvent(eventId: String, actor: String) =
        events.findById(eventId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found.")
        }.also { event ->
            val user = users.findById(actor).orElse(null)
            val isOwner = event.createdBy == actor
            val isAdminOrMod = user?.role == UserRole.ADMIN || user?.role == UserRole.MODERATOR
            if (!isOwner && !isAdminOrMod) {
                throw ResponseStatusException(HttpStatus.FORBIDDEN, "Not allowed to modify this event.")
            }
        }

    @PostMapping("/{eventId}/trash")
    fun moveToTrash(@PathVariable eventId: String, principal: JavaPrincipal?): ResponseEntity<Map<String, Any>> {
        val actor = actorId(principal)
        val event = loadAuthorizedEvent(eventId, actor)
        val now = Instant.now()
        events.save(
            event.copy(
                status = EventStatus.DRAFT,
                lastModifiedAt = now,
                lastModifiedBy = actor
            )
        )
        return ResponseEntity.ok(
            mapOf("id" to eventId, "status" to EventStatus.DRAFT.name, "trashedAt" to now.toString())
        )
    }

    @PostMapping("/{eventId}/recover")
    fun recover(@PathVariable eventId: String, principal: JavaPrincipal?): ResponseEntity<Map<String, Any>> {
        val actor = actorId(principal)
        val event = loadAuthorizedEvent(eventId, actor)
        val now = Instant.now()
        val restoredStatus = EventStatus.PUBLISHED
        events.save(
            event.copy(
                status = restoredStatus,
                lastModifiedAt = now,
                lastModifiedBy = actor
            )
        )
        return ResponseEntity.ok(mapOf("id" to eventId, "status" to restoredStatus.name))
    }

    @PostMapping("/{eventId}/unpublish")
    fun sendToModeration(@PathVariable eventId: String, principal: JavaPrincipal?): ResponseEntity<Map<String, Any>> {
        val actor = actorId(principal)
        val user = users.findById(actor).orElse(null)
        val isAdminOrMod = user?.role == UserRole.ADMIN || user?.role == UserRole.MODERATOR
        if (!isAdminOrMod) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only moderators can return an event to moderation.")
        }
        val event = events.findById(eventId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found.")
        }
        val now = Instant.now()
        events.save(
            event.copy(
                status = EventStatus.PENDING_APPROVAL,
                lastModifiedAt = now,
                lastModifiedBy = actor
            )
        )
        return ResponseEntity.ok(mapOf("id" to eventId, "status" to EventStatus.PENDING_APPROVAL.name))
    }

    @DeleteMapping("/{eventId}")
    fun deletePermanently(@PathVariable eventId: String, principal: JavaPrincipal?): ResponseEntity<Map<String, Any>> {
        val actor = actorId(principal)
        val event = loadAuthorizedEvent(eventId, actor)
        events.delete(event)
        return ResponseEntity.ok(mapOf("id" to eventId, "deleted" to true))
    }

    @Scheduled(fixedRate = DAILY_CLEANUP_MS)
    fun purgeExpiredDrafts() {
        val cutoff = Instant.now().minus(TRASH_RETENTION_DAYS, ChronoUnit.DAYS)
        val expired = events.findAll().filter { event ->
            event.status == EventStatus.DRAFT &&
                (event.lastModifiedAt ?: event.createdAt)?.isBefore(cutoff) == true
        }
        if (expired.isNotEmpty()) {
            events.deleteAll(expired)
            log.info("Purged {} expired draft/trashed events older than {} days.", expired.size, TRASH_RETENTION_DAYS)
        }
    }
}
