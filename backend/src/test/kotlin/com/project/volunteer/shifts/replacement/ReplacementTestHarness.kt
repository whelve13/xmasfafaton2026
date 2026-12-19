package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.contracts.Window
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.PersonReview
import com.project.volunteer.shifts.intake.Signup
import com.project.volunteer.shifts.planner.Account
import com.project.volunteer.shifts.planner.Accounts
import com.project.volunteer.shifts.planner.Assignment
import com.project.volunteer.shifts.planner.Attendance
import com.project.volunteer.shifts.planner.AttendanceService
import com.project.volunteer.shifts.planner.Coordinator
import com.project.volunteer.shifts.planner.HTTP_CONFLICT
import com.project.volunteer.shifts.planner.HTTP_FORBIDDEN
import com.project.volunteer.shifts.planner.MemoryPlanStore
import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanService
import com.project.volunteer.shifts.planner.PlanState
import com.project.volunteer.shifts.planner.PublicationService
import com.project.volunteer.shifts.planner.ShiftExtras
import com.project.volunteer.shifts.planner.Status
import com.project.volunteer.shifts.planner.SwapObserver
import com.project.volunteer.shifts.planner.SwapService
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

internal fun personReview(
    id: String,
    name: String,
    windows: List<Window>,
    preferredPost: String = "",
    email: String = "$id@example.invalid",
    warnings: List<String> = emptyList()
): PersonReview = PersonReview(
    personId = id,
    displayName = name,
    email = email,
    phone = "+37369000${id.hashCode().and(0xFF).toString().padStart(3, '0')}",
    age = "24",
    shirt = "M",
    notes = "private note for $name",
    preferredPost = preferredPost,
    availability = "synthetic availability",
    windows = windows,
    sources = listOf(Signup(2, "2026-12-01 10:00", name, email, "", "24", "synthetic", preferredPost, "M", "note")),
    matches = emptyList(),
    warnings = warnings
)

internal fun markOf(
    shiftId: String,
    personId: String,
    status: Status,
    arrival: String? = null,
    departure: String? = null
): Attendance = Attendance(
    shiftId = shiftId,
    personId = personId,
    status = status,
    arrival = arrival,
    departure = departure,
    markedBy = "coord",
    markedAt = 1_700_000_000_000L,
    rev = 1
)

internal class FakeIntakeStore(
    private val snapshots: MutableMap<String, IntakeSnapshot>,
    private val owners: Map<String, String>
) : IntakeStore {
    override fun requireOrganizer(event: String, actor: String) {
        if (owners[event] != actor) {
            throw IntakeError("FORBIDDEN", "Only the event organizer may access this data.", HTTP_FORBIDDEN)
        }
    }

    override fun read(event: String): IntakeSnapshot = snapshots[event] ?: IntakeSnapshot()

    override fun save(event: String, expected: Long, next: IntakeSnapshot) {
        val current = read(event)
        if (current.revision != expected) {
            throw IntakeError("STALE_REVISION", "Intake revision changed.", HTTP_CONFLICT)
        }
        snapshots[event] = next
    }

    fun put(event: String, snapshot: IntakeSnapshot) {
        snapshots[event] = snapshot
    }
}

internal class FakeAccountsMap(private val accounts: Map<String, Account>) : Accounts {
    override fun byEmail(email: String) = accounts[email.lowercase()]
    override fun byId(id: String) = accounts.values.firstOrNull { it.id == id }
}

// Test-only atomic replacement repository simulating shared-store concurrency semantics.
internal class InMemoryReplacementRepository(
    private val intake: IntakeStore,
    private val planStore: MemoryPlanStore
) : ReplacementRepository {
    private val records = mutableListOf<ReplacementRecord>()

    @Synchronized
    override fun listForEvent(eventId: String): List<ReplacementRecord> =
        records.filter { it.eventId == eventId }

    @Synchronized
    override fun listForShift(eventId: String, shiftId: String): List<ReplacementRecord> =
        records.filter { it.eventId == eventId && it.shiftId == shiftId }

    private fun conflict(code: String, message: String): Nothing =
        throw IntakeError(code, message, HTTP_CONFLICT)

    @Synchronized
    override fun saveReplacement(
        eventId: String,
        expectedIntakeRevision: Long,
        expectedPlanVersion: Long,
        record: ReplacementRecord
    ): ReplacementRecord {
        if (intake.read(eventId).revision != expectedIntakeRevision) {
            conflict("STALE_INTAKE_REVISION", "Intake changed.")
        }
        if (planStore.read(eventId).version != expectedPlanVersion) {
            conflict("STALE_PLAN", "Plan changed.")
        }
        val existing = records.firstOrNull {
            it.active && it.eventId == eventId &&
                it.shiftId == record.shiftId && it.replacedPersonId == record.replacedPersonId
        }
        if (existing != null) {
            if (existing.replacementPersonId == record.replacementPersonId) return existing
            conflict("VACANCY_ALREADY_FILLED", "Vacancy already filled.")
        }
        records += record
        return record
    }

    @Synchronized
    fun updateAttendance(replacementId: String, attendance: Attendance) {
        val index = records.indexOfFirst { it.replacementId == replacementId }
        if (index >= 0) {
            records[index] = records[index].copy(attendance = attendance)
        }
    }
}

