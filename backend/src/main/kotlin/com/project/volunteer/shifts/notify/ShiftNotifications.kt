package com.project.volunteer.shifts.notify

import com.project.volunteer.config.LanguageApi
import com.project.volunteer.notification.ShiftLine
import com.project.volunteer.notification.ShiftNoticeKind
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.planner.PlanListener
import java.util.concurrent.CompletableFuture
import org.slf4j.LoggerFactory
import org.springframework.web.util.HtmlUtils

internal fun Shift.line() = ShiftLine(
    escape(day), escape(start), escape(end), escape(post)
)

private fun escape(text: String) = HtmlUtils.htmlEscape(text, "UTF-8")

private val BY_TIME = compareBy<Shift>({ it.day }, { it.start }, { it.shiftId })

// The saved plan supplies effective shift details, including organizer-created and edited shifts.
// Each recipient sees only their own schedule. Delivery failures cannot undo a saved plan.
class ShiftNotifications(
    private val emails: EmailService,
    private val title: (String) -> String?,
    private val enabled: Boolean = true,
    private val language: LanguageApi = LanguageApi.RO
) : PlanListener {
    private val log = LoggerFactory.getLogger(ShiftNotifications::class.java)

    override fun assignmentsChanged(
        event: String, before: Map<String, List<Shift>>, after: Map<String, List<Shift>>, snapshot: IntakeSnapshot
    ) {
        if (!enabled) return
        val people = snapshot.people().associateBy { it.personId }
        val eventTitle = escape(title(event) ?: event)
        for (personId in (before.keys + after.keys).sorted()) {
            val to = people[personId]?.address() ?: continue
            val previous = before[personId].orEmpty()
            val current = after[personId].orEmpty()
            notifyChange(to, eventTitle, previous, current)
        }
    }

    private fun notifyChange(to: String, title: String, previous: List<Shift>, current: List<Shift>) {
        val lost = changedShifts(previous, current)
        val gained = changedShifts(current, previous)
        when {
            lost.isEmpty() && gained.isEmpty() -> Unit
            lost.isEmpty() -> send(to, ShiftNoticeKind.ASSIGNED, title, gained, emptyList())
            gained.isEmpty() -> send(to, ShiftNoticeKind.REMOVED, title, lost, emptyList())
            else -> send(to, ShiftNoticeKind.CHANGED, title, current, lost)
        }
    }

    // Ignore capacity and assignment-source changes: neither changes the volunteer's own schedule.
    private fun changedShifts(shifts: List<Shift>, other: List<Shift>): List<Shift> {
        val otherLines = other.associate { it.shiftId to it.line() }
        return shifts.filter { otherLines[it.shiftId] != it.line() }
    }

    fun remind(event: String, person: Person, shifts: List<Shift>): CompletableFuture<Boolean> {
        val to = person.address()
        if (!enabled || to == null || shifts.isEmpty()) return CompletableFuture.completedFuture(false)
        val eventTitle = escape(title(event) ?: event)
        return send(to, ShiftNoticeKind.REMINDER, eventTitle, shifts, emptyList())
    }

    private fun Person.address() = email?.trim()?.takeIf { it.isNotEmpty() }

    private fun send(
        to: String, kind: ShiftNoticeKind, eventTitle: String, shifts: List<Shift>, previous: List<Shift>
    ): CompletableFuture<Boolean> {
        val delivery = try {
            emails.sendShiftNotification(
                to, kind, eventTitle, shifts.sortedWith(BY_TIME).map { it.line() },
                previous.sortedWith(BY_TIME).map { it.line() }, language
            )
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            CompletableFuture.failedFuture(e)
        }
        return delivery.handle { _, error ->
            if (error != null) log.warn("Shift {} email was not sent: {}", kind.key, error.javaClass.simpleName)
            error == null
        }
    }
}
