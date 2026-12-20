package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.replacement.ReplacementRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReplacementIntegrityTest {
    @Test
    fun `regenerate does not double-book an active replacement`() {
        val h = Harness(spare = true)
        val initial = h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
        val targetShift = initial.shifts.first().shift
        val replaced = initial.shifts.first().volunteers.first().personId
        val replId = h.personId("Dee")

        // Record Dee as an active replacement on targetShift.
        h.store.save("E1", h.store.read("E1").version, h.store.read("E1").revision, h.store.read("E1").copy(
            replacements = listOf(
                ReplacementRecord(
                    shiftId = targetShift.shiftId,
                    replacedPersonId = replaced,
                    replacementPersonId = replId,
                    confirmedBy = "owner",
                    confirmedAt = 1000L,
                    active = true
                )
            )
        ))

        val regenerated = h.plans.generate("E1", "owner", GenerateRequest(fillOptional = true))
        val seatOnSameShift = regenerated.shifts
            .first { it.shift.shiftId == targetShift.shiftId }
            .volunteers
            .any { it.personId == replId }

        assertTrue(!seatOnSameShift, "Expected active replacement $replId not to be double-booked on ${targetShift.shiftId}")
    }

    @Test
    fun `public schedule volunteers list includes active replacements matching workedMinutes`() {
        val h = Harness(spare = true)
        val initial = h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
        val targetShift = initial.shifts.first().shift
        val replaced = initial.shifts.first().volunteers.first().personId
        val replId = h.personId("Dee")
        val pub = h.publication.publish("E1", "owner")

        val currentState = h.store.read("E1")
        h.store.save("E1", currentState.version, currentState.revision, currentState.copy(
            replacements = listOf(
                ReplacementRecord(
                    shiftId = targetShift.shiftId,
                    replacedPersonId = replaced,
                    replacementPersonId = replId,
                    confirmedBy = "owner",
                    confirmedAt = 1000L,
                    active = true,
                    attendance = Attendance(targetShift.shiftId, replId, Status.PRESENT, null, null, "owner", 1000L)
                )
            )
        ))

        val schedule = h.publication.schedule(pub.publicId!!)
        val shiftOut = schedule.shifts.first { it.shiftId == targetShift.shiftId }
        assertTrue(shiftOut.volunteers.size == shiftOut.assigned)
        assertTrue(schedule.totals.workedMinutes >= shiftOut.volunteers.size * 60)
        assertEquals(schedule.shifts.sumOf { it.assigned }, schedule.totals.assignedSeats)
    }
}
