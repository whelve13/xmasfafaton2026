package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.SafePerson
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.replacement.ReplacementRecord

enum class Source { AUTO, MANUAL }

enum class Status { PRESENT, LATE, ABSENT }

enum class Role { ORGANIZER, COORDINATOR, VOLUNTEER, NONE }

data class Assignment(val shiftId: String, val personId: String, val source: Source = Source.AUTO)

// One current record per assignment. rev counts real changes, so a retried save changes nothing.
data class Attendance(
    val shiftId: String, val personId: String, val status: Status,
    val arrival: String? = null, val departure: String? = null,
    val markedBy: String, val markedAt: Long, val rev: Int = 1
)

// Stored form: empty shiftIds means every shift. The API only creates that through allShifts = true.
data class Coordinator(val userId: String, val shiftIds: List<String> = emptyList())

data class AccountLink(val personId: String, val userId: String)

// A frozen copy of the roster. Only worked minutes are refreshed from attendance.
data class Publication(
    val publicId: String, val active: Boolean, val version: Int, val publishedAt: Long,
    val shifts: List<Shift>, val roster: List<Assignment>, val people: List<SafePerson>
)

data class PlanState(
    val version: Long = 0,
    val assignments: List<Assignment> = emptyList(),
    val attendance: List<Attendance> = emptyList(),
    val coordinators: List<Coordinator> = emptyList(),
    val links: List<AccountLink> = emptyList(),
    val publication: Publication? = null,
    // Organizer edits layered over the imported shifts, so they work after assignments exist.
    val customShifts: List<Shift> = emptyList(),
    val removedShifts: List<String> = emptyList(),
    val qrSecret: String? = null,
    val swaps: List<Swap> = emptyList(),
    val swapApproval: Boolean = false,
    val replacements: List<ReplacementRecord> = emptyList()
)

data class Account(val id: String, val name: String)

interface Accounts {
    fun byEmail(email: String): Account?
    fun byId(id: String): Account?
}

// Told after a plan change was saved, using the effective shifts before and after the change.
fun interface PlanListener {
    fun assignmentsChanged(
        event: String, before: Map<String, List<Shift>>, after: Map<String, List<Shift>>, snapshot: IntakeSnapshot
    )

    companion object {
        val NONE = PlanListener { _, _, _, _ -> }
    }
}

interface PlanStore {
    fun read(event: String): PlanState

    // Conditional on the stored plan version AND on the intake revision the plan was computed from.
    // Throws STALE_REVISION when either moved, so a plan built on older people or shifts is never saved.
    fun save(event: String, expected: Long, intakeRevision: Long, next: PlanState)
    fun linkedEvents(userId: String): List<String>
    fun coordinatedEvents(userId: String): List<String>
    fun publishedEvent(publicId: String): String?

    // Events that have at least one assignment. Used by the reminder job.
    fun plannedEvents(): List<String> = emptyList()
}
