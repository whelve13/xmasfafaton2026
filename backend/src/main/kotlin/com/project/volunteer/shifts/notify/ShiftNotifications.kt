package com.project.volunteer.shifts.notify

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.ShiftLine
import com.project.volunteer.notification.ShiftNoticeKind
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.PlanListener
import org.slf4j.LoggerFactory
import org.springframework.web.util.HtmlUtils

internal fun Shift.line() = ShiftLine(
    escape(day), escape(start), escape(end), escape(post)
)

private fun escape(text: String) = HtmlUtils.htmlEscape(text, "UTF-8")

private val BY_TIME = compareBy<Shift>({ it.day }, { it.start }, { it.shiftId })

// Emails volunteers about their own shifts. This is the hook for every change to who works where:
// PlanKit calls it after each saved plan change (generate, assign, unassign, move), and a swap that
// goes through PlanKit arrives as a change for both people. Code that edits assignments some other way
// can call assignmentsChanged itself.
//
// Privacy: the address comes from the organizer-only import and is only ever used to write to that same
// person. A message holds that person's own shifts, never other volunteers, and nothing logs an address.
// People without an address are skipped. Sending can never fail the planning change that caused it.
class ShiftNotifications(
    private val emails: EmailService,
    private val title: (String) -> String?,
    private val enabled: Boolean = true,
    private val language: LanguageApi = LanguageApi.RO
) : PlanListener {
    private val log = LoggerFactory.getLogger(ShiftNotifications::class.java)

    override fun assignmentsChanged(
        event: String, before: List<Assignment>, after: List<Assignment>, snapshot: IntakeSnapshot
    ) {
        if (!enabled) return
        val shifts = snapshot.shifts.associateBy { it.shiftId }
        val people = snapshot.people().associateBy { it.personId }
        val kept = before.toSet() intersect after.toSet()
        val lost = before.filterNot { it in kept }.groupBy { it.personId }
        val gained = after.filterNot { it in kept }.groupBy { it.personId }
        val eventTitle = escape(title(event) ?: event)
        var skipped = 0
        for (personId in (lost.keys + gained.keys).sorted()) {
            val person = people[personId]
            val to = person?.address()
            if (to == null) {
                skipped++
                continue
            }
            val old = lost[personId].orEmpty().mapNotNull { shifts[it.shiftId] }.sortedWith(BY_TIME)
            val new = gained[personId].orEmpty().mapNotNull { shifts[it.shiftId] }.sortedWith(BY_TIME)
            val current = after.filter { it.personId == personId }.mapNotNull { shifts[it.shiftId] }
                .sortedWith(BY_TIME)
            when {
                old.isEmpty() && new.isEmpty() -> Unit
                old.isEmpty() -> send(to, ShiftNoticeKind.ASSIGNED, eventTitle, new, emptyList())
                new.isEmpty() -> send(to, ShiftNoticeKind.REMOVED, eventTitle, old, emptyList())
                else -> send(to, ShiftNoticeKind.CHANGED, eventTitle, current, old)
            }
        }
        if (skipped > 0) log.info("Shift notifications for event {}: {} people have no email address", event, skipped)
    }

    // The reminder is a plain message about shifts the person still holds.
    fun remind(event: String, person: Person, shifts: List<Shift>): Boolean {
        val to = person.address()
        if (!enabled || to == null || shifts.isEmpty()) return false
        val eventTitle = escape(title(event) ?: event)
        send(to, ShiftNoticeKind.REMINDER, eventTitle, shifts.sortedWith(BY_TIME), emptyList())
        return true
    }

    private fun Person.address() = email?.trim()?.takeIf { it.isNotEmpty() }

    private fun send(
        to: String, kind: ShiftNoticeKind, eventTitle: String, shifts: List<Shift>, previous: List<Shift>
    ) {
        try {
            emails.sendShiftNotification(
                to, kind, eventTitle, shifts.map { it.line() }, previous.map { it.line() }, language
            )
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            log.warn("Shift {} email was not sent: {}", kind.key, e.javaClass.simpleName)
        }
    }
}
