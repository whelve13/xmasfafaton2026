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

// A coordinator grant for one event. allShifts must be true for whole-event access: an empty shiftIds
// list is never read as "every shift". enrollmentId pins the grant to the enrollment it was given for,
// so withdrawing and enrolling again does not bring old rights back. Grants saved before these fields
// existed have no enrollmentId and give no access until the organizer grants them again.
data class Coordinator(
    val userId: String, val shiftIds: List<String> = emptyList(), val allShifts: Boolean = false,
    val enrollmentId: String? = null, val grantedAt: Long? = null
)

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

data class Account(val id: String, val name: String, val volunteer: Boolean = true)

interface Accounts {
    fun byEmail(email: String): Account?
    fun byId(id: String): Account?
}

// Portal enrollments, by account id. Only an enrollment the account holds itself counts: CSV rows
// without an account never qualify, and nothing here matches on names or emails.
fun interface Memberships {
    // The id of the account's current enrollment in the event when it is ENROLLED, CONFIRMED or
    // COMPLETED, otherwise null. Withdrawing deletes the enrollment, so it answers null afterwards.
    fun activeEnrollment(event: String, userId: String): String?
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
