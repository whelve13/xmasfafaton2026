package com.project.volunteer.qr.service

interface QrService {
    fun generateVolunteerPresenceConfirmationQr(enrollmentId: String): ByteArray
}
