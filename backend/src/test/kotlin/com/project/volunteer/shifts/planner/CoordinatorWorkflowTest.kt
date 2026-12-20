package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.replacement.ReplacementController
import com.project.volunteer.shifts.replacement.ReplacementService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper

private fun all(userId: String) = CoordinatorRequest(allShifts = true, userId = userId)
private fun only(userId: String, vararg shifts: String) =
    CoordinatorRequest(shiftIds = shifts.toList(), userId = userId)

/** Coordinator eligibility: only an active account with its own enrollment in the same event. */
class CoordinatorEligibilityTest {
    private val h = Harness(spare = true)

    @Test fun enrolledVolunteerPickedFromTheListBecomesCoordinator() {
        val view = h.access.grant("E1", "owner", all("vol2"))
        assertEquals("vol2", view.userId)
        assertEquals("Volunteer Vic", view.name)
        assertTrue(view.allShifts)
        assertEquals(Role.COORDINATOR, h.access.roleOf("E1", "vol2"))
        assertEquals(GrantState.ACTIVE, h.access.view("E1", "owner").coordinators.single().state)
        val saved = h.store.read("E1").coordinators.single()
        assertEquals(h.memberships.idOf("E1", "vol2"), saved.enrollmentId)
        assertTrue(saved.allShifts)
    }

    @Test fun enrollmentOrderMakesNoDifference() {
        // vol3 enrolled last and vol first: both may be chosen, in either order.
        h.memberships.withdraw("E1", "vol3")
        h.memberships.enroll("E1", "vol3")
        h.access.grant("E1", "owner", only("vol3", "S2"))
        h.access.grant("E1", "owner", only("vol", "S1"))
        assertEquals(setOf("vol", "vol3"), h.access.view("E1", "owner").coordinators.map { it.userId }.toSet())
        assertTrue(h.access.view("E1", "owner").coordinators.all { it.active })
    }

    @Test fun accountsNotEnrolledInThisEventAreRefusedOnBothPaths() {
        // Enrolled in E1 only, so not eligible for E2, by id or by email.
        assertEquals("NOT_ENROLLED", code { h.access.grant("E2", "other", all("vol")) }.code)
        assertEquals(409, code { h.access.grant("E2", "other", all("vol")) }.status)
        val byEmail = CoordinatorRequest("vol@example.invalid", allShifts = true)
        assertEquals("NOT_ENROLLED", code { h.access.grant("E2", "other", byEmail) }.code)
        h.memberships.withdraw("E1", "vol2")
        assertEquals("NOT_ENROLLED", code {
            h.access.grant("E1", "owner", CoordinatorRequest("vol2@example.invalid", allShifts = true))
        }.code)
        assertEquals(emptyList(), h.store.read("E1").coordinators)
    }

    @Test fun disabledAccountsAreRefused() {
        h.accounts.disabled += "vol2"
        assertEquals("ACCOUNT_NOT_ACTIVE", code { h.access.grant("E1", "owner", all("vol2")) }.code)
        val byEmail = CoordinatorRequest("vol2@example.invalid", allShifts = true)
        assertEquals("NO_ACCOUNT", code { h.access.grant("E1", "owner", byEmail) }.code)
    }

    @Test fun nonVolunteerActiveAccountsCannotBecomeCoordinators() {
        val accounts = FakeAccounts(mapOf(
            "mod@example.invalid" to Account("mod", "Demo MODERATOR", volunteer = false),
            "vol@example.invalid" to Account("vol", "Volunteer Val", volunteer = true)
        ))
        val memberships = enrolledIn("E1", "mod", "vol")
        val access = PlanAccess(h.intake, h.store, accounts, h.kit, memberships)
        val byId = code { access.grant("E1", "owner", all("mod")) }
        assertEquals(409, byId.status)
        assertEquals("NOT_VOLUNTEER", byId.code)
        val byEmail = code { access.grant("E1", "owner", CoordinatorRequest("mod@example.invalid", allShifts = true)) }
        assertEquals(409, byEmail.status)
        assertEquals("NOT_VOLUNTEER", byEmail.code)
        assertEquals(emptyList(), h.store.read("E1").coordinators)
        // Enrolled ordinary volunteer still succeeds.
        assertEquals(GrantState.ACTIVE, access.grant("E1", "owner", all("vol")).state)
    }

