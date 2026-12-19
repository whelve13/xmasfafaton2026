package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.replacement.CoverageInput
import com.project.volunteer.shifts.replacement.validateAbsenceCorrection
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.ZoneId

data class MarkRequest(
    val shiftId: String? = null, val personId: String? = null, val status: String? = null,
    val arrival: String? = null, val departure: String? = null, val expectedRev: Int? = null
)

data class MyShift(
    val shift: Shift,
    val status: String,
    val minutes: Int,
    val checkInCode: String? = null,
    val date: String? = null
)

data class MyEvent(
    val eventId: String,
    val title: String?,
    val shifts: List<MyShift>,
    val totalMinutes: Int,
    val total: String,
    val startDate: String? = null,
    val location: String? = null
)

data class CoordinatedEvent(
    val eventId: String,
    val title: String?,
    val shiftIds: List<String>,
    val startDate: String? = null,
    val location: String? = null
)

private const val CLEAR = "PENDING"

private fun Attendance.same(status: Status, arrival: String?, departure: String?) =
    this.status == status && this.arrival == arrival && this.departure == departure

private fun parseStatus(text: String): Status? {
    val clean = text.trim().uppercase()
    if (clean == CLEAR) return null
    return Status.entries.firstOrNull { it.name == clean }
        ?: throw IntakeError("INVALID_INPUT", "Status must be PRESENT, LATE, ABSENT or PENDING.", HTTP_BAD_REQUEST)
}

