package com.project.volunteer.shifts.planner

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.ShiftLine
import com.project.volunteer.notification.ShiftNoticeKind
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.shifts.notify.MemoryReminderLog
import com.project.volunteer.shifts.notify.ShiftNotifications
import com.project.volunteer.shifts.notify.ShiftReminders
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class Sent(
    val to: String, val kind: ShiftNoticeKind, val title: String,
    val shifts: List<ShiftLine>, val previous: List<ShiftLine>
)

private class FakeEmails(var fail: Boolean = false) : EmailService {
    val sent = mutableListOf<Sent>()

    override fun sendShiftNotification(
        to: String, kind: ShiftNoticeKind, eventTitle: String, shifts: List<ShiftLine>,
        previous: List<ShiftLine>, language: LanguageApi
    ): CompletableFuture<Unit> {
        if (fail) return CompletableFuture.failedFuture(IllegalStateException("smtp down"))
        sent += Sent(to, kind, eventTitle, shifts, previous)
        return CompletableFuture.completedFuture(Unit)
    }

    override fun sendEnrollmentConfirmation(enrollmentId: String, email: String, language: LanguageApi) = Unit
    override fun sendRegistrationEmail(to: String, firstName: String, otp: String, language: LanguageApi) = Unit
    override fun sendPasswordResetEmail(
        to: String, firstName: String, temporaryPassword: String, language: LanguageApi
    ) = Unit
    override fun sendEventReminder(
        email: String, eventTitle: String, eventLocation: String, eventStartTime: String,
        enrollmentId: String, language: LanguageApi
    ) = Unit
    override fun sendTwoFactorAuth(to: String, firstName: String, otp: String, language: LanguageApi) = Unit
}

class ShiftNotifyTest {
    private val h = Harness()
    private val mail = FakeEmails()
    private val notifications = ShiftNotifications(mail, { "Demo <event>" })
    private val kit = PlanKit(h.intake, h.store, notifications)
    private val access = PlanAccess(h.intake, h.store, h.accounts, kit, h.memberships)
    private val plans = PlanService(kit, access)
    private val shifts = ShiftService(kit, access)

    private fun email(name: String) = h.intake.snapshot.people().first { it.displayName == name }.email

    private fun to(name: String) = mail.sent.filter { it.to == email(name) }

    @Test fun generatingTellsEachVolunteerAboutTheirOwnShifts() {
        plans.generate("E1", "owner", GenerateRequest())
        assertEquals(setOf("Sam", "Alex", "Rae").map(::email).toSet(), mail.sent.map { it.to }.toSet())
        assertTrue(mail.sent.all { it.kind == ShiftNoticeKind.ASSIGNED })
        assertEquals(listOf("Înregistrare"), to("Sam").flatMap { it.shifts }.map { it.post })
        assertEquals(1, to("Sam").single().shifts.size)
        assertEquals("Demo &lt;event&gt;", mail.sent.first().title)
    }

    @Test fun repeatingTheSamePlanSendsNothingNew() {
        plans.generate("E1", "owner", GenerateRequest())
        val count = mail.sent.size
        plans.generate("E1", "owner", GenerateRequest())
        assertEquals(count, mail.sent.size)
    }

