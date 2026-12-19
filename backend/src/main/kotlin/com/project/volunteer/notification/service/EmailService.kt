package com.project.volunteer.notification.service

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.ShiftLine
import com.project.volunteer.notification.ShiftNoticeKind
import java.util.concurrent.CompletableFuture

interface EmailService {
    fun sendEnrollmentConfirmation(
        enrollmentId: String,
        email: String,
        language: LanguageApi
    )

    fun sendRegistrationEmail(
        to: String,
        firstName: String,
        otp: String,
        language: LanguageApi
    )

    fun sendPasswordResetEmail(
        to: String,
        firstName: String,
        temporaryPassword: String,
        language: LanguageApi
    )

    fun sendEventReminder(
        email: String,
        eventTitle: String,
        eventLocation: String,
        eventStartTime: String,
        enrollmentId: String,
        language: LanguageApi
    )

    fun sendTwoFactorAuth(
        to: String,
        firstName: String,
        otp: String,
        language: LanguageApi
    )

    // shifts: the volunteer's shifts the message is about. previous: the shifts they lost (CHANGED only).
    fun sendShiftNotification(
        to: String,
        kind: ShiftNoticeKind,
        eventTitle: String,
        shifts: List<ShiftLine>,
        previous: List<ShiftLine>,
        language: LanguageApi
    ): CompletableFuture<Unit>
}
