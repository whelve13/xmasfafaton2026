package com.project.volunteer.config

import com.project.volunteer.config.jwt.CustomJwtConverter
import jakarta.servlet.DispatcherType
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.http.HttpMethod
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
class SecurityConfig {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        userDetailsService: UserDetailsService
    ): SecurityFilterChain {
        val serviceAuthProvider = DaoAuthenticationProvider(userDetailsService).apply {
            setPasswordEncoder(serviceAccountPasswordEncoder())
        }
        http
            .authenticationProvider(serviceAuthProvider)
            .csrf { csrf -> csrf.disable() }
            .cors { }
            .authorizeHttpRequests { auth ->
                auth
                    .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                    .requestMatchers(
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/actuator/**"
                    ).permitAll()
                    .requestMatchers("/graphql/public")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/files/**",
                        "/api/v1/public/email-assets/**",
                        "/api/v1/public/schedule/*",
                        "/api/v1/public/profiles/*",
                        "/api/v1/public/profiles/*/projects/*"
                    ).permitAll()

                    // Secure endpoints by role or allow any authenticated user
                    .requestMatchers("/graphql").authenticated()
                    // Keycloak federation routes: dedicated service account only
                    .requestMatchers("/api/v1/users/**").hasRole("KEYCLOAK_SERVICE")
                    .requestMatchers("/api/v1/**").authenticated()

                    .anyRequest().authenticated()
            }
            .httpBasic(Customizer.withDefaults())
            .oauth2ResourceServer { oauth2 ->
                oauth2.jwt { jwt ->
                    jwt.jwtAuthenticationConverter(customJwtConverter())
                }
            }

        return http.build()
    }

    @Bean
    open fun corsConfigurationSource(): UrlBasedCorsConfigurationSource {
        val configuration = CorsConfiguration().apply {
            allowedOrigins = listOf("*")
            allowedMethods = listOf("*")
            allowedHeaders = listOf("*")
        }

        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }

    @Bean
    fun customJwtConverter(): CustomJwtConverter {
        return CustomJwtConverter()
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder {
        return BCryptPasswordEncoder()
    }

    @Bean
    fun userDetailsService(
        environment: Environment
    ): UserDetailsService {

        val credentials = Binder.get(environment)
            .bind("users.credentials", Bindable.listOf(Map::class.java))
            .orElse(emptyList()) ?: emptyList()

        val encoder = serviceAccountPasswordEncoder()
        val userDetailsList = credentials.map { userMap ->
            val username = userMap["username"] as? String ?: ""
            val rawPassword = userMap["password"] as? String ?: ""

            val roles = when (val rawRoles = userMap["roles"]) {
                is List<*> -> rawRoles.mapNotNull { it?.toString() }
                is Map<*, *> -> rawRoles.values.mapNotNull { it?.toString() }
                is String -> rawRoles.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }

            User.builder()
                .username(username)
                .password(encoder.encode(rawPassword))
                .roles(*roles.toTypedArray())
                .build()
        }

        return InMemoryUserDetailsManager(userDetailsList)
    }

    /**
     * Fast salted SHA-256 encoder for in-memory Basic-auth service accounts (e.g. Keycloak).
     * Avoids running BCrypt on every Keycloak-to-backend call while keeping BCrypt for user passwords.
     */
    private fun serviceAccountPasswordEncoder(): PasswordEncoder = FastServicePasswordEncoder()

    internal class FastServicePasswordEncoder : PasswordEncoder {
        private val random = SecureRandom()

        override fun encode(rawPassword: CharSequence?): String {
            requireNotNull(rawPassword) { "Password must not be null" }
            val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
            val digest = hash(salt, rawPassword)
            val b64 = Base64.getEncoder()
            return "${b64.encodeToString(salt)}:${b64.encodeToString(digest)}"
        }

        override fun matches(rawPassword: CharSequence?, encodedPassword: String?): Boolean {
            val parts = if (rawPassword != null && !encodedPassword.isNullOrBlank()) {
                encodedPassword.split(':', limit = 2)
            } else {
                emptyList()
            }
            return parts.size == 2 && runCatching {
                val b64 = Base64.getDecoder()
                val salt = b64.decode(parts[0])
                val expected = b64.decode(parts[1])
                MessageDigest.isEqual(hash(salt, rawPassword!!), expected)
            }.getOrDefault(false)
        }

        private fun hash(salt: ByteArray, rawPassword: CharSequence): ByteArray =
            MessageDigest.getInstance("SHA-256").run {
                update(salt)
                digest(rawPassword.toString().toByteArray(Charsets.UTF_8))
            }

        private companion object {
            const val SALT_BYTES = 16
        }
    }
}