    @Test fun movingAndRemovingAreReported() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        val alex = h.personId("Alex")
        plans.unassign("E1", "owner", "S2", alex, null)
        val removed = to("Alex").single()
        assertEquals(ShiftNoticeKind.REMOVED, removed.kind)
        assertEquals(1, removed.shifts.size)
        assertEquals(1, mail.sent.size)
    }

    @Test fun aSwapOfTwoPeopleNotifiesBothWithoutNamingTheOther() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        val sam = h.personId("Sam")
        val rae = h.personId("Rae")
        val before = h.store.read("E1").assignments
        val after = before.map {
            when (it.personId) {
                sam -> it.copy(personId = rae)
                rae -> it.copy(personId = sam)
                else -> it
            }
        }
        kit.update("E1") { plan -> Change(plan.state.copy(assignments = after), Unit) }
        val msgs = mail.sent
        assertEquals(setOf(email("Sam"), email("Rae")), msgs.map { it.to }.toSet())
        assertTrue(msgs.all { it.kind == ShiftNoticeKind.CHANGED && it.previous.size == 1 && it.shifts.size >= 1 })
        val text = msgs.joinToString { it.shifts.toString() + it.previous.toString() + it.title }
        assertFalse("Alex" in text || "alex@" in text)
    }

    @Test fun organizerCreatedShiftIsIncludedWhenAssignedAndRemoved() {
        shifts.save("E1", "owner", "custom", ShiftRequest("SAT", "09:00", "10:00", "Help desk", 1, 1))
        plans.assign("E1", "owner", SeatRequest("custom", h.personId("Sam")))
        assertEquals("Help desk", to("Sam").single().shifts.single().post)
        mail.sent.clear()

        shifts.remove("E1", "owner", "custom", true)
        val removed = to("Sam").single()
        assertEquals(ShiftNoticeKind.REMOVED, removed.kind)
        assertEquals("Help desk", removed.shifts.single().post)
    }

    @Test fun changingShiftPostNotifiesOnlyItsVolunteersAndChangingLimitsDoesNot() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        shifts.save("E1", "owner", "S1", ShiftRequest("SAT", "09:00", "10:00", "Welcome desk", 1, 1))
        val changed = to("Sam").single()
        assertEquals(ShiftNoticeKind.CHANGED, changed.kind)
        assertEquals("Welcome desk", changed.shifts.single().post)
        assertEquals("Înregistrare", changed.previous.single().post)
        assertEquals(1, mail.sent.size)

        mail.sent.clear()
        shifts.save("E1", "owner", "S1", ShiftRequest("SAT", "09:00", "10:00", "Welcome desk", 1, 2))
        assertTrue(mail.sent.isEmpty())
    }

    @Test fun peopleWithoutAnAddressAreSkipped() {
        val snap = h.intake.snapshot
        val sam = h.personId("Sam")
        val records = snap.records.map { if (it.personId == sam) it.copy(email = "") else it }
        h.intake.snapshot = snap.copy(records = records)
        plans.generate("E1", "owner", GenerateRequest())
        assertTrue(to("Sam").isEmpty())
        assertTrue(mail.sent.any { it.to == email("Alex") })
    }

    @Test fun aBrokenMailServerNeverBreaksPlanning() {
        mail.fail = true
        val view = plans.generate("E1", "owner", GenerateRequest())
        assertEquals(0, view.summary.missingSeats)
        assertEquals(1L, plans.view("E1", "owner").version)
    }

    @Test fun disabledSendsNothing() {
        val off = ShiftNotifications(mail, { "x" }, enabled = false)
        val k = PlanKit(h.intake, h.store, off)
        val access = PlanAccess(h.intake, h.store, h.accounts, k, h.memberships)
        PlanService(k, access).generate("E1", "owner", GenerateRequest())
        assertTrue(mail.sent.isEmpty())
    }

    // Saturday 2026-12-19 08:00 in Chisinau (UTC+2) is 06:00Z. Shifts start at 09:00 that Saturday.
    private fun reminders(now: String, log: MemoryReminderLog = MemoryReminderLog()): ShiftReminders {
        val clock = Clock.fixed(Instant.parse(now), ZoneOffset.UTC)
        val zone = ZoneId.of("Europe/Chisinau")
        return ShiftReminders(kit, h.store, notifications, log, Duration.ofHours(24), zone, clock) {
            if (it == "E1") LocalDate.parse("2026-12-18") else null
        }
    }

    @Test fun remindersGoOutOnceWhenTheShiftIsNear() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        val log = MemoryReminderLog()
        assertEquals(0, reminders("2026-12-17T06:00:00Z", log).sendDue())
        assertEquals(3, reminders("2026-12-18T20:00:00Z", log).sendDue())
        assertTrue(mail.sent.all { it.kind == ShiftNoticeKind.REMINDER })
        assertEquals(0, reminders("2026-12-18T21:00:00Z", log).sendDue())
    }

    @Test fun failedRemindersCanBeRetriedAndSuccessfulOnesAreNotResent() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        mail.fail = true
        val log = MemoryReminderLog()
        assertEquals(0, reminders("2026-12-18T20:00:00Z", log).sendDue())
        assertTrue(mail.sent.isEmpty())

        mail.fail = false
        assertEquals(3, reminders("2026-12-18T21:00:00Z", log).sendDue())
        assertEquals(3, mail.sent.size)
        assertEquals(0, reminders("2026-12-18T22:00:00Z", log).sendDue())
    }

    @Test fun noReminderAfterTheShiftStartedOrWithoutAnEventDate() {
        plans.generate("E1", "owner", GenerateRequest())
        mail.sent.clear()
        assertEquals(0, reminders("2026-12-19T08:00:00Z").sendDue())
        val clock = Clock.fixed(Instant.parse("2026-12-18T20:00:00Z"), ZoneOffset.UTC)
        val unknown = ShiftReminders(kit, h.store, notifications, MemoryReminderLog(), clock = clock)
        assertEquals(0, unknown.sendDue())
    }
}
