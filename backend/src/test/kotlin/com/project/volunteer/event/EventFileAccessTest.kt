package com.project.volunteer.event

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.event.repository.EventFileRepository
import com.project.volunteer.event.service.EventFileServiceImpl
import com.project.volunteer.event.service.EventService
import com.project.volunteer.storage.service.StorageService
import java.util.Optional
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder

class EventFileAccessTest {
    private val repo = mock(EventFileRepository::class.java)
    private val storage = mock(StorageService::class.java)
    private val events = mock(EventService::class.java)
    private val service = EventFileServiceImpl(repo, storage, events)

    init {
        val event = EventApi(
            id = "e1",
            details = mock(EventDetailsApi::class.java),
            category = EventCategoryApi.values().first(),
            status = EventStatusApi.values().first(),
            createdBy = "owner",
            lastModifiedBy = "owner"
        )
        Mockito.`when`(events.getById("e1", LanguageApi.RO)).thenReturn(event)
        Mockito.`when`(repo.findByIdAndEventId("f1", "e1")).thenReturn(null)
    }

    private fun signIn(id: String, vararg roles: String) {
        SecurityContextHolder.getContext().authentication = TestingAuthenticationToken(id, "x", *roles)
    }

    @AfterTest fun clear() = SecurityContextHolder.clearContext()

    @Test fun otherUsersCannotDeleteFiles() {
        for (role in listOf("ROLE_NGO", "ROLE_MODERATOR", "ROLE_VOLUNTEER")) {
            signIn("intruder", role)
            assertFailsWith<AccessDeniedException> { service.delete("e1", "f1") }
            assertFailsWith<AccessDeniedException> { service.deleteBatch("e1", listOf("f1")) }
        }
        Mockito.verifyNoInteractions(storage)
    }

    @Test fun volunteerOwnerAndAnonymousAreRejected() {
        signIn("owner", "ROLE_VOLUNTEER")
        assertFailsWith<AccessDeniedException> { service.delete("e1", "f1") }
        SecurityContextHolder.clearContext()
        assertFailsWith<AccessDeniedException> { service.delete("e1", "f1") }
    }

    @Test fun ownerNgoPassesTheOwnershipCheck() {
        signIn("owner", "ROLE_NGO")
        val failure = runCatching { service.delete("e1", "f1") }.exceptionOrNull()
        assert(failure !is AccessDeniedException)
    }
}
