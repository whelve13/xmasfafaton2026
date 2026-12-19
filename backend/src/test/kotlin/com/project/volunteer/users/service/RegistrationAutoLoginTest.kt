package com.project.volunteer.users.service

import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.notification.service.OtpGenerator
import com.project.volunteer.users.User
import com.project.volunteer.users.UserInvalidCredentialsException
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import java.security.MessageDigest
import java.time.Instant
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.core.io.ClassPathResource
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

class RegistrationAutoLoginTest {
    private val encoder = BCryptPasswordEncoder()
    private val userRepository = mock(UserRepository::class.java)
    private val mongoTemplate = mock(MongoTemplate::class.java)
    private val service = UserServiceImpl(
        userRepository = userRepository,
        mongoTemplate = mongoTemplate,
        passwordEncoder = encoder,
        otpGenerator = mock(OtpGenerator::class.java),
        emailService = mock(EmailService::class.java),
        eventPublisher = mock(ApplicationEventPublisher::class.java)
    )

    private fun inactiveUser(email: String, otp: String) = User(
        id = "u-1",
        firstName = "Ana",
        lastName = "Test",
        email = email,
        passwordHash = encoder.encode("Secret123!")!!,
        phoneNumber = "+37360000000",
        role = UserRole.VOLUNTEER,
        status = UserStatus.INACTIVE,
        createdAt = Instant.now(),
        registrationOtpHash = encoder.encode(otp),
        registrationExpiresAt = Instant.now().plusSeconds(3600),
        registrationOtpAttempts = 0
    )

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Test
    fun confirmRegistrationOtpActivatesUserAndStoresHashedToken() {
        val pending = inactiveUser("ana@example.test", "123456")
        `when`(userRepository.findByEmailAndStatus("ana@example.test", UserStatus.INACTIVE))
            .thenReturn(Optional.of(pending))
        `when`(userRepository.save(any(User::class.java))).thenAnswer { it.arguments[0] as User }

        val confirmation = service.confirmRegistrationOtp("  Ana@Example.Test ", "123456")

        assertEquals(UserStatus.ACTIVE, confirmation.user.status.name.let(UserStatus::valueOf))
        assertTrue(confirmation.loginToken.length >= 32)

        val savedCaptor = ArgumentCaptor.forClass(User::class.java)
        verify(userRepository).save(savedCaptor.capture())
        val saved = savedCaptor.value
        assertEquals(UserStatus.ACTIVE, saved.status)
        assertNull(saved.registrationOtpHash)
        assertNull(saved.registrationExpiresAt)
        assertEquals(0, saved.registrationOtpAttempts)
        assertNotEquals(confirmation.loginToken, saved.registrationLoginTokenHash)
        assertEquals(sha256(confirmation.loginToken), saved.registrationLoginTokenHash)
        assertNotNull(saved.registrationLoginTokenExpiresAt)
        assertTrue(saved.registrationLoginTokenExpiresAt.isAfter(Instant.now()))
    }

    @Test
    fun consumeLoginTokenRejectsBlankAndMissingTokens() {
        assertFailsWith<UserInvalidCredentialsException> {
            service.consumeLoginToken("   ")
        }
        verifyNoInteractions(mongoTemplate)

        `when`(
            mongoTemplate.findAndModify(
                any(Query::class.java),
                any(Update::class.java),
                any(FindAndModifyOptions::class.java),
                any<Class<User>>()
            )
        ).thenReturn(null)

        assertFailsWith<UserInvalidCredentialsException> {
            service.consumeLoginToken("expired-or-used-token")
        }
    }

    @Test
    fun consumeLoginTokenMatchesHashActiveStatusAndUnsetsFields() {
        val rawToken = "sample-one-time-token"
        val activeUser = inactiveUser("ana@example.test", "123456").copy(
            status = UserStatus.ACTIVE,
            registrationOtpHash = null,
            registrationExpiresAt = null
        )
        val queryCaptor = ArgumentCaptor.forClass(Query::class.java)
        val updateCaptor = ArgumentCaptor.forClass(Update::class.java)

        `when`(
            mongoTemplate.findAndModify(
                queryCaptor.capture(),
                updateCaptor.capture(),
                any(FindAndModifyOptions::class.java),
                any<Class<User>>()
            )
        ).thenReturn(activeUser)

        val consumed = service.consumeLoginToken(rawToken)
        assertEquals("ana@example.test", consumed.email)

        val queryDoc = queryCaptor.value.queryObject
        assertEquals(sha256(rawToken), queryDoc["registrationLoginTokenHash"])
        assertEquals(UserStatus.ACTIVE, queryDoc["status"])
        assertNotNull(queryDoc["registrationLoginTokenExpiresAt"])

        val unsetDoc = updateCaptor.value.updateObject.get("\$unset", Map::class.java)
        assertNotNull(unsetDoc)
        assertTrue(unsetDoc.containsKey("registrationLoginTokenHash"))
        assertTrue(unsetDoc.containsKey("registrationLoginTokenExpiresAt"))
    }

    @Test
    fun prodConfigGrantsKeycloakServiceRole() {
        val prodYaml = ClassPathResource("application-prod.yml").inputStream.bufferedReader().readText()
        assertTrue(
            prodYaml.contains("KEYCLOAK_SERVICE"),
            "application-prod.yml must grant KEYCLOAK_SERVICE role to the keycloak Basic account"
        )
    }
}
