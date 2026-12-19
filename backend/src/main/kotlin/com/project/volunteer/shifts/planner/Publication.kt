package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.intake.IntakeError
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64

private const val TOKEN_BYTES = 18
private val tokenPattern = Regex("""[A-Za-z0-9_-]{16,64}""")

data class PublicationView(
    val published: Boolean, val active: Boolean, val publicId: String?, val path: String?,
    val version: Int, val publishedAt: Long?, val unpublishedChanges: Boolean
)

// Only what the public may see: first names, seats, coverage and worked minutes.
data class PublicShift(
    val shiftId: String, val day: String, val start: String, val end: String, val post: String,
    val min: Int, val max: Int, val assigned: Int, val missing: Int, val covered: Boolean,
    val volunteers: List<String>
)

data class PublicTotals(
    val shifts: Int, val requiredSeats: Int, val assignedSeats: Int, val missingSeats: Int,
    val workedMinutes: Int, val workedLabel: String
)

data class PublicSchedule(
    val publicId: String, val title: String?, val version: Int, val publishedAt: Long,
    val shifts: List<PublicShift>, val totals: PublicTotals
)

private fun gone(): Nothing = throw IntakeError("NOT_FOUND", "This schedule is not available.", HTTP_NOT_FOUND)

class PublicationService(
    private val kit: PlanKit, private val access: PlanAccess, private val store: PlanStore,
    private val titles: (String) -> String?, private val clock: Clock = Clock.systemUTC()
) {
    private val random = SecureRandom()

    private fun token(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun describe(plan: Plan): PublicationView {
        val p = plan.state.publication ?: return PublicationView(false, false, null, null, 0, null, false)
        val dirty = p.roster.toSet() != plan.allAssignments().map { it.copy(source = Source.AUTO) }.toSet()
        return PublicationView(true, p.active, p.publicId, "/program/${p.publicId}", p.version, p.publishedAt, dirty)
    }

    fun state(event: String, actor: String): PublicationView {
        access.organizer(event, actor)
        return describe(kit.load(event))
    }

    // Freezes the current plan. Publishing again replaces the frozen copy and keeps the link.
    fun publish(event: String, actor: String): PublicationView {
        access.organizer(event, actor)
        kit.update(event) { plan ->
            val old = plan.state.publication
            val seats = plan.allAssignments().map { it.copy(source = Source.AUTO) }
            val people = seats.map { it.personId }.distinct()
                .map { SafePerson(it, plan.labels.getValue(it)) }
            val next = Publication(old?.publicId ?: token(), true, (old?.version ?: 0) + 1, clock.millis(),
                plan.shifts.values.sortedBy { it.shiftId }, seats.sortedBy { it.shiftId + it.personId }, people)
            Change(plan.state.copy(publication = next), Unit)
        }
        return describe(kit.load(event))
    }

    fun withdraw(event: String, actor: String): PublicationView {
        access.organizer(event, actor)
        kit.update(event) { plan ->
            Change(plan.state.copy(publication = plan.state.publication?.copy(active = false)), Unit)
        }
        return describe(kit.load(event))
    }

    // Anonymous read. Same answer for a wrong, malformed or withdrawn link.
    fun schedule(publicId: String): PublicSchedule {
        if (!tokenPattern.matches(publicId)) gone()
        val event = store.publishedEvent(publicId) ?: gone()
        val state = store.read(event)
        val p = state.publication?.takeIf { it.active && it.publicId == publicId } ?: gone()
        val labels = p.people.associate { it.personId to it.label }
        val publishedShiftIds = p.shifts.map { it.shiftId }.toSet()
        val rosterKeys = p.roster.map { it.shiftId to it.personId }.toSet()
        val extraRepls = state.replacements.filter {
            it.active && it.shiftId in publishedShiftIds && (it.shiftId to it.replacementPersonId) !in rosterKeys
        }.distinctBy { it.shiftId to it.replacementPersonId }
        val allWorked = p.roster.map { it.shiftId to it.personId } +
            extraRepls.map { it.shiftId to it.replacementPersonId }
        val minutes = allWorked.sumOf { (shiftId, personId) ->
            val shift = p.shifts.firstOrNull { it.shiftId == shiftId }
            val replMark = extraRepls.firstOrNull {
                it.shiftId == shiftId && it.replacementPersonId == personId
            }?.attendance
            val mark = replMark ?: state.attendance.firstOrNull { it.shiftId == shiftId && it.personId == personId }
            if (shift == null) 0 else workedMinutes(shift, mark)
        }
        val shifts = p.shifts.sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId })).map { s ->
            val names = p.roster.filter { it.shiftId == s.shiftId }.mapNotNull { labels[it.personId] }.sorted()
            val missing = maxOf(0, s.min - names.size)
            PublicShift(
                s.shiftId, s.day, s.start, s.end, s.post, s.min, s.max, names.size, missing, missing == 0, names
            )
        }
        val totals = PublicTotals(shifts.size, shifts.sumOf { it.min }, shifts.sumOf { it.assigned },
            shifts.sumOf { it.missing }, minutes, durationText(minutes))
        return PublicSchedule(publicId, titles(event), p.version, p.publishedAt, shifts, totals)
    }
}
