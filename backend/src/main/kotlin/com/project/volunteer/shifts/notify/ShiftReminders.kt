package com.project.volunteer.shifts.notify

import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanStore
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.time.ZoneId
import java.time.format.DateTimeParseException
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.mapping.MongoId

// Remembers which reminders went out, so the hourly job and restarts never send one twice.
fun interface ReminderLog {
    // True only the first time a key is claimed.
    fun claim(key: String): Boolean
}

class MemoryReminderLog : ReminderLog {
    private val seen = mutableSetOf<String>()

    @Synchronized
    override fun claim(key: String) = seen.add(key)
}

@Document("shiftReminders")
data class ReminderRecord(@MongoId val key: String, val sentAt: Long)

class MongoReminderLog(private val mongo: MongoTemplate, private val clock: Clock = Clock.systemUTC()) : ReminderLog {
    override fun claim(key: String) = try {
        mongo.insert(ReminderRecord(key, clock.millis()))
        true
    } catch (_: DuplicateKeyException) {
        false
    }
}

// Sends one reminder per person and shift once the shift is within `lead` of starting.
// Shift days and times in the import are local times of `zone`.
class ShiftReminders(
    private val kit: PlanKit,
    private val store: PlanStore,
    private val notifications: ShiftNotifications,
    private val log: ReminderLog,
    private val lead: Duration = Duration.ofHours(DEFAULT_LEAD_HOURS),
    private val zone: ZoneId = ZoneId.of("Europe/Chisinau"),
    private val clock: Clock = Clock.systemUTC(),
    // The first day of the event. Imported shifts only say SAT or SUN, so the date is the first such
    // weekday on or after this one. Events with no known date get no reminders.
    private val eventStart: (String) -> LocalDate? = { null }
) {
    private val logger = LoggerFactory.getLogger(ShiftReminders::class.java)

    private fun date(day: String, base: LocalDate?): LocalDate? = when (day.uppercase()) {
        "SAT" -> base?.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        "SUN" -> base?.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        else -> try { LocalDate.parse(day) } catch (_: DateTimeParseException) { null }
    }

    private fun start(day: String, time: String, base: LocalDate?): LocalDateTime? = try {
        date(day, base)?.let { LocalDateTime.of(it, LocalTime.parse(time)) }
    } catch (_: DateTimeParseException) {
        null
    }

    // Returns how many reminders were sent.
    fun sendDue(): Int {
        val now = LocalDateTime.now(clock.withZone(zone))
        val horizon = now.plus(lead)
        var sent = 0
        for (event in store.plannedEvents()) {
            sent += try {
                remindEvent(event, now, horizon)
            } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
                logger.warn("Shift reminders skipped for event {}: {}", event, e.javaClass.simpleName)
                0
            }
        }
        if (sent > 0) logger.info("Sent {} shift reminders", sent)
        return sent
    }

    private fun remindEvent(event: String, now: LocalDateTime, horizon: LocalDateTime): Int {
        val plan = kit.load(event)
        val base = eventStart(event)
        var sent = 0
        for ((personId, seats) in plan.assignments.groupBy { it.personId }) {
            val person = plan.people[personId] ?: continue
            val due = seats.mapNotNull { plan.shifts[it.shiftId] }.filter {
                val at = start(it.day, it.start, base)
                at != null && at.isAfter(now) && !at.isAfter(horizon)
            }.filter { log.claim("$event|${it.shiftId}|$personId") }
            if (due.isNotEmpty() && notifications.remind(event, person, due)) sent++
        }
        return sent
    }

    private companion object {
        const val DEFAULT_LEAD_HOURS = 24L
    }
}
