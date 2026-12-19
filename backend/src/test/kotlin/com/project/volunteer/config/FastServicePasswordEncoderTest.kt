package com.project.volunteer.config

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FastServicePasswordEncoderTest {
    private val encoder = SecurityConfig.FastServicePasswordEncoder()

    @Test
    fun encodesWithRandomSaltAndMatchesConstantTime() {
        val first = encoder.encode("super-secret-service-password")
        val second = encoder.encode("super-secret-service-password")

        assertNotEquals(first, second)
        assertFalse(first.startsWith("\$2"))
        assertTrue(encoder.matches("super-secret-service-password", first))
        assertTrue(encoder.matches("super-secret-service-password", second))
        assertFalse(encoder.matches("wrong-password", first))
        assertFalse(encoder.matches("super-secret-service-password", "malformed"))
        assertFalse(encoder.matches(null, first))
    }
}
