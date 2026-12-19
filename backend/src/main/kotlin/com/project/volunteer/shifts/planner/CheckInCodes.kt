package com.project.volunteer.shifts.planner

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val SECRET_BYTES = 32

// A check-in code is an HMAC of event, shift and person under a per-event secret. It names no
// one, cannot be guessed and cannot be reused for another shift or event.
internal object CheckInCodes {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    fun newSecret(): String {
        val bytes = ByteArray(SECRET_BYTES)
        random.nextBytes(bytes)
        return encoder.encodeToString(bytes)
    }

    private fun sign(secret: String, event: String, shiftId: String, personId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        return encoder.encodeToString(mac.doFinal("$event|$shiftId|$personId".toByteArray()))
    }

    fun code(plan: Plan, seat: Assignment): String? =
        plan.state.qrSecret?.let { sign(it, plan.event, seat.shiftId, seat.personId) }

    fun matches(plan: Plan, seat: Assignment, given: String): Boolean {
        val expected = code(plan, seat) ?: return false
        return MessageDigest.isEqual(expected.toByteArray(), given.trim().toByteArray())
    }
}
