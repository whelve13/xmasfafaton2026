package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.fold

// Soft preference, applied after coverage so it can never cost any: inside one time slot, a person who asked for
// another post moves there (swapping with someone who did not ask for it, or into free room while the post they
// leave keeps its minimum). The same slot means the same availability and no new overlap. Pinned seats stay put.
// Sorted ids keep the result repeatable.
internal class PostPreferences(
    shifts: List<Shift>, people: List<Person>, private val seats: Map<String, MutableList<String>>,
    private val able: Set<Pair<String, String>>, private val pinned: Set<Pair<String, String>>
) {
    private val byId = people.associateBy { it.personId }
    private val shiftsById = shifts.associateBy { it.shiftId }
    private val slots = shifts.groupBy { Triple(it.day, it.start, it.end) }.values.filter { it.size > 1 }

    private fun prefers(personId: String, shift: Shift) =
        byId.getValue(personId).preferredPost?.let { fold(it) == fold(shift.post) } == true

    fun apply() {
        while (slots.any { slot -> slot.any { from -> slot.any { to -> improve(from, to) } } }) continue
    }

    // True when somebody moved from -> to.
    private fun improve(from: Shift, to: Shift): Boolean {
        val mover = seats.getValue(from.shiftId).sorted().firstOrNull { wants(it, from, to) }
        val partner = seats.getValue(to.shiftId).sorted().firstOrNull { gives(it, from, to) }
        val room = seats.getValue(to.shiftId).size < to.max && seats.getValue(from.shiftId).size > from.min
        val move = mover != null && from.shiftId != to.shiftId && (partner != null || room)
        if (mover != null && move) {
            seats.getValue(from.shiftId).remove(mover)
            seats.getValue(to.shiftId).add(mover)
            if (partner != null) {
                seats.getValue(to.shiftId).remove(partner)
                seats.getValue(from.shiftId).add(partner)
            }
        }
        return move
    }

    private fun wants(id: String, from: Shift, to: Shift) =
        id to from.shiftId !in pinned && prefers(id, to) && !prefers(id, from) &&
            id to to.shiftId in able && id !in seats.getValue(to.shiftId)

    private fun gives(id: String, from: Shift, to: Shift) =
        id to to.shiftId !in pinned && id to from.shiftId in able && !prefers(id, to) &&
            id !in seats.getValue(from.shiftId)
}
