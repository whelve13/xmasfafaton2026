package com.project.volunteer.users.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.users.CreateUserApi
import com.project.volunteer.users.LoginResponseApi
import com.project.volunteer.users.LoginUserApi
import com.project.volunteer.users.RegistrationConfirmationApi
import com.project.volunteer.users.UpdatePasswordApi
import com.project.volunteer.users.UpdateUserApi
import com.project.volunteer.users.UserApi
import java.time.Instant
import java.util.Locale
import org.springframework.security.access.prepost.PreAuthorize


@SuppressWarnings("TooManyFunctions")
interface UserService {

    @PreAuthorize("hasRole('ADMIN')")
    fun getAll(): List<UserApi>

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun getById(id: String): UserApi

    @PreAuthorize("hasRole('ADMIN')")
    fun getByEmail(email: String): UserApi

    @PreAuthorize("hasRole('ADMIN')")
    fun create(input: CreateUserApi): UserApi

    @PreAuthorize("hasAnyRole('ADMIN')")
    fun update(
        id: String,
        input: UpdateUserApi,
    ): UserApi

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun update(
        input: UpdateUserApi,
    ): UserApi

    @PreAuthorize("hasRole('ADMIN')")
    fun suspend(
        id: String,
        suspendedUntil: Instant,
    ): UserApi

    @PreAuthorize("hasRole('ADMIN')")
    fun delete(id: String): Boolean

    //    Unprotected services
    fun selfRegister(input: CreateUserApi, language: LanguageApi): UserApi

    fun validateRegistrationOtp(
        email: String,
        otp: String
    ): UserApi

    fun confirmRegistrationOtp(
        email: String,
        otp: String
    ): RegistrationConfirmationApi

    fun consumeLoginToken(token: String): UserApi

    fun resendRegistrationOtp(
        email: String,
        language: LanguageApi
    )

    fun login(input: LoginUserApi): LoginResponseApi

    fun isEmailRegistered(email: String): Boolean

    fun requestPasswordReset(email: String)

    fun updatePassword(input: UpdatePasswordApi): UserApi

    fun getByEmailForAuth(email: String): UserApi

    fun verifyPassword(userId: String, rawPassword: String): Boolean

    fun setTwoFactorEnabled(userId: String, enabled: Boolean): UserApi
}
