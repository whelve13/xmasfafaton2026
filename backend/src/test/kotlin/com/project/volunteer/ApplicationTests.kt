package com.project.volunteer

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

@SpringBootTest
@ActiveProfiles("ci")
class ApplicationTests {

    @Test
    fun contextLoads() {
        // Verifies that the Spring application context loads successfully.
    }

}