// Phone check-in, worked hours and the volunteer's own view.
class AttendanceService(
    private val kit: PlanKit, private val access: PlanAccess, private val store: PlanStore,
    private val titles: (String) -> String?, private val clock: Clock = Clock.systemUTC(),
    private val eventMeta: (String) -> CalendarEventMeta = { CalendarEventMeta(title = titles(it)) },
    private val zone: ZoneId = ZoneId.of(DEFAULT_SHIFT_TIMEZONE)
) {
    fun roster(event: String, actor: String): List<RosterEntry> {
        val operator = access.operator(event, actor)
        return rosterEntries(kit.load(event), operator.scope)
    }

    fun shiftRoster(event: String, actor: String, shiftId: String): RosterView {
        val operator = access.operator(event, actor)
        if (!operator.covers(shiftId)) forbidden()
        return rosterView(kit.load(event), shiftId)
    }

    // Saves one status for one assignment. Repeating the same request changes nothing.
    fun mark(event: String, actor: String, request: MarkRequest): RosterRow {
        val operator = access.operator(event, actor)
        val shiftId = required(request.shiftId, "shiftId")
        val personId = required(request.personId, "personId")
        if (!operator.covers(shiftId)) forbidden()
        val status = parseStatus(required(request.status, "status"))
        return kit.update(event) { plan ->
            val shift = plan.shifts[shiftId] ?: notFound("shift")
            val seat = plan.allAssignments().firstOrNull { it.shiftId == shiftId && it.personId == personId }
                ?: conflict("NOT_ASSIGNED", "That person is not assigned to this shift.")
            val old = plan.mark(seat.shiftId, seat.personId)
            if (request.expectedRev != null && request.expectedRev != (old?.rev ?: 0)) {
                conflict("STALE_MARK", "Someone else changed this check-in. Refresh and retry.")
            }
            if (old?.status == Status.ABSENT && status != Status.ABSENT) {
                validateAbsenceCorrection(
                    CoverageInput(
                        eventId = event, shift = shift,
                        assignments = plan.assignments, attendance = plan.state.attendance,
                        activeReplacements = plan.replacements, labels = plan.labels,
                        intakeRevision = plan.snapshot.revision, planVersion = plan.state.version
                    ),
                    personId
                )
            }
            val next = status?.let { build(shift, it, request.copy(personId = personId), old, actor) }
            val marks = if (next === old) plan.state.attendance else rewrite(plan.state.attendance, old, next)
            val state = plan.state.copy(attendance = marks)
            Change(state, rosterRow(Plan(event, plan.snapshot, state), seat))
        }
    }

    private fun rewrite(all: List<Attendance>, old: Attendance?, next: Attendance?) =
        all.filter { it !== old } + listOfNotNull(next)

    private fun build(
        shift: Shift, status: Status, request: MarkRequest, old: Attendance?, actor: String
    ): Attendance {
        val (arrival, departure) = checkTimes(shift, status, request.arrival, request.departure)
        if (old?.same(status, arrival, departure) == true) return old
        return Attendance(shift.shiftId, request.personId.orEmpty(), status, arrival, departure, actor,
            clock.millis(), (old?.rev ?: 0) + 1)
    }

    fun hours(event: String, actor: String): HoursView {
        access.organizer(event, actor)
        return hoursView(kit.load(event))
    }

    // Own assignments and own minutes only, resolved from the authenticated account.
    fun mine(actor: String): List<MyEvent> = store.linkedEvents(actor).mapNotNull { event ->
        val plan = runCatching { withSecret(event) }.getOrNull() ?: return@mapNotNull null
        val personId = plan.state.links.firstOrNull { it.userId == actor }?.personId ?: return@mapNotNull null
        val meta = eventMeta(event)
        val shifts = plan.allAssignments().filter { it.personId == personId }.mapNotNull { a ->
            plan.shifts[a.shiftId]?.let { shift ->
                val resolvedDate = resolveShiftDate(shift.day, meta.startDate)?.toString()
                MyShift(shift, statusOf(plan, a), plan.minutes(a), CheckInCodes.code(plan, a), resolvedDate)
            }
        }.sortedWith(compareBy({ it.date ?: it.shift.day }, { it.shift.start }, { it.shift.shiftId }))
        val total = shifts.sumOf { it.minutes }
        MyEvent(
            event,
            meta.title ?: titles(event),
            shifts,
            total,
            durationText(total),
            meta.startDate?.toString(),
            meta.location
        )
    }

    // RFC 5545 .ics export containing only the caller's own assigned shifts (no contacts or check-in secrets).
    fun calendar(actor: String, eventId: String? = null, shiftId: String? = null): Pair<String, ByteArray> {
        val linked = store.linkedEvents(actor)
        if (eventId != null && eventId !in linked) notFound("event")
        val targets = if (eventId != null) listOf(eventId) else linked
        val collected = targets.mapNotNull { target ->
            runCatching { kit.load(target) }.getOrNull()?.let { plan ->
                calendarItemsForEvent(plan, target, actor, eventMeta(target), zone, shiftId)
            }
        }
        val items = collected.flatMap { it.first }
        val hasAssignedMatch = collected.any { it.second }
        if (items.isEmpty()) {
            if (hasAssignedMatch) {
                conflict("EVENT_DATE_MISSING", "This event does not have a start date set for calendar export.")
            }
            notFound("shift")
        }
        val firstMeta = items.first().meta
        val fileName = calendarFileName(firstMeta.title, eventId, shiftId)
        val calName = if (eventId != null) {
            firstMeta.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Volunteer Shifts"
        } else {
            "Volunteer Shifts"
        }
        return fileName to buildIcs(items, zone, clock, calName).toByteArray(StandardCharsets.UTF_8)
    }

    // The scan codes need a per-event secret. It is created the first time a volunteer asks.
    private fun withSecret(event: String): Plan = kit.update(event) { plan ->
        if (plan.state.qrSecret != null) {
            Change(plan.state, plan)
        } else {
            val next = plan.state.copy(qrSecret = CheckInCodes.newSecret())
            Change(next, Plan(event, plan.snapshot, next))
        }
    }

    fun coordinated(actor: String): List<CoordinatedEvent> = store.coordinatedEvents(actor).mapNotNull { event ->
        val own = store.read(event).coordinators.filter { it.userId == actor }
        if (own.isEmpty()) {
            null
        } else {
            val meta = eventMeta(event)
            val shiftIds = if (own.any { it.shiftIds.isEmpty() }) {
                emptyList()
            } else {
                own.flatMap { it.shiftIds }.distinct().sorted()
            }
            CoordinatedEvent(
                event,
                meta.title ?: titles(event),
                shiftIds,
                meta.startDate?.toString(),
                meta.location
            )
        }
        val all = own.any { it.shiftIds.isEmpty() }
        if (own.isEmpty()) null else CoordinatedEvent(event, titles(event), all,
            if (all) emptyList() else own.flatMap { it.shiftIds }.distinct().sorted())
    }
}