    @Test fun csvOnlyParticipantsWithoutAnAccountCannotBePromoted() {
        // Sam is an imported participant with an email but no platform account and no portal enrollment.
        val sam = h.personId("Sam")
        assertEquals("NOT_ENROLLED", code { h.access.grant("E1", "owner", all(sam)) }.code)
        val byEmail = CoordinatorRequest("sam@example.invalid", allShifts = true)
        assertEquals("NO_ACCOUNT", code { h.access.grant("E1", "owner", byEmail) }.code)
        // A display name is never an identifier.
        assertEquals("NOT_ENROLLED", code { h.access.grant("E1", "owner", all("Volunteer Vic")) }.code)
    }

    @Test fun onlyTheEventOwnerGrantsAndNeverToThemselves() {
        for (actor in listOf("vol", "coord", "stranger")) {
            assertEquals(403, code { h.access.grant("E1", actor, all("vol2")) }.status)
        }
        h.access.grant("E1", "owner", all("coord"))
        // A coordinator cannot promote others either.
        assertEquals(403, code { h.access.grant("E1", "coord", all("vol2")) }.status)
        // The owner of E1 has no say over E2.
        assertEquals(403, code { h.access.grant("E2", "owner", all("vol")) }.status)
        h.memberships.enroll("E1", "owner")
        assertEquals("SELF_GRANT", code { h.access.grant("E1", "owner", all("owner")) }.code)
    }

    @Test fun requestNamesOnePersonOnly() {
        val both = CoordinatorRequest("vol@example.invalid", allShifts = true, userId = "vol")
        assertEquals("INVALID_INPUT", code { h.access.grant("E1", "owner", both) }.code)
        assertEquals("INVALID_INPUT", code { h.access.grant("E1", "owner", CoordinatorRequest(allShifts = true)) }.code)
    }
}

/** Scope, revocation and what happens when eligibility is lost. */
class CoordinatorScopeTest {
    private val h = Harness(spare = true)

