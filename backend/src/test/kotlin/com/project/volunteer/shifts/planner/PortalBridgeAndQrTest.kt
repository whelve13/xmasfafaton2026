package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Window
import com.project.volunteer.shifts.intake.ImportService
import com.project.volunteer.shifts.intake.IntakeShift
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.PersonReview
import com.project.volunteer.shifts.replacement.ReplacementRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PortalBridgeAndQrTest {
    private class MemoryIntake(var snapshot: IntakeSnapshot) : IntakeStore {
        override fun requireOrganizer(event: String, actor: String) = Unit
        override fun read(event: String) = snapshot
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            snapshot = next
        }
    }

    @Test
    fun `currentShifts returns imported shifts before any plan exists`() {
        val shift = IntakeShift("S1", "SAT", "09:00", "12:00", "Gate", 1, 3)
        val store = MemoryIntake(IntakeSnapshot(revision = 1, shifts = listOf(shift)))
        val service = ImportService(store)

        val result = service.currentShifts("E1", "owner")
        assertEquals(listOf(shift), result)
    }

    @Test
    fun `public schedule falls back to live label for post-publish replacement volunteer`() {
        val h = Harness(spare = true)
        val initial = h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
        val targetShift = initial.shifts.first().shift
        val replaced = initial.shifts.first().volunteers.first().personId
        val pub = h.publication.publish("E1", "owner")

        // Add a brand-new volunteer after publish and assign them as an active replacement.
        val lateId = "p_late_repl"
        val lateRecord = PersonReview(
            personId = lateId,
            displayName = "Late Volunteer",
            email = "late@example.invalid",
            phone = "",
            age = "24",
            shirt = "M",
            notes = "",
            preferredPost = "",
            availability = "Sat 09:00-12:00",
            windows = listOf(Window("SAT", "09:00", "12:00")),
            sources = emptyList(),
            matches = emptyList(),
            warnings = emptyList()
        )
        h.intake.snapshot = h.intake.snapshot.copy(records = h.intake.snapshot.records + lateRecord)
        val state = h.store.read("E1")
        h.store.save("E1", state.version, state.revision, state.copy(
            replacements = listOf(
                ReplacementRecord(
                    shiftId = targetShift.shiftId,
                    replacedPersonId = replaced,
                    replacementPersonId = lateId,
                    confirmedBy = "owner",
                    confirmedAt = 1000L,
                    active = true,
                    attendance = Attendance(targetShift.shiftId, lateId, Status.PRESENT, null, null, "owner", 1000L)
                )
            )
        ))

        val schedule = h.publication.schedule(pub.publicId!!)
        val shiftOut = schedule.shifts.first { it.shiftId == targetShift.shiftId }
        assertTrue(shiftOut.volunteers.contains("Late"), "Expected live short label in volunteers list: ${shiftOut.volunteers}")
        assertEquals(shiftOut.volunteers.size, shiftOut.assigned)
        assertEquals(schedule.shifts.sumOf { it.assigned }, schedule.totals.assignedSeats)
    }
}
