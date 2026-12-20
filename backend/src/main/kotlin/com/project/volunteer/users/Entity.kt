package com.project.volunteer.users

import com.project.volunteer.event.EventCategory
import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document
import com.project.volunteer.config.LanguageApi

@Document("users")
data class User(
    @Id
    val id: String? = null,
    val firstName: String,
    val lastName: String,
    @Indexed(unique = true)
    val email: String,
    val passwordHash: String,
    val phoneNumber: String,
    val role: UserRole,
    val status: UserStatus,
    val createdAt: Instant,
    val updatedAt: Instant? = null,
    val eventCategoryPreferences: List<EventCategory>? = null,
    val companyName: String? = null,
    val biography: String? = null,
    val suspendedUntil: Instant? = null,
    val registrationOtpHash: String? = null,
    @Indexed(expireAfter = "0s")
    val registrationExpiresAt: Instant? = null,
    val registrationOtpAttempts: Int = 0,
    @Indexed(sparse = true)
    val registrationLoginTokenHash: String? = null,
    val registrationLoginTokenExpiresAt: Instant? = null,
    val forceResetPassword: Boolean = false,
    val language: LanguageApi = LanguageApi.RO,
    val notificationsEnabled: Boolean = true,
    val twoFactorEnabled: Boolean = false,
    val publicProfileVisible: Boolean = true
)

enum class UserRole {
    ADMIN,
    MODERATOR,
    NGO,
    VOLUNTEER
}

enum class UserStatus {
    ACTIVE,
    INACTIVE,
    SUSPENDED,
}
