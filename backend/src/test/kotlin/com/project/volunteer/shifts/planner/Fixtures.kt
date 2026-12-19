package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeSnapshot
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.prepare
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

internal val root: Path = Path.of("../fixtures")

internal fun snapshotOf(shifts: String = "intake/demo.csv"): IntakeSnapshot {
    val draft = prepare(Files.readAllBytes(root.resolve("signup.csv")), Files.readAllBytes(root.resolve(shifts)))
    val review = draft.people.filter { it.warnings.isNotEmpty() }.map { it.personId }
    return IntakeSnapshot(1, draft.shifts, draft.people, review)
}

internal class FakeIntake(var snapshot: IntakeSnapshot, private val owners: Map<String, String>) : IntakeStore {
    override fun requireOrganizer(event: String, actor: String) {
        if (owners[event] != actor) throw IntakeError("FORBIDDEN", "No.", 403)
    }

    override fun read(event: String) = if (event in owners) snapshot else IntakeSnapshot()

    override fun save(event: String, expected: Long, next: IntakeSnapshot) {
        snapshot = next
    }
}

internal class FakeAccounts(private val byEmail: Map<String, Account>) : Accounts {
    override fun byEmail(email: String) = byEmail[email]
    override fun byId(id: String) = byEmail.values.firstOrNull { it.id == id }
}

private fun withDee(snapshot: IntakeSnapshot): IntakeSnapshot {
    val sam = snapshot.records.first { it.displayName == "Sam" }
    val dee = sam.copy(personId = "p_zz_dee", displayName = "Dee", email = "dee@example.invalid", phone = "",
        windows = listOf(com.project.volunteer.shifts.contracts.Window("SAT", "09:00", "12:00")))
    return snapshot.copy(records = snapshot.records + dee)
}

internal class Harness(shifts: String = "intake/demo.csv", spare: Boolean = false) {
    val intake = FakeIntake(snapshotOf(shifts).let { if (spare) withDee(it) else it },
        mapOf("E1" to "owner", "E2" to "other"))
    val store = MemoryPlanStore()
    val accounts = FakeAccounts(mapOf(
        "coord@example.invalid" to Account("coord", "Coordinator Cleo"),
        "vol@example.invalid" to Account("vol", "Volunteer Val"),
        "vol2@example.invalid" to Account("vol2", "Volunteer Vic"),
        "vol3@example.invalid" to Account("vol3", "Volunteer Vee")
    ))
    val kit = PlanKit(intake, store)
    val access = PlanAccess(intake, store, accounts, kit)
    val plans = PlanService(kit, access)
    val shifts = ShiftService(kit, access)
    val clock: Clock = Clock.fixed(Instant.parse("2026-12-19T09:30:00Z"), ZoneOffset.UTC)
    val attendance = AttendanceService(kit, access, store, { "Demo event" }, clock)
    val publication = PublicationService(kit, access, store, { "Demo event" }, clock)
    val extras = ShiftExtras(kit, access, clock)
    val observed = mutableListOf<Swap>()
    val swaps = SwapService(kit, access, { _, swap -> observed += swap }, clock)

    fun personId(name: String) = intake.snapshot.people().first { it.displayName == name }.personId
}