    private fun planned() = h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))

    @Test fun coordinatorSeesOnlyTheGrantedShiftsAndNotOtherEvents() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S1"))
        assertEquals(listOf("S1"), h.attendance.roster("E1", "coord").map { it.shift.shiftId })
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S2") }.status)
        assertEquals(403, code { h.attendance.roster("E2", "coord") }.status)
        assertEquals(403, code { h.attendance.capabilities("E2", "coord") }.status)
        val caps = h.attendance.capabilities("E1", "coord")
        assertEquals(Role.COORDINATOR, caps.role)
        assertEquals(listOf("S1"), caps.shiftIds)
        assertTrue(caps.recordAttendance && caps.scanCodes && caps.coverAbsences)
        assertFalse(caps.exportHours || caps.eventHours || caps.manageAccess || caps.publish || caps.editShifts)
    }

    @Test fun coordinatorRecordsAttendanceButNeverOrganizerData() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S1"))
        val row = h.attendance.mark("E1", "coord", MarkRequest("S1", h.personId("Sam"), "PRESENT"))
        assertEquals("PRESENT", row.status)
        assertEquals(60, row.minutes)
        assertEquals(403, code { h.attendance.hours("E1", "coord") }.status)
        assertEquals(403, code { h.extras.hoursCsv("E1", "coord") }.status)
        assertEquals(403, code { h.access.view("E1", "coord") }.status)
        assertEquals(403, code { h.plans.view("E1", "coord") }.status)
        assertEquals(403, code { h.publication.publish("E1", "coord") }.status)
        assertEquals(403, code { h.swaps.settings("E1", "coord", SwapSettings(true)) }.status)
    }

    @Test fun qrScanWorksInScopeOnly() {
        planned()
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        h.access.link("E1", "owner", h.personId("Alex"), LinkRequest("vol3@example.invalid"))
        h.access.grant("E1", "owner", only("coord", "S1"))
        val samCode = h.attendance.mine("vol").single().shifts.single().checkInCode!!
        val alexCode = h.attendance.mine("vol3").single().shifts.single().checkInCode!!
        assertEquals("PRESENT", h.extras.scan("E1", "coord", "S1", ScanRequest(samCode)).status)
        assertEquals(403, code { h.extras.scan("E1", "coord", "S2", ScanRequest(alexCode)) }.status)
        // A valid code for another shift is not accepted on this one.
        assertEquals("INVALID_CODE", code { h.extras.scan("E1", "coord", "S1", ScanRequest(alexCode)) }.code)
    }

    @Test fun revokeTakesEffectOnTheNextRequestWithoutNewLogin() {
        planned()
        h.access.grant("E1", "owner", all("coord"))
        h.attendance.roster("E1", "coord")
        h.access.revoke("E1", "owner", "coord")
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
        assertEquals(403, code { h.attendance.mark("E1", "coord", MarkRequest("S1", h.personId("Sam"), "PRESENT")) }
            .status)
        assertEquals(emptyList(), h.attendance.coordinated("coord"))
    }

    @Test fun volunteerKeepsOwnShiftsAndCodeAfterPromotion() {
        planned()
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        val before = h.attendance.mine("vol").single().shifts.single()
        h.access.grant("E1", "owner", only("vol", "S2"))
        val after = h.attendance.mine("vol").single().shifts.single()
        assertEquals(before.shift, after.shift)
        assertEquals(before.checkInCode, after.checkInCode)
        assertEquals(Role.COORDINATOR, h.access.roleOf("E1", "vol"))
        assertEquals(listOf("S2"), h.attendance.coordinated("vol").single().shiftIds)
        // Coordinating S2 does not open S1, where they are a volunteer.
        assertEquals(403, code { h.attendance.shiftRoster("E1", "vol", "S1") }.status)
        h.access.revoke("E1", "owner", "vol")
        assertEquals(Role.VOLUNTEER, h.access.roleOf("E1", "vol"))
        assertEquals(before.checkInCode, h.attendance.mine("vol").single().shifts.single().checkInCode)
    }

    @Test fun repeatingAGrantChangesNothingAndAChangedScopeReplacesIt() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S1"))
        val version = h.store.read("E1").version
        h.access.grant("E1", "owner", only("coord", "S1"))
        assertEquals(version, h.store.read("E1").version)
        assertEquals(1, h.store.read("E1").coordinators.size)
        h.access.grant("E1", "owner", only("coord", "S2"))
        assertEquals(listOf("S2"), h.store.read("E1").coordinators.single().shiftIds)
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S1") }.status)
        h.access.grant("E1", "owner", all("coord"))
        assertEquals(1, h.store.read("E1").coordinators.size)
        h.attendance.shiftRoster("E1", "coord", "S1")
    }

    @Test fun anEmptyScopeNeverMeansEveryShift() {
        planned()
        assertEquals("SCOPE_REQUIRED", code { h.access.grant("E1", "owner", only("coord")) }.code)
        // A grant stored with no shifts and no allShifts flag (old format or pruned) opens nothing.
        val state = h.store.read("E1")
        h.store.save("E1", state.version, 1, state.copy(
            coordinators = listOf(Coordinator("coord", emptyList(), enrollmentId = h.memberships.idOf("E1", "coord")))
        ))
        assertEquals(emptyList(), h.attendance.roster("E1", "coord"))
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S1") }.status)
        // An old-format grant without an enrollment gives no access at all.
        val legacy = h.store.read("E1")
        h.store.save("E1", legacy.version, 1, legacy.copy(coordinators = listOf(Coordinator("coord"))))
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
        assertEquals(GrantState.REGRANT_REQUIRED, h.access.view("E1", "owner").coordinators.single().state)
    }

    @Test fun deletingAShiftNeverWidensAccess() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S1"))
        h.shifts.remove("E1", "owner", "S1", true)
        assertEquals(emptyList(), h.store.read("E1").coordinators.single().shiftIds)
        assertFalse(h.store.read("E1").coordinators.single().allShifts)
        assertEquals(emptyList(), h.attendance.roster("E1", "coord"))
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S2") }.status)
        // A new shift that reuses the id is not inherited.
        h.shifts.save("E1", "owner", "S1", ShiftRequest("SAT", "09:00", "10:00", "Registration", 1, 1))
        assertEquals(403, code { h.attendance.shiftRoster("E1", "coord", "S1") }.status)
        assertEquals(0, h.attendance.coordinated("coord").single().shiftCount)
    }

    @Test fun editingAShiftKeepsTheScope() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S2"))
        h.shifts.save("E1", "owner", "S2", ShiftRequest("SAT", "09:00", "11:00", "Hall", 2, 2, confirm = true))
        assertEquals("Hall", h.attendance.shiftRoster("E1", "coord", "S2").shift.post)
    }

    @Test fun withdrawingRemovesAccessAndReEnrollingDoesNotRestoreIt() {
        planned()
        h.access.grant("E1", "owner", all("coord"))
        h.memberships.withdraw("E1", "coord")
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
        assertEquals(GrantState.NOT_ENROLLED, h.access.view("E1", "owner").coordinators.single().state)
        assertEquals(emptyList(), h.attendance.coordinated("coord"))
        h.memberships.enroll("E1", "coord")
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
        assertEquals(GrantState.REGRANT_REQUIRED, h.access.view("E1", "owner").coordinators.single().state)
        h.access.grant("E1", "owner", all("coord"))
        assertEquals(2, h.attendance.roster("E1", "coord").size)
    }

    @Test fun disablingTheAccountRemovesAccessImmediately() {
        planned()
        h.access.grant("E1", "owner", all("coord"))
        h.accounts.disabled += "coord"
        assertEquals(403, code { h.attendance.roster("E1", "coord") }.status)
        assertEquals(GrantState.ACCOUNT_NOT_ACTIVE, h.access.view("E1", "owner").coordinators.single().state)
        h.accounts.disabled -= "coord"
        assertEquals(2, h.attendance.roster("E1", "coord").size)
    }

    @Test fun nonVolunteerRoleOnExistingGrantSuspendsAccess() {
        planned()
        val accounts = FakeAccounts(mapOf("mod@example.invalid" to Account("mod", "Demo MODERATOR", volunteer = false)))
        val memberships = enrolledIn("E1", "mod")
        val access = PlanAccess(h.intake, h.store, accounts, h.kit, memberships)
        val state = h.store.read("E1")
        h.store.save("E1", state.version, 1, state.copy(
            coordinators = listOf(Coordinator("mod", emptyList(), allShifts = true, memberships.idOf("E1", "mod")))
        ))
        assertEquals(403, code { access.operator("E1", "mod") }.status)
        assertEquals(GrantState.ACCOUNT_NOT_ACTIVE, access.view("E1", "owner").coordinators.single().state)
    }

    @Test fun dashboardListsActiveGrantsWithCountersOnly() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S2"))
        h.attendance.mark("E1", "coord", MarkRequest("S2", h.personId("Rae"), "ABSENT"))
        val card = h.attendance.coordinated("coord").single()
        assertEquals("E1", card.eventId)
        assertTrue(card.planReady)
        assertEquals(1, card.shiftCount)
        val coverage = assertNotNull(card.coverage)
        assertEquals(1, coverage.understaffedShifts)
        assertEquals(1, coverage.missingPeople)
        assertEquals(1, coverage.absent)
        assertEquals("S2", card.nextShift?.shift?.shiftId)
        assertNull(card.nextShift?.date)
    }

    @Test fun dashboardTitleSkipsBlankMetaAndFallsBackToLookup() {
        planned()
        h.access.grant("E1", "owner", only("coord", "S2"))
        val blankMeta = AttendanceService(h.kit, h.access, h.store, { "Winter Fair" }, h.clock,
            { CalendarEventMeta(title = "  ") })
        assertEquals("Winter Fair", blankMeta.coordinated("coord").single().title)
        assertEquals("Winter Fair", blankMeta.capabilities("E1", "coord").title)
    }
}

