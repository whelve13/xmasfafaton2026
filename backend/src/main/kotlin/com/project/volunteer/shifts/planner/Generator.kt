package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift

private typealias Pair2 = Pair<String, String>

// Deterministic planner. Minimum seats come first, most constrained shift first, and a blocked
// person can be moved out of the shift that blocks them when someone else can take that seat.
// Optional seats are filled afterwards, spread evenly. Every tie breaks on ids.
internal class Generator(
    private val shifts: List<Shift>,
    private val people: List<Person>,
    fixed: List<Assignment>,
    private val blocked: Map<String, List<Shift>> = emptyMap()
) {
    private val seats = shifts.associate { it.shiftId to mutableListOf<String>() }
    private val pinned = fixed.map { it.personId to it.shiftId }.toSet()
    private val sources = fixed.associate { (it.shiftId to it.personId) to it.source }
    private val able: Set<Pair2> = people.flatMap { p ->
        shifts.filter { p.availableFor(it) }.map { p.personId to it.shiftId }
    }.toSet()
    private val options = people.associate { p -> p.personId to shifts.count { p.personId to it.shiftId in able } }
    private val eligible = shifts.associate { s -> s.shiftId to people.count { it.personId to s.shiftId in able } }

    init {
        fixed.forEach { seats[it.shiftId]?.add(it.personId) }
    }

    fun run(fillOptional: Boolean): List<Assignment> {
        fillMinimum()
        if (fillOptional) fillOptional()
        PostPreferences(shifts, people, seats, able, pinned).apply()
        val plan = shifts.sortedBy { it.shiftId }.flatMap { s ->
            seats.getValue(s.shiftId).sorted().map { id ->
                Assignment(s.shiftId, id, sources[s.shiftId to id] ?: Source.AUTO)
            }
        }
        return enforce(plan)
    }

    // Last line of defence: the plan must have no duplicate seat, overlap, unavailable person or
    // overfull shift. Any automatic seat that breaks a rule is dropped (pinned seats are always kept), so an
    // unexpected search path can only cost coverage, never produce an invalid plan.
    private fun enforce(plan: List<Assignment>): List<Assignment> {
        val byShift = shifts.associateBy { it.shiftId }
        val byPerson = people.associateBy { it.personId }
        val kept = mutableListOf<Assignment>()
        for (seat in plan.sortedBy { if (it.personId to it.shiftId in pinned) 0 else 1 }) {
            val shift = byShift[seat.shiftId]
            val person = byPerson[seat.personId]
            val pinnedSeat = seat.personId to seat.shiftId in pinned
            val occupied = kept.filter { it.personId == seat.personId }.mapNotNull { byShift[it.shiftId] } +
                blocked[seat.personId].orEmpty()
            val bad = shift == null || kept.any { it.shiftId == seat.shiftId && it.personId == seat.personId } ||
                (!pinnedSeat && (person == null || refusal(person, shift, occupied,
                    kept.count { it.shiftId == seat.shiftId }) != null))
            if (!bad) kept += seat
        }
        return kept.sortedWith(compareBy({ it.shiftId }, { it.personId }))
    }

    private fun seated(shift: Shift) = seats.getValue(shift.shiftId).size

    private fun held(personId: String) =
        shifts.filter { personId in seats.getValue(it.shiftId) } + blocked[personId].orEmpty()

    private fun fits(person: Person, shift: Shift) =
        person.personId to shift.shiftId in able &&
            person.personId !in seats.getValue(shift.shiftId) &&
            blocked[person.personId].orEmpty().none { it.shiftId == shift.shiftId }

    private fun free(person: Person, shift: Shift) = held(person.personId).none { it.collides(shift) }

    private fun fillMinimum() {
        val order = shifts.sortedWith(
            compareBy({ eligible.getValue(it.shiftId) - it.min }, { it.day }, { it.start }, { it.shiftId })
        )
        var progress = true
        while (progress) {
            progress = false
            for (shift in order) {
                while (seated(shift) < shift.min && tryFill(shift, setOf(shift.shiftId), mutableSetOf())) {
                    progress = true
                }
            }
        }
    }

    private fun tryFill(shift: Shift, visited: Set<String>, banned: MutableSet<Pair2>): Boolean {
        val candidates = people.filter { fits(it, shift) && it.personId to shift.shiftId !in banned }
            .sortedWith(compareBy({ options.getValue(it.personId) }, { it.personId }))
        val open = candidates.firstOrNull { free(it, shift) }
        if (open != null) seats.getValue(shift.shiftId).add(open.personId)
        return open != null || candidates.any { displace(it, shift, visited, banned) }
    }

    // Move the person out of the single shift that blocks them, then refill that shift. The person is
    // reserved at the target first, so the refill (which may move others in turn) can never use them
    // twice. A failed attempt leaves no trace.
    private fun displace(person: Person, shift: Shift, visited: Set<String>, banned: MutableSet<Pair2>): Boolean {
        val blocker = held(person.personId).filter { it.collides(shift) }.singleOrNull()
        val pair = person.personId to blocker?.shiftId.orEmpty()
        if (blocker == null || blocker.shiftId in visited || pair in pinned) return false
        seats.getValue(blocker.shiftId).remove(person.personId)
        seats.getValue(shift.shiftId).add(person.personId)
        banned += pair
        val refilled = tryFill(blocker, visited + blocker.shiftId, banned)
        if (!refilled) {
            banned -= pair
            seats.getValue(shift.shiftId).remove(person.personId)
            seats.getValue(blocker.shiftId).add(person.personId)
        }
        return refilled
    }

    private fun fillOptional() {
        val order = shifts.sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId }))
        var added = true
        while (added) {
            added = false
            order.filter { seated(it) < it.max }.forEach { shift ->
                val pick = people.filter { fits(it, shift) && free(it, shift) }
                    .minWithOrNull(compareBy({ held(it.personId).size }, { it.personId }))
                if (pick != null) {
                    seats.getValue(shift.shiftId).add(pick.personId)
                    added = true
                }
            }
        }
    }
}
