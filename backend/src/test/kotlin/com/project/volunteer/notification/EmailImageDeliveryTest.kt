package com.project.volunteer.notification

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.config.VelocityConfig
import com.project.volunteer.notification.controller.EmailAssetController
import com.project.volunteer.notification.repository.EmailLogRepository
import com.project.volunteer.notification.service.EmailAssetService
import com.project.volunteer.notification.service.EmailServiceImpl
import com.project.volunteer.notification.service.MessageResolver
import com.project.volunteer.qr.service.QrServiceImpl
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import java.util.Properties
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.context.support.ReloadableResourceBundleMessageSource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mail.javamail.JavaMailSender

class EmailImageDeliveryTest {

    private val velocityEngine = VelocityConfig().velocityEngine()
    private val qrService = QrServiceImpl()
    private val messageResolver = MessageResolver(
        ReloadableResourceBundleMessageSource().apply {
            setBasename("classpath:templates/i18n/messages")
            setDefaultEncoding("UTF-8")
        }
    )

    private fun createSender(): JavaMailSender = Mockito.mock(JavaMailSender::class.java).also { sender ->
        Mockito.`when`(sender.createMimeMessage()).thenAnswer {
            MimeMessage(Session.getInstance(Properties()))
        }
    }

    private fun createService(
        publicUrl: String,
        sender: JavaMailSender
    ): Pair<EmailServiceImpl, EmailAssetService> {
        val assetService = EmailAssetService(
            qrService = qrService,
            configuredPublicUrl = publicUrl,
            qrSecret = "test-qr-secret"
        )
        val logs = Mockito.mock(EmailLogRepository::class.java)
        val service = EmailServiceImpl(
            mailSender = sender,
            velocityEngine = velocityEngine,
            messageResolver = messageResolver,
            emailLogRepository = logs,
            defaultFromAddress = "noreply@example.test",
            emailAssetService = assetService,
            shiftMailExecutor = Executor { runnable -> runnable.run() }
        )
        return service to assetService
    }

    @Test
    fun publicUrlModeSendsOtpAndQrEmailsWithoutAttachments() {
        val sender = createSender()
        val (service, assetService) = createService("https://cluster-backend-4fpm.onrender.com/", sender)

        service.sendRegistrationEmail("user@example.test", "Ana", "707702", LanguageApi.RO)
        service.sendEnrollmentConfirmation("enroll-123", "user@example.test", LanguageApi.RO)

        val captor = ArgumentCaptor.forClass(MimeMessage::class.java)
        Mockito.verify(sender, Mockito.times(2)).send(captor.capture())

        val otpMessage = captor.allValues[0].apply { saveChanges() }
        val otpHtml = otpMessage.content as String
        val expectedLogoUrl = "https://cluster-backend-4fpm.onrender.com/api/v1/public/email-assets/app-logo.png"
        assertTrue(otpHtml.contains(expectedLogoUrl))
        assertTrue(!otpHtml.contains("cid:"))
        assertTrue(otpMessage.contentType.startsWith("text/html"))

        val qrMessage = captor.allValues[1].apply { saveChanges() }
        val qrHtml = qrMessage.content as String
        assertTrue(qrHtml.contains(expectedLogoUrl))
        val tokenRegex = Regex("""qr-code\.png\?token=([A-Za-z0-9_-]+\.[A-Za-z0-9_-]+)""")
        val tokenMatch = assertNotNull(tokenRegex.find(qrHtml))
        assertEquals("enroll-123", assetService.verifyQrToken(tokenMatch.groupValues[1]))
        assertTrue(qrMessage.contentType.startsWith("text/html"))
    }

    @Test
    fun cidFallbackModeUsesMultipartRelatedWithMatchingPngFilenames() {
        val sender = createSender()
        val (service, _) = createService("http://localhost:8081", sender)

        service.sendRegistrationEmail("user@example.test", "Ana", "707702", LanguageApi.EN)
        service.sendEnrollmentConfirmation("enroll-456", "user@example.test", LanguageApi.EN)

        val captor = ArgumentCaptor.forClass(MimeMessage::class.java)
        Mockito.verify(sender, Mockito.times(2)).send(captor.capture())

        val otpMultipart = assertIs<Multipart>(captor.allValues[0].content)
        assertTrue(otpMultipart.contentType.contains("multipart/related", ignoreCase = true))
        assertEquals(2, otpMultipart.count)
        val otpHtml = otpMultipart.getBodyPart(0).content as String
        assertTrue(otpHtml.contains("""src="cid:app-logo.png""""))

        val logoPart = assertIs<MimeBodyPart>(otpMultipart.getBodyPart(1))
        assertEquals("<app-logo.png>", logoPart.contentID)
        assertEquals("app-logo.png", logoPart.fileName)
        assertEquals(Part.INLINE, logoPart.disposition)

        val qrMultipart = assertIs<Multipart>(captor.allValues[1].content)
        assertTrue(qrMultipart.contentType.contains("multipart/related", ignoreCase = true))
        assertEquals(3, qrMultipart.count)
        val qrHtml = qrMultipart.getBodyPart(0).content as String
        assertTrue(qrHtml.contains("""src="cid:app-logo.png""""))
        assertTrue(qrHtml.contains("""src="cid:qr-code.png""""))

        val qrPart = assertIs<MimeBodyPart>(qrMultipart.getBodyPart(2))
        assertEquals("<qr-code.png>", qrPart.contentID)
        assertEquals("qr-code.png", qrPart.fileName)
        assertEquals(Part.INLINE, qrPart.disposition)
    }

    @Test
    fun emailAssetControllerServesLogoAndSignedQrPngAndRejectsTamperedToken() {
        val assetService = EmailAssetService(
            qrService = qrService,
            configuredPublicUrl = "https://cluster-backend-4fpm.onrender.com",
            qrSecret = "test-qr-secret"
        )
        val controller = EmailAssetController(assetService)

        val logoResponse = controller.getLogo()
        assertEquals(HttpStatus.OK, logoResponse.statusCode)
        assertEquals(MediaType.IMAGE_PNG, logoResponse.headers.contentType)
        assertTrue(hasPngHeader(assertNotNull(logoResponse.body)))

        val token = assetService.createQrToken("enroll-789")
        val qrResponse = controller.getQrCode(token)
        assertEquals(HttpStatus.OK, qrResponse.statusCode)
        assertEquals(MediaType.IMAGE_PNG, qrResponse.headers.contentType)
        assertTrue(hasPngHeader(assertNotNull(qrResponse.body)))

        val badResponse = controller.getQrCode("${token}tampered")
        assertEquals(HttpStatus.NOT_FOUND, badResponse.statusCode)
        assertNull(badResponse.body)
    }

    private fun hasPngHeader(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
}