/** A revoke that lands while a write is retrying is honoured by the retry. */
class RevokeDuringWriteTest {
    private val h = Harness()

    private class Interrupting(private val inner: PlanStore) : PlanStore by inner {
        var before: (() -> Unit)? = null

        override fun save(event: String, expected: Long, intakeRevision: Long, next: PlanState) {
            val hook = before
            if (hook != null) {
                before = null
                hook()
                stale()
            }
            inner.save(event, expected, intakeRevision, next)
        }
    }

    @Test fun attendanceRetryAfterARevokeIsRefused() {
        h.plans.generate("E1", "owner", GenerateRequest())
        h.access.grant("E1", "owner", all("coord"))
        val store = Interrupting(h.store)
        val kit = PlanKit(h.intake, store)
        val access = PlanAccess(h.intake, store, h.accounts, kit, h.memberships)
        val attendance = AttendanceService(kit, access, store, { "Demo" }, h.clock)
        store.before = { h.access.revoke("E1", "owner", "coord") }
        val sam = h.personId("Sam")
        assertEquals(403, code { attendance.mark("E1", "coord", MarkRequest("S1", sam, "PRESENT")) }.status)
        assertNull(h.store.read("E1").attendance.firstOrNull { it.personId == sam })
    }
}

/** Grants, revokes and check-ins racing on one plan: nothing unrelated is lost. */
class CoordinatorConcurrencyTest {
    private val h = Harness()

