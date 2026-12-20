package com.project.volunteer.notification

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.repository.EmailLogRepository
import com.project.volunteer.notification.service.EmailService
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import java.util.Properties
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import org.junit.jupiter.api.BeforeEach
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean

@SpringBootTest
@ActiveProfiles("ci")
class ShiftEmailDeliveryTest {
    @Autowired
    private lateinit var emails: EmailService

    @MockitoBean
    private lateinit var sender: JavaMailSender

    @MockitoBean
    private lateinit var logs: EmailLogRepository

    @BeforeEach
    fun prepareMessage() {
        Mockito.`when`(sender.createMimeMessage()).thenAnswer {
            MimeMessage(Session.getInstance(Properties()))
        }
    }

    private fun send() = emails.sendShiftNotification(
        "volunteer@example.invalid", ShiftNoticeKind.REMINDER, "Demo",
        listOf(ShiftLine("SAT", "09:00", "10:00", "Welcome desk")), emptyList(), LanguageApi.EN
    )

    @Test fun smtpFailureReachesTheCallerThroughTheAsyncFuture() {
        Mockito.doThrow(MailSendException("smtp unavailable")).`when`(sender)
            .send(Mockito.any(MimeMessage::class.java))

        val error = assertFailsWith<ExecutionException> { send().get(10, TimeUnit.SECONDS) }
        assertIs<MailSendException>(error.cause)
        val entry = ArgumentCaptor.forClass(EmailLog::class.java)
        Mockito.verify(logs).save(entry.capture())
        assertEquals(EmailStatus.FAILED, entry.value.status)
        assertEquals("MailSendException", entry.value.errorMessage)
    }

    @Test fun successfulSmtpDeliveryStaysSuccessfulIfTheEmailLogCannotBeWritten() {
        Mockito.`when`(logs.save(Mockito.any(EmailLog::class.java)))
            .thenThrow(IllegalStateException("audit unavailable"))

        assertEquals(Unit, send().get(10, TimeUnit.SECONDS))
        Mockito.verify(sender).send(Mockito.any(MimeMessage::class.java))
        val entry = ArgumentCaptor.forClass(EmailLog::class.java)
        Mockito.verify(logs).save(entry.capture())
        assertEquals(EmailStatus.SENT, entry.value.status)
    }
}