internal class ReplacementHarness {
    val regShift = Shift("S1", "SAT", "09:00", "12:00", "Înregistrare", 3, 3)
    val infoShift = Shift("S2", "SAT", "12:00", "15:00", "Info-point", 1, 2)
    val overlapShift = Shift("S3", "SAT", "10:00", "13:00", "Logistică", 1, 2)
    val shortShift = Shift("S4", "SUN", "09:00", "11:00", "Înregistrare", 1, 2)
    val emptyShift = Shift("S5", "SUN", "18:00", "20:00", "Demontare", 1, 2)

    val allDaySat = listOf(Window("SAT", "08:00", "18:00"))
    val allWeekend = listOf(Window("SAT", "08:00", "18:00"), Window("SUN", "08:00", "21:00"))

    val ana = personReview("p_ana", "Ana Popa", allDaySat, "Înregistrare")
    val maria = personReview("p_maria", "Maria Rusu", allDaySat, "Înregistrare")
    val alex = personReview("p_alex", "Alex Dima", allDaySat, "Înregistrare")
    val candPref = personReview("p_elena", "Elena Barbu", allDaySat, "Înregistrare")
    val candLight = personReview("p_dan", "Dan Moraru", allWeekend, "Logistică")
    val candHeavy = personReview("p_ioana", "Ioana Lupu", allWeekend, "Logistică")
    val candBackToBack = personReview("p_radu", "Radu Matei", allDaySat, "Înregistrare")
    val candOverlap = personReview("p_victor", "Victor Stan", allDaySat, "Înregistrare")
    val candPartial = personReview("p_nina", "Nina Cojoc", listOf(Window("SAT", "09:00", "11:00")), "Înregistrare")
    val candSkipped = personReview("p_paul", "Paul Negru", allDaySat, "Înregistrare")
    val candExcluded = personReview("p_kim", "Kim Zero", emptyList(), "Înregistrare", warnings = listOf("Precizați"))
    val otherEventPerson = personReview("p_other", "Oleg Extern", allWeekend, "Înregistrare")

    val eventId = "E-DEMO"
    val otherEventId = "E-OTHER"

    val defaultSnapshot = IntakeSnapshot(
        revision = 1,
        shifts = listOf(regShift, infoShift, overlapShift, shortShift, emptyShift),
        records = listOf(
            ana, maria, alex, candPref, candLight, candHeavy,
            candBackToBack, candOverlap, candPartial, candSkipped, candExcluded
        ),
        skipped = listOf(candSkipped.personId, candExcluded.personId),
        manualSkips = setOf(candSkipped.personId)
    )

    val otherSnapshot = IntakeSnapshot(
        revision = 1,
        shifts = listOf(regShift),
        records = listOf(otherEventPerson)
    )

    val intake = FakeIntakeStore(
        mutableMapOf(eventId to defaultSnapshot, otherEventId to otherSnapshot),
        mapOf(eventId to "owner", otherEventId to "other-owner")
    )
    val planStore = MemoryPlanStore { intake.read(it).revision }
    val accounts = FakeAccountsMap(
        mapOf(
            "coord@example.invalid" to Account("coord", "Coordinator Cleo"),
            "vol@example.invalid" to Account("vol", "Volunteer Val"),
            "ana@example.invalid" to Account("ana-user", "Ana Popa"),
            "dan@example.invalid" to Account("dan-user", "Dan Moraru"),
            "elena@example.invalid" to Account("elena-user", "Elena Barbu")
        )
    )
    val kit = PlanKit(intake, planStore)
    val access = PlanAccess(intake, planStore, accounts, kit)
    val plans = PlanService(kit, access)
    val clock: Clock = Clock.fixed(Instant.parse("2026-12-19T09:30:00Z"), ZoneOffset.UTC)
    val attendance = AttendanceService(kit, access, planStore, { "Demo Event" }, clock)
    val publication = PublicationService(kit, access, planStore, { "Demo Event" }, clock)
    val extras = ShiftExtras(kit, access, clock)
    val swaps = SwapService(kit, access, SwapObserver { _, _ -> }, clock)
    val service = ReplacementService(kit, access, clock)

    fun seedDemoState(withAbsence: Boolean = true, includeCoordinator: Boolean = true): PlanState {
        val assignments = listOf(
            Assignment("S1", ana.personId),
            Assignment("S1", maria.personId),
            Assignment("S1", alex.personId),
            Assignment("S2", candBackToBack.personId),
            Assignment("S3", candOverlap.personId),
            Assignment("S4", candHeavy.personId),
            Assignment("S2", candHeavy.personId)
        )
        val marks = if (withAbsence) {
            listOf(
                markOf("S1", ana.personId, Status.PRESENT),
                markOf("S1", maria.personId, Status.PRESENT),
                markOf("S1", alex.personId, Status.ABSENT)
            )
        } else {
            listOf(
                markOf("S1", ana.personId, Status.PRESENT),
                markOf("S1", maria.personId, Status.PRESENT),
                markOf("S1", alex.personId, Status.PRESENT)
            )
        }
        val coords = if (includeCoordinator) listOf(Coordinator("coord", listOf("S1"))) else emptyList()
        val state = PlanState(version = 0, assignments = assignments, attendance = marks, coordinators = coords)
        planStore.save(eventId, 0, intake.read(eventId).revision, state)
        return planStore.read(eventId)
    }
}
