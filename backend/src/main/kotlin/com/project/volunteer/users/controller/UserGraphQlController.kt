package com.project.volunteer.users.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.config.toLanguageApi
import com.project.volunteer.graphql.model.CreateUserInputGQL
import com.project.volunteer.graphql.model.RegistrationConfirmationGQL
import com.project.volunteer.graphql.model.UpdateUserInputGQL
import com.project.volunteer.graphql.model.UpdateUserPreferencesInputGQL
import com.project.volunteer.graphql.model.UserGQL
import com.project.volunteer.users.UserApi
import com.project.volunteer.users.service.UserService
import com.project.volunteer.users.toCreateUserApi
import com.project.volunteer.users.toLanguageApi
import com.project.volunteer.users.toUpdateUserApi
import com.project.volunteer.users.toUserGql
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import java.time.Instant
import java.util.Locale
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping

internal fun requireSelfOrAdmin(id: String) {
    val auth = SecurityContextHolder.getContext().authentication
    val admin = auth?.authorities.orEmpty().any { it.authority == "ROLE_ADMIN" }
    if (auth == null || !(admin || auth.name == id)) throw AccessDeniedException("Access denied")
}

@Controller
@SuppressWarnings("TooManyFunctions")
class UserGraphQlController(
    private val userService: UserService
) {

    @QueryMapping
    fun getAllUsers(): List<UserGQL> {
        return userService.getAll().map { it.toUserGql() }
    }

    // Phone and email stay private: a caller reads their own profile (getCurrentUser) or is an admin.
    @QueryMapping
    fun getUserById(@Argument id: String): UserGQL {
        requireSelfOrAdmin(id)
        return userService.getById(id).toUserGql()
    }

    @QueryMapping
    fun getCurrentUser(principal: Principal): UserApi {
        return userService.getById(principal.userId)
    }

    @QueryMapping
    fun isEmailRegistered(@Argument("email") email: String): Boolean {
        return userService.isEmailRegistered(email)
    }

    @MutationMapping
    fun createUser(
        @Argument input: CreateUserInputGQL,
        locale: Locale
    ): UserGQL {
        val preferredLanguage = input.language?.toLanguageApi() ?: locale.toLanguageApi()
        val createApi = input.toCreateUserApi().copy(language = preferredLanguage)
        return userService.selfRegister(createApi, preferredLanguage).toUserGql()
    }

    @MutationMapping
    fun validateRegistrationOtp(
        @Argument email: String,
        @Argument otp: String
    ): UserGQL {
        return userService
            .validateRegistrationOtp(
                email = email,
                otp = otp
            )
            .toUserGql()
    }

    @MutationMapping
    fun confirmRegistrationOtp(
        @Argument email: String,
        @Argument otp: String
    ): RegistrationConfirmationGQL {
        val confirmation = userService.confirmRegistrationOtp(
            email = email,
            otp = otp
        )
        return RegistrationConfirmationGQL(
            confirmation.user.toUserGql(),
            confirmation.loginToken
        )
    }

    @MutationMapping
    fun resendRegistrationOtp(
        @Argument email: String,
        locale: Locale
    ): Boolean {
        userService.resendRegistrationOtp(email, locale.toLanguageApi())
        return true
    }

    @MutationMapping
    fun updateUser(
        @Argument input: UpdateUserInputGQL
    ): UserGQL {
        return userService.update(
            input = input.toUpdateUserApi()
        ).toUserGql()
    }

    @MutationMapping
    fun updateUserPreferences(
        @Argument input: UpdateUserPreferencesInputGQL
    ): UserGQL {
        return userService.update(
            input = input.toUpdateUserApi()
        ).toUserGql()
    }

    @MutationMapping
    fun suspendUser(
        @Argument id: String,
        @Argument suspendedUntil: String
    ): UserGQL {
        return userService.suspend(
            id = id,
            suspendedUntil = Instant.parse(suspendedUntil)
        ).toUserGql()
    }

    @MutationMapping
    fun deleteUser(
        @Argument id: String
    ): Boolean {
        return userService.delete(id)
    }
}

