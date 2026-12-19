package com.project.volunteer.users

import com.project.volunteer.users.controller.UserGraphQlController
import com.project.volunteer.users.service.UserService
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import org.mockito.Mockito
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder

class UserAccessTest {
    private val service = Mockito.mock(UserService::class.java)
    private val controller = UserGraphQlController(service)

    private fun signIn(id: String, vararg roles: String) {
        SecurityContextHolder.getContext().authentication = TestingAuthenticationToken(id, "x", *roles)
    }

    @AfterTest fun clear() = SecurityContextHolder.clearContext()

    @Test fun nobodyReadsAnotherUsersProfile() {
        for (role in listOf("ROLE_VOLUNTEER", "ROLE_NGO", "ROLE_MODERATOR")) {
            signIn("me", role)
            assertFailsWith<AccessDeniedException> { controller.getUserById("someone-else") }
        }
        Mockito.verifyNoInteractions(service)
    }

    @Test fun anonymousCannotReadAnyProfile() {
        SecurityContextHolder.clearContext()
        assertFailsWith<AccessDeniedException> { controller.getUserById("me") }
        Mockito.verifyNoInteractions(service)
    }

    @Test fun ownProfileAndAdminStillWork() {
        val api = Mockito.mock(UserApi::class.java)
        Mockito.`when`(service.getById("me")).thenReturn(api)
        Mockito.`when`(service.getById("other")).thenReturn(api)
        signIn("me", "ROLE_VOLUNTEER")
        runCatching { controller.getUserById("me") }.exceptionOrNull().let { assert(it !is AccessDeniedException) }
        signIn("boss", "ROLE_ADMIN")
        runCatching { controller.getUserById("other") }.exceptionOrNull().let { assert(it !is AccessDeniedException) }
        Mockito.verify(service).getById("me")
        Mockito.verify(service).getById("other")
    }
}
