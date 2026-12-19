package com.project.volunteer.users.service

import com.project.volunteer.BusinessException
import com.project.volunteer.ErrorCode
import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.notification.service.OtpGenerator
import com.project.volunteer.users.CreateUserApi
import com.project.volunteer.users.CreateUserRoleApi
import com.project.volunteer.users.LoginResponseApi
import com.project.volunteer.users.LoginUserApi
import com.project.volunteer.users.RegistrationConfirmationApi
import com.project.volunteer.users.TooManyOtpAttemptsException
import com.project.volunteer.users.UpdatePasswordApi
import com.project.volunteer.users.UpdateUserApi
import com.project.volunteer.users.User
import com.project.volunteer.users.UserApi
import com.project.volunteer.users.UserConflictException
import com.project.volunteer.users.UserInvalidCredentialsException
import com.project.volunteer.users.UserInvalidOtpStateException
import com.project.volunteer.users.UserLoginTwoFactorEvent
import com.project.volunteer.users.UserNotFoundException
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import com.project.volunteer.users.toPasswordResetRequestedUser
import com.project.volunteer.users.toPasswordUpdatedUser
import com.project.volunteer.users.toSuspendedUser
import com.project.volunteer.users.toUpdatedUser
import com.project.volunteer.users.toUser
import com.project.volunteer.users.toUserApi
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.http.HttpStatus
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
@SuppressWarnings("TooManyFunctions")
class UserServiceImpl(
    private val userRepository: UserRepository,
    private val mongoTemplate: MongoTemplate,
    private val passwordEncoder: PasswordEncoder,
    private val otpGenerator: OtpGenerator,
    private val emailService: EmailService,
    private val eventPublisher: ApplicationEventPublisher
) : UserService {

    companion object {
        private val REGISTRATION_VALIDITY = Duration.ofDays(1)
        private val LOGIN_TOKEN_VALIDITY = Duration.ofMinutes(5)
        private const val LOGIN_TOKEN_BYTES = 32
        private const val MAX_OTP_ATTEMPTS = 5
        private const val TEMP_PASSWORD_LENGTH = 10
        private val CHAR_POOL: List<Char> = ('a'..'z') + ('A'..'Z') + ('0'..'9')
        private val SECURE_RANDOM = SecureRandom()
    }

    override fun getAll(): List<UserApi> {
        return userRepository.findAll()
            .map { it.toUserApi() }
    }

    override fun getById(id: String): UserApi {
        return getUserById(id).toUserApi()
    }

    override fun getByEmail(email: String): UserApi {
        return getUserByEmail(email).toUserApi()
    }

    override fun create(input: CreateUserApi): UserApi {
        val email = input.email.trim().lowercase()
        throwingExistsByEmail(email)
        return userRepository.save(input.toUser(passwordEncoder)).toUserApi()
    }

    override fun selfRegister(
        input: CreateUserApi,
        language: LanguageApi
    ): UserApi {
        if (input.role == CreateUserRoleApi.MODERATOR) {
            throw BusinessException(
                message = "Moderator accounts cannot be self-registered",
                status = HttpStatus.FORBIDDEN,
                errorCode = ErrorCode.E400_001.value
            )
        }

        val email = input.email.trim().lowercase()

        checkSelfRegistration(email)

        val otp = otpGenerator.generate()

        val user = input.toUser(passwordEncoder, true, otp)

        val savedUser = userRepository.save(user)

        emailService.sendRegistrationEmail(
            to = savedUser.email,
            firstName = savedUser.firstName,
            otp = otp,
            language = language
        )

        return savedUser.toUserApi()
    }

    override fun validateRegistrationOtp(
        email: String,
        otp: String
    ): UserApi {
        val user = verifyRegistrationOtp(email, otp)
        return activateUser(user)
    }

    override fun confirmRegistrationOtp(
        email: String,
        otp: String
    ): RegistrationConfirmationApi {
        val user = verifyRegistrationOtp(email, otp)
        val rawLoginToken = generateLoginToken()
        val now = Instant.now()
        val activatedUser = user.copy(
            status = UserStatus.ACTIVE,
            registrationOtpHash = null,
            registrationExpiresAt = null,
            registrationOtpAttempts = 0,
            registrationLoginTokenHash = hashToken(rawLoginToken),
            registrationLoginTokenExpiresAt = now.plus(LOGIN_TOKEN_VALIDITY),
            updatedAt = now
        )
        return RegistrationConfirmationApi(
            user = userRepository.save(activatedUser).toUserApi(),
            loginToken = rawLoginToken
        )
    }

    override fun consumeLoginToken(token: String): UserApi {
        if (token.isBlank()) {
            throw UserInvalidCredentialsException("Invalid or expired login token")
        }
        val query = Query.query(
            Criteria.where("registrationLoginTokenHash").`is`(hashToken(token.trim()))
                .and("registrationLoginTokenExpiresAt").gt(Instant.now())
                .and("status").`is`(UserStatus.ACTIVE)
        )
        val update = Update()
            .unset("registrationLoginTokenHash")
            .unset("registrationLoginTokenExpiresAt")
            .set("updatedAt", Instant.now())
        val user = mongoTemplate.findAndModify(
            query,
            update,
            FindAndModifyOptions.options().returnNew(true),
            User::class.java
        ) ?: throw UserInvalidCredentialsException("Invalid or expired login token")
        return user.toUserApi()
    }

    private fun verifyRegistrationOtp(email: String, otp: String): User {
        val user = getInactiveUserByEmail(email)

        validateRegistrationExpiration(user)
        validateOtpAttempts(user)

        val otpHash = getRegistrationOtpHash(user)

        if (!passwordEncoder.matches(otp, otpHash)) {
            handleInvalidOtp(user)
        }

        return user
    }

    private fun generateLoginToken(): String {
        val bytes = ByteArray(LOGIN_TOKEN_BYTES)
        SECURE_RANDOM.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun hashToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    override fun resendRegistrationOtp(
        email: String,
        language: LanguageApi
    ) {

        val normalizedEmail = email.trim().lowercase()

        val user = getInactiveUserByEmail(normalizedEmail)

        val otp = otpGenerator.generate()

        val updatedUser = user.copy(
            registrationOtpHash =
                passwordEncoder.encode(otp),
            registrationExpiresAt =
                Instant.now().plus(REGISTRATION_VALIDITY),
            registrationOtpAttempts = 0,
            updatedAt = Instant.now()
        )

        userRepository.save(updatedUser)

        emailService.sendRegistrationEmail(
            to = updatedUser.email,
            firstName = updatedUser.firstName,
            otp = otp,
            language = language
        )
    }

    override fun requestPasswordReset(email: String) {
        val user = getUserByEmail(email)
        val tempPassword = generateTemporaryPassword()

        val updatedUser = user.toPasswordResetRequestedUser(
            temporaryPasswordHash = passwordEncoder.encode(tempPassword)
                ?: error(IllegalStateException("Failed to encode password"))
        )
        userRepository.save(updatedUser)

        emailService.sendPasswordResetEmail(
            to = user.email,
            firstName = user.firstName,
            temporaryPassword = tempPassword,
            language = user.language
        )
    }

    override fun updatePassword(input: UpdatePasswordApi): UserApi {
        val user = getUserById(input.userId)

        if (!passwordEncoder.matches(input.currentPassword, user.passwordHash)) {
            throw UserInvalidCredentialsException("Invalid password")
        }

        val updatedUser = user.toPasswordUpdatedUser(
            newPasswordHash = passwordEncoder.encode(input.newPassword)
                ?: error(IllegalStateException("Failed to encode password"))
        )
        return userRepository.save(updatedUser).toUserApi()
    }

    private fun generateTemporaryPassword(): String {
        val random = SecureRandom()
        return (1..TEMP_PASSWORD_LENGTH)
            .map { CHAR_POOL[random.nextInt(CHAR_POOL.size)] }
            .joinToString("")
    }

    override fun update(
        id: String,
        input: UpdateUserApi,
    ): UserApi {
        val user = getUserById(id)
        val updatedUser = user.toUpdatedUser(input)

        return userRepository.save(updatedUser).toUserApi()
    }

    override fun update(input: UpdateUserApi): UserApi {
        val authenticatedUser = SecurityContextHolder.getContext().authentication as Principal

        val user = getUserById(authenticatedUser.userId)
        val updatedUser = user.toUpdatedUser(input)

        return userRepository.save(updatedUser).toUserApi()    }

    override fun suspend(
        id: String,
        suspendedUntil: Instant,
    ): UserApi {
        val user = getUserById(id)

        val suspendedUser = user.toSuspendedUser(suspendedUntil)

        return userRepository.save(suspendedUser).toUserApi()
    }

    override fun delete(id: String): Boolean {
        if (!userRepository.existsById(id)) {
            return false
        }

        userRepository.deleteById(id)
        return true
    }


    override fun isEmailRegistered(email: String): Boolean {
        return userRepository.existsByEmail(email.trim().lowercase())
    }

    private fun getUserById(id: String): User {
        return userRepository.findById(id)
            .orElseThrow {
                UserNotFoundException(id)
            }
    }

    private fun getUserByEmail(email: String): User {
        val email = email.trim().lowercase()

        return userRepository.findByEmail(email)
            .orElseThrow {
                UserNotFoundException(email)
            }
    }

    private fun checkSelfRegistration(email: String) {
        userRepository.findByEmail(email).ifPresent { existing ->
            if (existing.status == UserStatus.INACTIVE && existing.hasPendingRegistration()) {
                throw BusinessException(
                    message = "Email verification required",
                    status = HttpStatus.CONFLICT,
                    errorCode = ErrorCode.E409_005.value
                )
            }
            throw UserConflictException("User with email $email already exists")
        }
    }

    private fun User.hasPendingRegistration() = !registrationOtpHash.isNullOrBlank() && registrationExpiresAt != null

    private fun getInactiveUserByEmail(email: String): User {
        val email = email.trim().lowercase()

        return userRepository.findByEmailAndStatus(email)
            .filter { it.hasPendingRegistration() }
            .orElseThrow {
                UserNotFoundException(email)
            }
    }

    private fun throwingExistsByEmail(email: String) {
        if (userRepository.existsByEmail(email)) {
            throw UserConflictException(
                "User with email $email already exists"
            )
        }
    }

    private fun validateRegistrationExpiration(user: User) {
        val expiresAt = user.registrationExpiresAt
            ?: throw UserInvalidOtpStateException()

        if (Instant.now().isAfter(expiresAt)) {
            userRepository.delete(user)
            throw UserInvalidOtpStateException()
        }
    }

    private fun validateOtpAttempts(user: User) {
        if (user.registrationOtpAttempts >= MAX_OTP_ATTEMPTS) {
            throw TooManyOtpAttemptsException()
        }
    }

    private fun getRegistrationOtpHash(user: User): String {
        return user.registrationOtpHash
            ?: throw UserInvalidOtpStateException()
    }

    private fun handleInvalidOtp(user: User): Nothing {
        userRepository.save(
            user.copy(
                registrationOtpAttempts =
                    user.registrationOtpAttempts + 1
            )
        )

        throw UserInvalidOtpStateException()
    }

    private fun activateUser(user: User): UserApi {
        val activatedUser = user.copy(
            status = UserStatus.ACTIVE,
            registrationOtpHash = null,
            registrationExpiresAt = null,
            registrationOtpAttempts = 0,
            updatedAt = Instant.now()
        )

        return userRepository.save(activatedUser)
            .toUserApi()
    }

    override fun login(input: LoginUserApi): LoginResponseApi {
        val user = getUserByEmail(input.email)
        if (!passwordEncoder.matches(input.password, user.passwordHash)) {
            throw UserInvalidCredentialsException()
        }
        return LoginResponseApi(requires2Fa = false, email = user.email, user = user.toUserApi())
    }

    override fun getByEmailForAuth(email: String): UserApi {
        return getUserByEmail(email).toUserApi()
    }

    override fun verifyPassword(userId: String, rawPassword: String): Boolean {
        val user = getUserById(userId)
        return passwordEncoder.matches(rawPassword, user.passwordHash)
    }

    override fun setTwoFactorEnabled(userId: String, enabled: Boolean): UserApi {
        val user = getUserById(userId)
        val updatedUser = user.copy(
            twoFactorEnabled = enabled,
            updatedAt = Instant.now()
        )
        return userRepository.save(updatedUser).toUserApi()
    }
}
