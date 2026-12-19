package com.project.volunteer.users.service

import com.project.volunteer.BusinessException
import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.SecurityConfig
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.notification.service.OtpGenerator
import com.project.volunteer.users.CreateUserApi
import com.project.volunteer.users.CreateUserRoleApi
import com.project.volunteer.users.User
import com.project.volunteer.users.UserInvalidCredentialsException
import com.project.volunteer.users.UserNotFoundException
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
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.context.ApplicationEventPublisher
import org.springframework.core.io.ClassPathResource
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.mock.env.MockEnvironment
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
    fun repeatedSignupResumesOnlyPendingRegistrationsAndKeepsTheOriginalCode() {
        val pending = inactiveUser("ana@example.test", "123456")
        val input = CreateUserApi(
            "Ana", "Test", pending.email, "Secret123!", "+37360000000", CreateUserRoleApi.VOLUNTEER
        )
        for ((account, code) in listOf(
            pending to "409-005",
            pending.copy(status = UserStatus.ACTIVE) to "409-001",
            pending.copy(registrationOtpHash = null, registrationExpiresAt = null) to "409-001"
        )) {
            `when`(userRepository.findByEmail(input.email)).thenReturn(Optional.of(account))
            val error = assertFailsWith<BusinessException> { service.selfRegister(input, LanguageApi.RO) }
            assertEquals(code, error.errorCode)
        }
        verify(userRepository, org.mockito.Mockito.never()).save(any(User::class.java))
    }

    @Test
    fun resendDoesNotStartRegistrationForDisabledAccounts() {
        val disabled = inactiveUser("ana@example.test", "123456").copy(
            registrationOtpHash = null,
            registrationExpiresAt = null
        )
        `when`(userRepository.findByEmailAndStatus(disabled.email, UserStatus.INACTIVE))
            .thenReturn(Optional.of(disabled))
        assertFailsWith<UserNotFoundException> {
            service.resendRegistrationOtp(disabled.email, LanguageApi.RO)
        }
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
        val env = MockEnvironment()
            .withProperty("KC_SERVICE_PASSWORD", "test-pass")
            .withProperty("MONGODB_URI", "mongodb://localhost:27017/test")
            .withProperty("KC_ISSUER_URI", "http://localhost:8080/realms/volunteer")
        YamlPropertySourceLoader()
            .load("application-prod", ClassPathResource("application-prod.yml"))
            .forEach { env.propertySources.addLast(it) }

        val authorities = SecurityConfig().userDetailsService(env)
            .loadUserByUsername("keycloak")
            .authorities
            .map { it.authority }
            .toSet()

        assertTrue(
            authorities.containsAll(setOf("ROLE_ADMIN", "ROLE_KEYCLOAK_SERVICE")),
            "Expected ROLE_ADMIN and ROLE_KEYCLOAK_SERVICE, got: $authorities"
        )
    }

    @Test
    fun userDetailsServiceParsesYamlListRoles() {
        val env = MockEnvironment()
            .withProperty("users.credentials[0].username", "keycloak")
            .withProperty("users.credentials[0].password", "test-pass")
            .withProperty("users.credentials[0].roles[0]", "ADMIN")
            .withProperty("users.credentials[0].roles[1]", "KEYCLOAK_SERVICE")

        val authorities = SecurityConfig().userDetailsService(env)
            .loadUserByUsername("keycloak")
            .authorities
            .map { it.authority }
            .toSet()

        assertTrue(
            authorities.containsAll(setOf("ROLE_ADMIN", "ROLE_KEYCLOAK_SERVICE")),
            "Expected ROLE_ADMIN and ROLE_KEYCLOAK_SERVICE from YAML list, got: $authorities"
        )
    }
}
