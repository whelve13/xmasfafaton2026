package com.project.volunteer.shifts.notify

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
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
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.mapping.MongoId
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update

// A lease prevents concurrent attempts and lets a later scheduler run recover an interrupted send.
interface ReminderLog {
    fun claim(key: String): ReminderClaim?
    fun complete(claim: ReminderClaim)
    fun release(claim: ReminderClaim)
}

data class ReminderClaim(val key: String, val token: String)

private val CLAIM_LEASE = Duration.ofHours(1)

class MemoryReminderLog(private val clock: Clock = Clock.systemUTC()) : ReminderLog {
    private val records = mutableMapOf<String, ReminderRecord>()

    @Synchronized
    override fun claim(key: String): ReminderClaim? {
        val now = clock.millis()
        val old = records[key]
        if (old != null && (old.sentAt != null || (old.leaseUntil ?: 0) > now)) return null
        val token = UUID.randomUUID().toString()
        records[key] = ReminderRecord(key, token = token, leaseUntil = now + CLAIM_LEASE.toMillis())
        return ReminderClaim(key, token)
    }

    @Synchronized
    override fun complete(claim: ReminderClaim) {
        if (records[claim.key]?.token == claim.token) {
            records[claim.key] = ReminderRecord(claim.key, sentAt = clock.millis())
        }
    }

    @Synchronized
    override fun release(claim: ReminderClaim) {
        if (records[claim.key]?.token == claim.token) records.remove(claim.key)
    }
}

@Document("shiftReminders")
data class ReminderRecord(
    @MongoId val key: String,
    val sentAt: Long? = null,
    val token: String? = null,
    val leaseUntil: Long? = null
)

class MongoReminderLog(private val mongo: MongoTemplate, private val clock: Clock = Clock.systemUTC()) : ReminderLog {
    override fun claim(key: String): ReminderClaim? {
        val now = clock.millis()
        val token = UUID.randomUUID().toString()
        val leaseUntil = now + CLAIM_LEASE.toMillis()
        val acquired = try {
            mongo.insert(ReminderRecord(key, token = token, leaseUntil = leaseUntil))
            true
        } catch (_: DuplicateKeyException) {
            val expired = Query.query(Criteria.where("_id").`is`(key)
                .and("sentAt").`is`(null).and("leaseUntil").lte(now))
            mongo.updateFirst(expired, Update().set("token", token).set("leaseUntil", leaseUntil),
                ReminderRecord::class.java).matchedCount == 1L
        }
        return if (acquired) ReminderClaim(key, token) else null
    }

    override fun complete(claim: ReminderClaim) {
        mongo.updateFirst(owned(claim), Update().set("sentAt", clock.millis()).unset("token").unset("leaseUntil"),
            ReminderRecord::class.java)
    }

    override fun release(claim: ReminderClaim) {
        mongo.remove(owned(claim), ReminderRecord::class.java)
    }

    private fun owned(claim: ReminderClaim) = Query.query(
        Criteria.where("_id").`is`(claim.key).and("token").`is`(claim.token)
    )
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
        for ((personId, seats) in plan.allAssignments().groupBy { it.personId }) {
            val person = plan.people[personId] ?: continue
            val due = seats.mapNotNull { plan.shifts[it.shiftId] }.filter {
                val at = start(it.day, it.start, base)
                at != null && at.isAfter(now) && !at.isAfter(horizon)
            }.mapNotNull { shift ->
                log.claim("$event|${shift.shiftId}|$personId")?.let { shift to it }
            }
            if (due.isNotEmpty() && deliver(event, person, due)) sent++
        }
        return sent
    }

    private fun deliver(event: String, person: Person, due: List<Pair<Shift, ReminderClaim>>): Boolean {
        var delivered = false
        try {
            delivered = notifications.remind(event, person, due.map { it.first }).join()
            return delivered
        } finally {
            due.forEach { (_, claim) ->
                if (delivered) log.complete(claim) else log.release(claim)
            }
        }
    }

    private companion object {
        const val DEFAULT_LEAD_HOURS = 24L
    }
}
