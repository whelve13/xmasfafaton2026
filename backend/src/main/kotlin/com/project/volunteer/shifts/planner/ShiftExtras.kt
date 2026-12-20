package com.project.volunteer.shifts.planner

import com.project.volunteer.enrollment.AttendanceStatus
import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.PortalEnrollmentSync
import com.project.volunteer.shifts.intake.emailKey
import com.project.volunteer.shifts.intake.phoneKey
import com.project.volunteer.users.repository.UserRepository
import java.util.Base64
import com.project.volunteer.shifts.replacement.ConfirmReplacementBody
import com.project.volunteer.shifts.replacement.RecommendationQuery
import com.project.volunteer.shifts.replacement.RecommendationReasonCode
import com.project.volunteer.shifts.replacement.ReplacementCandidateView
import com.project.volunteer.shifts.replacement.ReplacementService
import java.time.Clock

data class ScanRequest(val code: String? = null)

// One ranked replacement suggestion. Safe label only: no contacts, age, notes or account data.
data class ReplacementOption(
    val personId: String, val label: String, val rank: Int, val bestMatch: Boolean,
    val preferredPostMatch: Boolean, val reasons: List<RecommendationReasonCode>
)

// personId is the volunteer who takes over. absentPersonId is optional when only one absence is open.
data class CoverRequest(val personId: String? = null, val absentPersonId: String? = null)

