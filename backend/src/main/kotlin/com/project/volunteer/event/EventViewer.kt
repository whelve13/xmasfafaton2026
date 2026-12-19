package com.project.volunteer.event

import org.springframework.security.core.context.SecurityContextHolder

/** Who may read an event: everyone sees published events, only the owner, moderators and admins see the rest. */
data class EventViewer(val userId: String?, val privileged: Boolean) {
    fun canSee(status: String, createdBy: String?): Boolean =
        privileged || status in PUBLIC_STATUSES || (userId != null && userId == createdBy)

    fun canSee(event: EventApi): Boolean = canSee(event.status.name, event.createdBy)

    companion object {
        val PUBLIC_STATUSES: Set<String> = EventStatusApi.entries
            .map { it.name }
            .toSet() - setOf(
            EventStatusApi.DRAFT.name,
            EventStatusApi.PENDING_APPROVAL.name,
            EventStatusApi.REJECTED.name
        )

        fun current(): EventViewer {
            val auth = SecurityContextHolder.getContext().authentication
            val signedIn = auth != null && auth.isAuthenticated && auth.name != "anonymousUser"
            val roles = auth?.authorities.orEmpty().map { it.authority }
            return EventViewer(
                userId = if (signedIn) auth.name else null,
                privileged = signedIn && ("ROLE_ADMIN" in roles || "ROLE_MODERATOR" in roles)
            )
        }
    }
}
