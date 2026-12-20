package com.project.volunteer.notification.service

import com.project.volunteer.qr.service.QrService
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service

@Service
class EmailAssetService(
    private val qrService: QrService,
    @Value("\${app.public-url:}")
    configuredPublicUrl: String,
    @Value("\${app.email.qr-secret:cluster-local-qr-secret}")
    private val qrSecret: String
) {

    private val publicBaseUrl: String? = normalizePublicBaseUrl(configuredPublicUrl)

    private val cachedLogoBytes: ByteArray? by lazy {
        logoResource()?.inputStream?.use { it.readBytes() }
    }

    val usesPublicUrls: Boolean
        get() = publicBaseUrl != null

    fun logoSrc(): String = publicBaseUrl?.let { "$it$PUBLIC_ASSET_BASE_PATH/$APP_LOGO_FILENAME" }
        ?: "cid:$APP_LOGO_FILENAME"

    fun logoResource(): ClassPathResource? =
        ClassPathResource(HEADER_LOGO_PATH).takeIf { it.exists() }

    fun logoBytes(): ByteArray? = cachedLogoBytes

    fun qrSrc(enrollmentId: String): String =
        publicBaseUrl?.let { "$it$PUBLIC_ASSET_BASE_PATH/$QR_CODE_FILENAME?token=${createQrToken(enrollmentId)}" }
            ?: "cid:$QR_CODE_FILENAME"

    fun generateQrBytes(enrollmentId: String): ByteArray =
        qrService.generateVolunteerPresenceConfirmationQr(enrollmentId)

    fun resolveQrBytesByToken(token: String): ByteArray? =
        verifyQrToken(token)?.let { enrollmentId ->
            qrService.generateVolunteerPresenceConfirmationQr(enrollmentId)
        }

    internal fun createQrToken(enrollmentId: String): String {
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(enrollmentId.toByteArray(StandardCharsets.UTF_8))
        return "$payload.${sign(payload)}"
    }

    internal fun verifyQrToken(token: String): String? {
        val parts = token.split('.', limit = TOKEN_PARTS_COUNT)
        val payload = if (parts.size == TOKEN_PARTS_COUNT) parts[0] else ""
        val signature = if (parts.size == TOKEN_PARTS_COUNT) parts[1] else ""
        val validSignature = payload.isNotBlank() &&
            signature.isNotBlank() &&
            MessageDigest.isEqual(
                sign(payload).toByteArray(StandardCharsets.UTF_8),
                signature.toByteArray(StandardCharsets.UTF_8)
            )
        return if (validSignature) {
            runCatching {
                String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8)
            }.getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun sign(payload: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(qrSecret.toByteArray(StandardCharsets.UTF_8), HMAC_ALGORITHM))
        val signatureBytes = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signatureBytes)
    }

    companion object {
        const val PUBLIC_ASSET_BASE_PATH = "/api/v1/public/email-assets"
        const val APP_LOGO_FILENAME = "app-logo.png"
        const val QR_CODE_FILENAME = "qr-code.png"
        private const val HEADER_LOGO_PATH = "templates/assets/logo.png"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val TOKEN_PARTS_COUNT = 2

        private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "0.0.0.0")
        private val ALLOWED_SCHEMES = setOf("http", "https")

        private fun normalizePublicBaseUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            val uri = runCatching { URI.create(trimmed) }.getOrNull()
            val scheme = uri?.scheme?.lowercase()
            val host = uri?.host?.lowercase()
            val isPublicHost = host != null && host !in LOCAL_HOSTS && !host.endsWith(".local")
            return if (scheme in ALLOWED_SCHEMES && isPublicHost) {
                trimmed
            } else {
                null
            }
        }
    }
}
