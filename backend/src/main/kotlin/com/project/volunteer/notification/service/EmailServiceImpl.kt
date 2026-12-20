package com.project.volunteer.notification.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.EmailLog
import com.project.volunteer.notification.EmailStatus
import com.project.volunteer.notification.EmailSubject
import com.project.volunteer.notification.ShiftLine
import com.project.volunteer.notification.ShiftNoticeKind
import com.project.volunteer.notification.TemplateKeys
import com.project.volunteer.notification.TemplateName
import com.project.volunteer.notification.repository.EmailLogRepository
import jakarta.mail.MessagingException
import jakarta.mail.internet.MimeMessage
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import org.apache.velocity.VelocityContext
import org.apache.velocity.app.VelocityEngine
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.InputStreamSource
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import org.springframework.util.MimeTypeUtils.IMAGE_PNG_VALUE

@Service
class EmailServiceImpl(
    private val mailSender: JavaMailSender,
    private val velocityEngine: VelocityEngine,
    private val messageResolver: MessageResolver,
    private val emailLogRepository: EmailLogRepository,
    @Value("\${spring.mail.sender}")
    private val defaultFromAddress: String,
    private val emailAssetService: EmailAssetService,
    @Qualifier("shiftMailExecutor")
    private val shiftMailExecutor: Executor
) : EmailService {

    private val log = LoggerFactory.getLogger(EmailServiceImpl::class.java)

    override fun sendEnrollmentConfirmation(
        enrollmentId: String,
        email: String,
        language: LanguageApi
    ) {
        val templateName = TemplateName.ENROLLMENT_CONFIRMATION.value
        val qrBytes = if (emailAssetService.usesPublicUrls) {
            null
        } else {
            emailAssetService.generateQrBytes(enrollmentId)
        }

        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(TemplateKeys.QR_CODE_SRC.value to emailAssetService.qrSrc(enrollmentId))
        )

        dispatchEmail(
            to = email,
            subject = EmailSubject.ENROLLMENT_CONFIRMATION.value,
            content = content,
            templateName = templateName,
            inlineImages = buildInlineImages(qrBytes)
        )
    }

    @Async
    override fun sendRegistrationEmail(to: String, firstName: String, otp: String, language: LanguageApi) {
        val templateName = TemplateName.REGISTRATION.value

        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(TemplateKeys.OTP.value to otp)
        )

        dispatchEmail(
            to = to,
            subject = EmailSubject.REGISTRATION.value,
            content = content,
            templateName = templateName
        )
    }

    @Async
    override fun sendPasswordResetEmail(
        to: String,
        firstName: String,
        temporaryPassword: String,
        language: LanguageApi
    ) {
        val templateName = TemplateName.PASSWORD_RESET.value

        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(TemplateKeys.TEMPORARY_PASSWORD.value to temporaryPassword)
        )

        dispatchEmail(
            to = to,
            subject = EmailSubject.PASSWORD_RESET.value,
            content = content,
            templateName = templateName
        )
    }

    @Async
    override fun sendTwoFactorAuth(
        to: String,
        firstName: String,
        otp: String,
        language: LanguageApi
    ) {
        val templateName = TemplateName.TWO_FACTOR_AUTH.value

        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(
                TemplateKeys.OTP.value to otp,
                "firstName" to firstName
            )
        )

        val subject = messageResolver.get("two.factor.auth.subject", language.value)

        dispatchEmail(
            to = to,
            subject = subject,
            content = content,
            templateName = templateName
        )
    }

    override fun sendEventReminder(
        email: String,
        eventTitle: String,
        eventLocation: String,
        eventStartTime: String,
        enrollmentId: String,
        language: LanguageApi
    ) {
        val templateName = TemplateName.EVENT_REMINDER.value
        val qrBytes = if (emailAssetService.usesPublicUrls) {
            null
        } else {
            emailAssetService.generateQrBytes(enrollmentId)
        }

        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(
                TemplateKeys.EVENT_TITLE.value to eventTitle,
                TemplateKeys.EVENT_LOCATION.value to eventLocation,
                TemplateKeys.EVENT_START_TIME.value to eventStartTime,
                TemplateKeys.QR_CODE_SRC.value to emailAssetService.qrSrc(enrollmentId)
            )
        )

        // Pure send without writing to the database
        sendEmail(
            to = email,
            subject = EmailSubject.EVENT_REMINDER.value,
            content = content,
            inlineImages = buildInlineImages(qrBytes)
        )
    }

    override fun sendShiftNotification(
        to: String,
        kind: ShiftNoticeKind,
        eventTitle: String,
        shifts: List<ShiftLine>,
        previous: List<ShiftLine>,
        language: LanguageApi
    ): CompletableFuture<Unit> = CompletableFuture.supplyAsync({
        val templateName = TemplateName.SHIFT_NOTIFICATION.value
        val content = renderContent(
            templateName = templateName,
            language = language,
            model = mapOf(
                "kind" to kind.key,
                TemplateKeys.EVENT_TITLE.value to eventTitle,
                "shifts" to shifts,
                "previous" to previous
            )
        )
        val subject = messageResolver.get("email.shift.${kind.key}.title", language.value)

        dispatchShiftEmail(to, subject, content, templateName)
    }, shiftMailExecutor)

    // A completed future means SMTP accepted the message. A failed audit write must not cause a resend.
    @Suppress("TooGenericExceptionCaught")
    private fun dispatchShiftEmail(to: String, subject: String, content: String, templateName: String) {
        var status = EmailStatus.SENT
        var failure: String? = null
        try {
            sendEmail(to, subject, content, buildInlineImages())
        } catch (ex: Exception) {
            status = EmailStatus.FAILED
            failure = ex.javaClass.simpleName
            throw ex
        } finally {
            runCatching {
                emailLogRepository.save(EmailLog(
                    recipient = to, subject = subject, content = content, templateName = templateName,
                    status = status, errorMessage = failure
                ))
            }.onFailure { log.warn("Shift email audit write failed: {}", it.javaClass.simpleName) }
        }
    }

    private fun renderContent(templateName: String, model: Map<String, Any>? = null, language: LanguageApi): String {
        val templatePath = "templates/$templateName.vm"

        val context = VelocityContext().apply {
            put(TemplateKeys.MESSAGES.value, messageResolver)
            put(TemplateKeys.LOCALE.value, language.value)
            put(TemplateKeys.APP_LOGO_SRC.value, emailAssetService.logoSrc())
            model?.forEach { (key, value) -> put(key, value) }
        }

        val writer = StringWriter()
        velocityEngine.mergeTemplate(templatePath, StandardCharsets.UTF_8.name(), context, writer)

        return writer.toString()
    }

    private fun buildInlineImages(qrBytes: ByteArray? = null): Map<String, InputStreamSource> {
        if (emailAssetService.usesPublicUrls) {
            return emptyMap()
        }
        val assets = linkedMapOf<String, InputStreamSource>()
        emailAssetService.logoResource()?.let { logo ->
            assets[EmailAssetService.APP_LOGO_FILENAME] = logo
        }
        if (qrBytes != null) {
            assets[EmailAssetService.QR_CODE_FILENAME] = ByteArrayResource(qrBytes)
        }
        return assets
    }

    private fun sendEmail(
        to: String,
        subject: String,
        content: String,
        inlineImages: Map<String, InputStreamSource> = emptyMap()
    ) {
        val message: MimeMessage = mailSender.createMimeMessage()
        val multipartMode = if (inlineImages.isEmpty()) {
            MimeMessageHelper.MULTIPART_MODE_NO
        } else {
            MimeMessageHelper.MULTIPART_MODE_RELATED
        }
        val helper = MimeMessageHelper(
            message,
            multipartMode,
            StandardCharsets.UTF_8.name()
        )

        helper.setFrom(defaultFromAddress)
        helper.setTo(to)
        helper.setSubject(subject)
        helper.setText(content, true)

        inlineImages.forEach { (filename, resource) ->
            helper.addInline(filename, filename, resource, IMAGE_PNG_VALUE)
        }

        mailSender.send(message)
        log.info("Email sent successfully")
    }

    private fun dispatchEmail(
        to: String,
        subject: String,
        content: String,
        templateName: String,
        inlineImages: Map<String, InputStreamSource> = buildInlineImages()
    ) {
        var status = EmailStatus.SENT
        var errorMessage: String? = null

        try {
            sendEmail(to, subject, content, inlineImages)
        } catch (ex: MessagingException) {
            status = EmailStatus.FAILED
            errorMessage = ex.message
            log.error("Failed to send email to: {} with subject: '{}'. Error: {}", to, subject, ex.message, ex)
            throw ex
        } catch (ex: MailException) {
            status = EmailStatus.FAILED
            errorMessage = ex.message
            log.error("Failed to send email to: {} with subject: '{}'. Error: {}", to, subject, ex.message, ex)
            throw ex
        } finally {
            emailLogRepository.save(
                EmailLog(
                    recipient = to,
                    subject = subject,
                    content = content,
                    templateName = templateName,
                    status = status,
                    errorMessage = errorMessage
                )
            )
        }
    }
}