internal fun spreadsheetSafe(text: String): String {
    val value = if (text.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$text" else text
    return if (value.any { it in ",\"\n\r" }) "\"" + value.replace("\"", "\"\"") + "\"" else value
}

// Extras around absences, QR check-in and export. Coordinators may use the first three inside
// their scope. The export is for organizers.
class ShiftExtras(
    private val kit: PlanKit,
    private val access: PlanAccess,
    private val clock: Clock = Clock.systemUTC(),
    private val enrollments: EnrollmentRepository? = null,
    private val users: UserRepository? = null,
    private val portalSync: PortalEnrollmentSync = PortalEnrollmentSync.NONE
) {
    private val replacement = ReplacementService(kit, access, clock)

    // People who could take over now, from the same eligibility and capacity rules as a replacement
    // confirmation: available, not busy elsewhere, and the shift is short once absences are counted.
    // The order is the replacement engine's ranking, kept as it is (preferred post, then least assigned
    // time, then fewest shifts, then id). Reasons are the engine's own codes, never made up here.
    fun replacements(event: String, actor: String, shiftId: String, absentPersonId: String? = null):
        List<ReplacementOption> {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        val absent = absentPersonId?.trim()?.takeIf { it.isNotEmpty() }
        if (absent != null && coveredAbsence(kit.load(event), shiftId, absent)) {
            conflict("VACANCY_ALREADY_FILLED", "This absence is already covered by a replacement.")
        }
        val query = RecommendationQuery(absentPersonId = absent, includeAll = true)
        val ranked = replacement.candidates(event, shiftId, query).candidates
        return ranked.mapIndexed { index, option ->
            ReplacementOption(option.personId, option.label, index + 1,
                index == 0 && leads(option, ranked.getOrNull(1)), option.preferredPostMatch,
                option.reasons.map { reason -> reason.code })
        }
    }

    private fun coveredAbsence(plan: Plan, shiftId: String, absentId: String) = plan.replacements.any {
        it.shiftId == shiftId && it.replacedPersonId == absentId &&
            (it.attendance ?: plan.mark(shiftId, it.replacementPersonId))?.status != Status.ABSENT
    }

    // "Best match" only when the first candidate is ahead on a real criterion, not by the id tie-break.
    private fun leads(first: ReplacementCandidateView, next: ReplacementCandidateView?): Boolean {
        if (next == null) return first.preferredPostMatch
        return (first.preferredPostMatch && !next.preferredPostMatch) ||
            (first.preferredPostMatch == next.preferredPostMatch && first.assignedMinutes < next.assignedMinutes) ||
            (first.preferredPostMatch == next.preferredPostMatch && first.assignedMinutes == next.assignedMinutes &&
                first.assignedShiftCount < next.assignedShiftCount)
    }

    // Covering an absence is the same thing as confirming a replacement: one record, one headcount,
    // one set of capacity checks. The absent volunteer keeps their seat and their absent mark. When
    // absentPersonId is left out, the only uncovered absence of the shift is used (a retry of an
    // earlier cover finds its own absence again, so repeating the call changes nothing).
    fun cover(event: String, actor: String, shiftId: String, personId: String, absentPersonId: String? = null):
        RosterView {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        val absent = absentPersonId?.trim()?.takeIf { it.isNotEmpty() }
            ?: pickAbsence(kit.load(event), shiftId, personId)
        replacement.confirm(event, shiftId, actor, ConfirmReplacementBody(absent, personId)) { plan ->
            if (!access.operatorIn(plan, actor).covers(shiftId)) forbidden()
        }
        return rosterView(kit.load(event), shiftId)
    }

    private fun pickAbsence(plan: Plan, shiftId: String, replacementId: String): String {
        val mine = plan.replacements.firstOrNull {
            it.shiftId == shiftId &&
                it.replacementPersonId == replacementId &&
                (it.attendance ?: plan.mark(shiftId, it.replacementPersonId))?.status != Status.ABSENT
        }
        if (mine != null) return mine.replacedPersonId
        val covered = plan.replacements.filter {
            it.shiftId == shiftId &&
                (it.attendance ?: plan.mark(shiftId, it.replacementPersonId))?.status != Status.ABSENT
        }.map { it.replacedPersonId }.toSet()
        val open = plan.seats(shiftId).map { it.personId }.filter {
            plan.mark(shiftId, it)?.status == Status.ABSENT && it !in covered
        }.sorted()
        return when (open.size) {
            0 -> conflict("NOT_ABSENT", "Nobody on this shift is marked absent, so there is no seat to cover.")
            1 -> open.single()
            else -> throw IntakeError(
                "AMBIGUOUS_ABSENCE", "More than one absence is open. Send absentPersonId.", HTTP_BAD_REQUEST
            )
        }
    }

    // Marks a volunteer present from either a signed shift HMAC code or a portal Base64(enrollmentId) QR.
    // Repeats and earlier marks are kept as they are.
    fun scan(event: String, actor: String, shiftId: String, request: ScanRequest): RosterRow {
        if (!access.operator(event, actor).covers(shiftId)) forbidden()
        val given = request.code.orEmpty().trim()
        val hmacRow = kit.update(event) { plan ->
            if (!access.operatorIn(plan, actor).covers(shiftId)) forbidden()
            val seat = plan.allAssignments().firstOrNull {
                it.shiftId == shiftId && CheckInCodes.matches(plan, it, given)
            } ?: return@update Change(plan.state, null)
            val state = if (plan.mark(shiftId, seat.personId) != null) {
                plan.state
            } else {
                val mark = Attendance(shiftId, seat.personId, Status.PRESENT, null, null, actor, clock.millis())
                plan.state.copy(attendance = plan.state.attendance + mark)
            }
            val updatedPlan = Plan(event, plan.snapshot, state)
            markMatchingEnrollmentPresent(event, updatedPlan, seat.personId)
            Change(state, rosterRow(updatedPlan, seat))
        }
        if (hmacRow != null) return hmacRow
        return scanPortalQr(event, actor, shiftId, given)
    }

    private fun scanPortalQr(event: String, actor: String, shiftId: String, encoded: String): RosterRow {
        val repo = enrollments
            ?: throw IntakeError("INVALID_CODE", "This code does not belong to this shift.", HTTP_NOT_FOUND)
        val enrollmentId = try {
            String(Base64.getDecoder().decode(encoded), Charsets.UTF_8).trim()
        } catch (_: IllegalArgumentException) {
            throw IntakeError("INVALID_CODE", "This code does not belong to this shift.", HTTP_NOT_FOUND)
        }
        val enrollment = repo.findById(enrollmentId).orElse(null)?.takeIf { it.eventId == event }
            ?: throw IntakeError("INVALID_CODE", "This code does not belong to this shift.", HTTP_NOT_FOUND)

        portalSync.sync(event)
        if (enrollment.attendanceStatus == AttendanceStatus.PENDING) {
            repo.save(enrollment.copy(attendanceStatus = AttendanceStatus.PRESENT, checkedInAt = clock.instant()))
        }

        val user = enrollment.userId?.let { users?.findById(it)?.orElse(null) }
        val normEmail = emailKey(user?.email ?: enrollment.guestEmail.orEmpty()).orEmpty()
        val normPhone = phoneKey(user?.phoneNumber ?: enrollment.guestPhone.orEmpty()).orEmpty()

        return kit.update(event) { plan ->
            if (!access.operatorIn(plan, actor).covers(shiftId)) forbidden()
            if (shiftId !in plan.shifts) notFound("shift")
            val person = plan.snapshot.records.firstOrNull { r ->
                (normEmail.isNotEmpty() && emailKey(r.email) == normEmail) ||
                    (normPhone.isNotEmpty() && phoneKey(r.phone) == normPhone)
            } ?: throw IntakeError("INVALID_CODE", "This code does not belong to this shift.", HTTP_NOT_FOUND)

            val existingSeat = plan.allAssignments().firstOrNull {
                it.shiftId == shiftId && it.personId == person.personId
            }
            val seat = existingSeat ?: Assignment(shiftId, person.personId, Source.MANUAL)
            val nextAssignments = if (existingSeat != null) plan.state.assignments else plan.state.assignments + seat
            val nextAttendance = if (plan.mark(shiftId, seat.personId) != null) {
                plan.state.attendance
            } else {
                plan.state.attendance + Attendance(
                    shiftId, seat.personId, Status.PRESENT, null, null, actor, clock.millis()
                )
            }
            val nextState = plan.state.copy(assignments = nextAssignments, attendance = nextAttendance)
            Change(nextState, rosterRow(Plan(event, plan.snapshot, nextState), seat))
        }
    }

    private fun markMatchingEnrollmentPresent(event: String, plan: Plan, personId: String) {
        val repo = enrollments ?: return
        val record = plan.snapshot.records.firstOrNull { it.personId == personId } ?: return
        val linkedUserId = plan.state.links.firstOrNull { it.personId == personId }?.userId
        val pEmail = emailKey(record.email).orEmpty()
        val pPhone = phoneKey(record.phone).orEmpty()
        val match = repo.findByEventId(event).firstOrNull { e ->
            (linkedUserId != null && e.userId == linkedUserId) ||
                (pEmail.isNotEmpty() && emailKey(e.guestEmail.orEmpty()) == pEmail) ||
                (pPhone.isNotEmpty() && phoneKey(e.guestPhone.orEmpty()) == pPhone)
        } ?: return
        if (match.attendanceStatus == AttendanceStatus.PENDING) {
            repo.save(match.copy(attendanceStatus = AttendanceStatus.PRESENT, checkedInAt = clock.instant()))
        }
    }

    // One row per assignment. Names and hours only: never contacts or age.
    fun hoursCsv(event: String, actor: String): String {
        access.organizer(event, actor)
        val plan = kit.load(event)
        val rows = plan.allAssignments().sortedWith(
            compareBy({ it.shiftId }, { plan.people.getValue(it.personId).displayName })
        )
        val lines = rows.map { a ->
            val shift = plan.shifts.getValue(a.shiftId)
            val cells = listOf(plan.people.getValue(a.personId).displayName, shift.shiftId, shift.post, shift.day,
                shift.start, shift.end, statusOf(plan, a), plan.minutes(a).toString())
            cells.joinToString(",", transform = ::spreadsheetSafe)
        }
        return (listOf("name,shift,post,day,start,end,status,minutes") + lines).joinToString("\r\n") + "\r\n"
    }
}
