package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64

private const val TOKEN_BYTES = 18
private val tokenPattern = Regex("""[A-Za-z0-9_-]{16,64}""")

// One difference between the published copy and the current draft. Organizer view only.
data class PublicationChange(val shiftId: String, val kind: String, val detail: String)

data class PublicationView(
    val published: Boolean, val active: Boolean, val publicId: String?, val path: String?,
    val version: Int, val publishedAt: Long?, val unpublishedChanges: Boolean,
    val changes: List<PublicationChange> = emptyList()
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

    // Compares the frozen copy with the draft: shift day, times, post and limits, and who is listed.
    // Only scheduled people are published. A replacement for an absence is not a published change.
    internal fun changesOf(p: Publication, plan: Plan): List<PublicationChange> {
        val before = p.shifts.associateBy { it.shiftId }
        val out = mutableListOf<PublicationChange>()
        for (id in (before.keys + plan.shifts.keys).toSortedSet()) {
            val old = before[id]
            val now = plan.shifts[id]
            when {
                old == null -> out += PublicationChange(id, "SHIFT_ADDED", describeShift(now))
                now == null -> out += PublicationChange(id, "SHIFT_REMOVED", describeShift(old))
                else -> out += shiftChanges(old, now)
            }
        }
        val labels = p.people.associate { it.personId to it.label } + plan.labels
        val was = p.roster.map { it.shiftId to it.personId }.toSet()
        val now = plan.assignments.map { it.shiftId to it.personId }.toSet()
        (now - was).sortedBy { it.first + it.second }.forEach { (shift, person) ->
            out += PublicationChange(shift, "VOLUNTEER_ADDED", labels[person] ?: "Volunteer")
        }
        (was - now).sortedBy { it.first + it.second }.forEach { (shift, person) ->
            out += PublicationChange(shift, "VOLUNTEER_REMOVED", labels[person] ?: "Volunteer")
        }
        return out
    }

    private fun describeShift(shift: Shift?) = shift?.let { "${it.post} ${it.day} ${it.start}-${it.end}" }.orEmpty()

    private fun shiftChanges(old: Shift, now: Shift): List<PublicationChange> = listOfNotNull(
        if (old.day != now.day || old.start != now.start || old.end != now.end) PublicationChange(
            now.shiftId, "TIME", "${old.day} ${old.start}-${old.end} -> ${now.day} ${now.start}-${now.end}"
        ) else null,
        if (old.post != now.post) PublicationChange(now.shiftId, "POST", "${old.post} -> ${now.post}") else null,
        if (old.min != now.min || old.max != now.max) PublicationChange(
            now.shiftId, "LIMITS", "${old.min}-${old.max} -> ${now.min}-${now.max}"
        ) else null
    )

    private fun describe(plan: Plan): PublicationView {
        val p = plan.state.publication ?: return PublicationView(false, false, null, null, 0, null, false)
        val changes = changesOf(p, plan)
        return PublicationView(
            true, p.active, p.publicId, "/program/${p.publicId}", p.version, p.publishedAt, changes.isNotEmpty(),
            changes
        )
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
            val seats = plan.assignments.map { it.copy(source = Source.AUTO) }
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
        val liveLabels by lazy {
            try {
                safeLabels(kit.load(event).people.values)
            } catch (_: IntakeError) {
                emptyMap()
            }
        }
        val shifts = p.shifts.sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId })).map { s ->
            val names = allWorked
                .filter { (shiftId, _) -> shiftId == s.shiftId }
                .map { (_, personId) -> labels[personId] ?: liveLabels[personId] ?: "Volunteer" }
                .sorted()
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
