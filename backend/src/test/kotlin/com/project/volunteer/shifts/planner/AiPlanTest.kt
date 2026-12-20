package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.intake.AiConfig
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.MemoryAiConfigStore
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiPlanTest {
    private val owner = Principal(
        "owner", "owner@example.invalid", "Demo", "Owner",
        Jwt.withTokenValue("synthetic").header("alg", "none").subject("owner").build(), emptyList()
    )

    @Test
    fun createsShiftsFromScratchAndArrangesPeople() {
        val h = Harness()
        // Clear imported shifts so the event starts with people only and no shifts yet (NO_PLAN state).
        h.intake.snapshot = h.intake.snapshot.copy(shifts = emptyList())
        assertEquals("NO_PLAN", assertFailsWith<IntakeError> { h.plans.view("E1", "owner") }.code)

        var capturedContext: AiPlanContext? = null
        val client = object : AiPlanClient {
            override val modelName = "test-qwen"
            override fun plan(prompt: String, context: AiPlanContext): AiPlanDirectives {
                capturedContext = context
                return AiPlanDirectives(
                    summary = "Created Registration and Hall shifts and arranged all volunteers.",
                    upsertShifts = listOf(
                        AiShiftDirective(
                            day = "SAT", start = "09:00", end = "10:00", post = "Registration", min = 1, max = 1
                        ),
                        AiShiftDirective(
                            day = "SAT", start = "09:00", end = "12:00", post = "Hall", min = 2, max = 2
                        )
                    ),
                    autoArrange = true,
                    keepManual = true,
                    fillOptional = true
                )
            }
        }

        val service = AiPlanService(h.kit, h.access, client)
        val result = service.execute("E1", "owner", AiPlanRequest("Make Saturday shifts and arrange everyone"))

        assertEquals("test-qwen", result.model)
        assertEquals(2, result.plan.shifts.size)
        assertEquals(3, result.plan.summary.assignedSeats)
        assertEquals(0, result.plan.summary.missingSeats)
        assertTrue(result.actions.any { it.type == "CREATE_SHIFT" })
        assertTrue(result.actions.any { it.type == "AUTO_ARRANGE" })

        // Verify PII (emails/phones) never entered the AI context.
        val serializedPeople = capturedContext!!.people.toString()
        assertFalse(serializedPeople.contains("@"))
        assertFalse(serializedPeople.contains("+373"))
    }

    @Test
    fun updatesDeletesMovesAssignsAndEnforcesAttendanceAndOverlapGuardrails() {
        val h = Harness(spare = true)
        h.plans.generate("E1", "owner", GenerateRequest(fillOptional = false))
        val samId = h.personId("Sam")
        val deeId = h.personId("Dee")
        val alexId = h.personId("Alex")

        // Record attendance on S1 for Sam so S1 cannot be deleted and Sam cannot be moved off S1.
        h.attendance.mark("E1", "owner", MarkRequest(shiftId = "S1", personId = samId, status = "PRESENT"))

        val client = object : AiPlanClient {
            override val modelName = "test-qwen"
            override fun plan(prompt: String, context: AiPlanContext) = AiPlanDirectives(
                summary = "Added Info Desk, tried guarded edits, assigned Dee.",
                upsertShifts = listOf(
                    AiShiftDirective(
                        shiftId = "AI-INFO", day = "SAT", start = "09:00", end = "11:00",
                        post = "Info", min = 1, max = 1
                    )
                ),
                deleteShiftIds = listOf("S1"),
                moves = listOf(AiMoveDirective(personId = samId, fromShiftId = "S1", toShiftId = "AI-INFO")),
                assignments = listOf(
                    AiSeatDirective(shiftId = "AI-INFO", personId = deeId),
                    // Should fail: Alex overlaps on S2 and shift max=1
                    AiSeatDirective(shiftId = "AI-INFO", personId = alexId)
                ),
                autoArrange = false
            )
        }

        val result = AiPlanService(h.kit, h.access, client)
            .execute("E1", "owner", AiPlanRequest("Add Info and assign Dee"))

        assertTrue(result.plan.shifts.any { it.shift.shiftId == "AI-INFO" })
        val infoShift = result.plan.shifts.first { it.shift.shiftId == "AI-INFO" }
        assertEquals(listOf(deeId), infoShift.volunteers.map { it.personId })
        assertTrue(result.plan.shifts.any { it.shift.shiftId == "S1" })
        assertTrue(result.warnings.any { it.contains("attendance", ignoreCase = true) })
        assertTrue(result.warnings.any { it.contains("Could not assign") })
    }

    @Test
    fun httpEndpointEnforcesAuthAndReturns503WhenAiDisabled() {
        val h = Harness()
        val store = MemoryAiConfigStore(AiConfig(enabled = false))
        val service = AiPlanService(h.kit, h.access, DynamicAiPlanClient(store))
        val mvc = MockMvcBuilders.standaloneSetup(AiPlanController(service)).build()

        val unauth = mvc.perform(
            post("/api/v1/events/E1/shifts/plan/ai-assist")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"Create shifts"}""")
        ).andReturn().response
        assertEquals(401, unauth.status)

        val forbidden = mvc.perform(
            post("/api/v1/events/E2/shifts/plan/ai-assist")
                .principal(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"Create shifts"}""")
        ).andReturn().response
        assertEquals(403, forbidden.status)

        val disabled = mvc.perform(
            post("/api/v1/events/E1/shifts/plan/ai-assist")
                .principal(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"Create shifts"}""")
        ).andReturn().response
        assertEquals(503, disabled.status)
        val body = JsonMapper.builder().build().readTree(disabled.contentAsByteArray)
        assertEquals("AI_UNAVAILABLE", body["code"].asString())
    }
}
