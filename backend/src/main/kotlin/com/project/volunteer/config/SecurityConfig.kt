package com.project.volunteer.config

import com.project.volunteer.config.jwt.CustomJwtConverter
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.http.HttpMethod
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
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { csrf -> csrf.disable() }
            .cors { }
            .authorizeHttpRequests { auth ->
                auth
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
                        "/api/v1/public/schedule/*"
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
        environment: Environment,
        passwordEncoder: PasswordEncoder
    ): UserDetailsService {

        val credentials = Binder.get(environment)
            .bind("users.credentials", Bindable.listOf(Map::class.java))
            .orElse(emptyList()) ?: emptyList()

        val userDetailsList = credentials.map { userMap ->
            val username = userMap["username"] as? String ?: ""
            val rawPassword = userMap["password"] as? String ?: ""

            val roles = when (val rawRoles = userMap["roles"]) {
                is List<*> -> rawRoles.mapNotNull { it?.toString() }
                is String -> rawRoles.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }

            User.builder()
                .username(username)
                .password(passwordEncoder.encode(rawPassword))
                .roles(*roles.toTypedArray())
                .build()
        }

        return InMemoryUserDetailsManager(userDetailsList)
    }
}
