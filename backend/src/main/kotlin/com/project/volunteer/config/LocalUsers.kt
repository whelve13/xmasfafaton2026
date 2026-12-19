package com.project.volunteer.config

import com.project.volunteer.users.User
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import java.time.Instant
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component

@Component
@Profile("local")
class LocalUsers(private val users: UserRepository, private val encoder: PasswordEncoder) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        for (role in UserRole.entries) {
            val email = "${role.name.lowercase()}@example.test"
            if (users.existsByEmail(email)) continue
            users.save(User(
                firstName = "Demo", lastName = role.name, email = email,
                passwordHash = requireNotNull(encoder.encode("Volunteer123!")),
                phoneNumber = "+1202555010${role.ordinal}", role = role,
                status = UserStatus.ACTIVE, createdAt = Instant.now(), language = LanguageApi.EN
            ))
        }
        val secondVolunteer = "volunteer2@example.test"
        if (!users.existsByEmail(secondVolunteer)) {
            users.save(User(
                firstName = "Volunteer", lastName = "Two", email = secondVolunteer,
                passwordHash = requireNotNull(encoder.encode("Volunteer123!")),
                phoneNumber = "+12025550109", role = UserRole.VOLUNTEER,
                status = UserStatus.ACTIVE, createdAt = Instant.now(), language = LanguageApi.EN
            ))
        }
    }
}