    @Test fun simultaneousGrantRevokeAndAttendanceKeepEveryChange() {
        h.plans.generate("E1", "owner", GenerateRequest())
        h.access.grant("E1", "owner", all("coord"))
        h.access.grant("E1", "owner", only("vol3", "S1"))
        val seats = h.store.read("E1").assignments
        val sam = h.personId("Sam")
        val alex = h.personId("Alex")
        val calls: List<() -> Unit> = listOf(
            { h.attendance.mark("E1", "coord", MarkRequest("S1", sam, "PRESENT")) },
            { h.attendance.mark("E1", "coord", MarkRequest("S2", alex, "LATE", arrival = "09:15")) },
            { h.access.grant("E1", "owner", only("vol2", "S2")) },
            { h.access.revoke("E1", "owner", "vol3") }
        )
        val pool = Executors.newFixedThreadPool(calls.size)
        val gate = CountDownLatch(1)
        val jobs = calls.map { call -> pool.submit<Result<Unit>> { gate.await(); runCatching { call() } } }
        gate.countDown()
        val failures = jobs.map { it.get() }.mapNotNull { it.exceptionOrNull() as? IntakeError }
        pool.shutdown()
        assertEquals(emptyList(), failures.map { it.code })
        val state = h.store.read("E1")
        assertEquals(seats, state.assignments)
        assertEquals(setOf("coord", "vol2"), state.coordinators.map { it.userId }.toSet())
        assertEquals(Status.PRESENT, state.attendance.single { it.personId == sam }.status)
        assertEquals(Status.LATE, state.attendance.single { it.personId == alex }.status)
    }
}

/** What actually goes over the wire to a coordinator. */
class CoordinatorHttpPrivacyTest {
    private fun user(id: String) = Principal(id, "$id@example.invalid", "Demo", id,
        Jwt.withTokenValue("synthetic").header("alg", "none").subject(id).build(), emptyList())

    private val h = Harness(spare = true)
    private val mapper = JsonMapper.builder().build()
    private val mvc = MockMvcBuilders.standaloneSetup(
        PlanController(h.plans, h.shifts), AccessController(h.access),
        AttendanceController(h.attendance, h.publication), ExtrasController(h.extras),
        MyShiftsController(h.attendance), SwapController(h.swaps),
        ReplacementController(ReplacementService(h.kit, h.access, h.clock))
    ).build()
    private val base = "/api/v1/events/E1/shifts"

    private fun send(request: MockHttpServletRequestBuilder, who: String) =
        mvc.perform(request.principal(user(who))).andReturn().response

    private fun sendJson(request: MockHttpServletRequestBuilder, who: String, payload: Any) =
        send(request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(payload)), who)

    @Test fun grantByUserIdOverHttpAndCoordinatorResponsesCarryNoPrivateFields() {
        send(post("$base/plan/generate"), "owner")
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        val grant = sendJson(put("$base/coordinators"), "owner", mapOf("userId" to "coord", "allShifts" to true))
        assertEquals(200, grant.status)
        val refused = sendJson(put("$base/coordinators"), "owner", mapOf("userId" to "ghost", "allShifts" to true))
        assertEquals(409, refused.status)
        assertEquals("NOT_ENROLLED", mapper.readTree(refused.contentAsString)["code"].asString())
        assertFalse(refused.contentAsString.contains("ghost"))
        sendJson(post("$base/attendance"), "coord", MarkRequest("S2", h.personId("Rae"), "ABSENT"))

        val bodies = listOf("$base/access/me", "$base/roster", "$base/roster/S2", "$base/people",
            "$base/roster/S2/replacements", "$base/S2/live-coverage", "$base/swaps", "/api/v1/shifts/coordinated")
            .associateWith { send(get(it), "coord") }
        for ((path, response) in bodies) {
            assertEquals(200, response.status, path)
            assertEquals("no-store", response.getHeader("Cache-Control"), path)
            val text = response.contentAsString
            for (secret in listOf("example.invalid", "+1202", "\"age\"", "\"email\"", "\"phone\"", "\"notes\"",
                "sourceRows", "checkInCode", "qrSecret", "enrollmentId", "\"vol\"", "\"owner\"")) {
                assertFalse(text.contains(secret), "$path leaked $secret: $text")
            }
        }
        val me = mapper.readTree(bodies.getValue("$base/access/me").contentAsString)
        assertEquals("COORDINATOR", me["role"].asString())
        assertFalse(me["exportHours"].asBoolean())
        for (denied in listOf("$base/hours", "$base/hours.csv", "$base/access", "$base/plan", "$base/publication")) {
            assertEquals(403, send(get(denied), "coord").status, denied)
        }
        assertEquals(403, send(delete("$base/coordinators/vol"), "coord").status)
        // The volunteer keeps their own code; nobody else receives it.
        assertTrue(send(get("/api/v1/shifts/mine"), "vol").contentAsString.contains("checkInCode"))
        assertEquals(403, send(get("$base/access/me"), "stranger").status)
    }
}
