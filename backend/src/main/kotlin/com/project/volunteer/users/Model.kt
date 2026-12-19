package com.project.volunteer.users

import com.project.volunteer.event.EventCategoryApi
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import com.project.volunteer.config.LanguageApi

const val MAX_BIOGRAPHY_LENGTH = 1000

@Schema(name = "User")
data class UserApi(
    val id: String,
    val firstName: String,
    val lastName: String,
    val email: String,
    val phoneNumber: String,
    val role: UserRoleApi,
    val status: UserStatusApi,
    val createdAt: Instant,
    val updatedAt: Instant? = null,
    val eventCategoryPreferences: List<EventCategoryApi>? = null,
    val suspendedUntil: Instant? = null,
    val language: LanguageApi = LanguageApi.RO,
    val notificationsEnabled: Boolean = true,
    val forceResetPassword: Boolean = false,
    val twoFactorEnabled: Boolean = false,
    val biography: String? = null
)

@Schema(name = "UserRole", enumAsRef = true)
enum class UserRoleApi {
    ADMIN,
    MODERATOR,
    NGO,
    VOLUNTEER
}

@Schema(name = "CreateUserRole", enumAsRef = true)
enum class CreateUserRoleApi {
    MODERATOR,
    NGO,
    VOLUNTEER
}

@Schema(name = "UserStatus", enumAsRef = true)
enum class UserStatusApi {
    ACTIVE,
    INACTIVE,
    SUSPENDED,
}

@Schema(name = "CreateUser")
data class CreateUserApi(
    @field:NotBlank
    val firstName: String,
    @field:NotBlank
    val lastName: String,
    @field:Email
    @field:NotBlank
    val email: String,
    @field:Size(min = 8)
    val password: String,
    @field:NotBlank
    val phoneNumber: String,
    val role: CreateUserRoleApi,
    val eventCategoryPreferences: List<EventCategoryApi>? = null,
    val companyName: String? = null,
    val language: LanguageApi = LanguageApi.RO,
    val notificationsEnabled: Boolean = true,
    @field:Size(max = MAX_BIOGRAPHY_LENGTH)
    val biography: String? = null
)

@Schema(name = "LoginUser")
data class LoginUserApi(
    @field:Email
    @field:NotBlank
    val email: String,

    @field:NotBlank
    val password: String
)

@Schema(name = "UpdateUser")
data class UpdateUserApi(
    val firstName: String? = null,
    val lastName: String? = null,
    val phoneNumber: String? = null,
    val eventCategoryPreferences: List<EventCategoryApi>? = null,
    val companyName: String? = null,
    val language: LanguageApi? = null,
    val notificationsEnabled: Boolean? = null,
    @field:Size(max = MAX_BIOGRAPHY_LENGTH)
    val biography: String? = null,
    val twoFactorEnabled: Boolean? = null
)

@Schema(name = "ValidateRegistrationOtp")
data class ValidateRegistrationOtpApi(
    val email: String,
    val otp: String
)

@Schema(name = "ResetPassword")
data class ResetPasswordApi(
    @field:Email
    @field:NotBlank
    val email: String
)
@Schema(name = "UpdatePassword")
data class UpdatePasswordApi(
    @field:NotBlank
    val userId: String,
    @field:NotBlank
    val currentPassword: String,
    @field:NotBlank
    @field:Size(min = 8, message = "Password must be at least 8 characters")
    val newPassword: String
)

@Schema(name = "LoginResponse")
data class LoginResponseApi(
    val requires2Fa: Boolean,
    val email: String,
    val user: UserApi? = null
)

@Schema(name = "RegistrationConfirmation")
data class RegistrationConfirmationApi(
    val user: UserApi,
    val loginToken: String
)

@Schema(name = "ConsumeLoginToken")
data class ConsumeLoginTokenApi(
    @field:NotBlank
    val token: String
)

data class UserLoginTwoFactorEvent(
    val user: UserApi
)


