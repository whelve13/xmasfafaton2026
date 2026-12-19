package com.project.volunteer.config

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.TimeUnit
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class WakeServer {

    private val logger = LoggerFactory.getLogger(WakeServer::class.java)
    private val renderUrl = System.getenv("RENDER_EXTERNAL_URL")
    private val keycloakPingUrl = System.getenv("KC_KEEPALIVE_URL")?.takeIf { it.isNotBlank() }
        ?: System.getenv("KC_ISSUER_URI")
            ?.trimEnd('/')
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?.let { "$it/.well-known/openid-configuration" }

    @Scheduled(fixedRate = PING_INTERVAL_MINUTES, timeUnit = TimeUnit.MINUTES)
    fun ping() {
        if (renderUrl.isNullOrBlank()) return

        pingUrl("$renderUrl/actuator/health", "backend")
        keycloakPingUrl?.let { pingUrl(it, "keycloak") }
    }

    private fun pingUrl(url: String, label: String) {
        try {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.inputStream.use { it.readBytes() }
            connection.disconnect()
            logger.info("Keepalive pinged {}", label)
        } catch (e: IOException) {
            logger.warn("Keepalive ping failed for {}: {}", label, e.message)
        }
    }

    private companion object {
        const val PING_INTERVAL_MINUTES = 5L
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 10_000
    }
}
