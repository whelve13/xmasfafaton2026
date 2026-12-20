package com.project.volunteer.notification

enum class TemplateName(val value: String) {
    ENROLLMENT_CONFIRMATION("enrollmentConfirmation"),
    REGISTRATION("registration"),
    EVENT_REMINDER("eventReminder"),
    PASSWORD_RESET("passwordReset"),
    TWO_FACTOR_AUTH("twoFactorAuth"),
    SHIFT_NOTIFICATION("shiftNotification")
}

enum class TemplateKeys(val value: String) {
    MESSAGES("messages"),
    LOCALE("locale"),
    SUBJECT("subject"),
    APP_LOGO("appLogo"),
    APP_LOGO_SRC("appLogoSrc"),
    QR_CODE("qrCode"),
    QR_CODE_SRC("qrCodeSrc"),
    OTP("otp"),
    EVENT_TITLE("eventTitle"),
    EVENT_LOCATION("eventLocation"),
    EVENT_START_TIME("eventStartTime"),
    TEMPORARY_PASSWORD("temporaryPassword"),
}

enum class EmailSubject(val value: String) {
    ENROLLMENT_CONFIRMATION("Enrollment confirmation"),
    REGISTRATION("Confirm your email"),
    EVENT_REMINDER("Event reminder"),
    PASSWORD_RESET("Password reset"),
    TWO_FACTOR_AUTH("Two-Factor Authentication Code")
}


// What happened to a volunteer's shifts. The name is part of the message keys email.shift.<name>.*
enum class ShiftNoticeKind(val key: String) {
    ASSIGNED("assigned"),
    CHANGED("changed"),
    REMOVED("removed"),
    REMINDER("reminder")
}

// One shift as the volunteer sees it in an email. Never carries other people's data.
data class ShiftLine(val day: String, val start: String, val end: String, val post: String)
