package com.project.volunteer.shifts.replacement

import com.project.volunteer.config.jwt.Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper

class ReplacementHttpTest {
    private val h = ReplacementHarness()
    private val mvc = MockMvcBuilders.standaloneSetup(ReplacementController(h.service)).build()
    private val mapper = JsonMapper.builder().build()

    private fun user(id: String) = Principal(
        id, "$id@example.invalid", "Demo", id,
        Jwt.withTokenValue("synthetic").header("alg", "none").subject(id).build(), emptyList()
    )

    private fun send(request: MockHttpServletRequestBuilder, actor: String? = null) =
        mvc.perform(if (actor == null) request else request.principal(user(actor))).andReturn().response

    @Test fun anonymousAccessIsRejected() {
        h.seedDemoState()
        assertEquals(401, send(get("/api/v1/events/E-DEMO/shifts/S1/live-coverage")).status)
        assertEquals(401, send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates")).status)
    }

    @Test fun unauthorizedOrganizerAndOtherEventAreDenied() {
        h.seedDemoState()
        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S1/live-coverage"), "other-owner").status)
        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates"), "other-owner").status)
        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S1/live-coverage"), "vol").status)
        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates"), "vol").status)
    }

    @Test fun coordinatorCanOnlyReadInScopeLiveCoverageNotCandidates() {
        h.seedDemoState()
        val ok = send(get("/api/v1/events/E-DEMO/shifts/S1/live-coverage"), "coord")
        assertEquals(200, ok.status)
        assertEquals("no-store", ok.getHeader("Cache-Control"))
        assertEquals(1, mapper.readTree(ok.contentAsString)["remainingReplacementNeed"].asInt())

        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S2/live-coverage"), "coord").status)
        assertEquals(403, send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates"), "coord").status)
    }

    @Test fun responsesExposeNoPersonalInformation() {
        h.seedDemoState()
        val cov = send(get("/api/v1/events/E-DEMO/shifts/S1/live-coverage"), "coord")
        val cand = send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates"), "owner")
        assertEquals(200, cov.status)
        assertEquals(200, cand.status)
        assertEquals("no-store", cand.getHeader("Cache-Control"))

        for (body in listOf(cov.contentAsString, cand.contentAsString)) {
            assertFalse(body.contains("@example.invalid"))
            assertFalse(body.contains("+373"))
            assertFalse(body.contains("private note"))
            assertFalse(body.contains("synthetic availability"))
            assertFalse(body.contains("\"email\""))
            assertFalse(body.contains("\"phone\""))
            assertFalse(body.contains("\"age\""))
            assertFalse(body.contains("\"notes\""))
        }
    }

    @Test fun endToEndReadOnlyRecommendationFlow() {
        h.seedDemoState()
        val resp = send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates?all=false"), "owner")
        assertEquals(200, resp.status)
        val json = mapper.readTree(resp.contentAsString)
        assertTrue(json["replacementNeeded"].asBoolean())
        assertEquals(4, json["totalEligible"].asInt())
        assertEquals(3, json["returnedCount"].asInt())
        assertEquals(h.candPref.personId, json["candidates"][0]["personId"].asString())
        assertEquals("Disponibil pe întreaga tură", json["candidates"][0]["reasons"][0]["label"].asString())

        val allResp = send(get("/api/v1/events/E-DEMO/shifts/S1/replacement-candidates?all=true"), "owner")
        assertEquals(4, mapper.readTree(allResp.contentAsString)["returnedCount"].asInt())
    }

    @Test fun confirmEndpointEnforcesRolesIdempotencyAndPrivacy() {
        val state = h.seedDemoState()
        val url = "/api/v1/events/E-DEMO/shifts/S1/replacements"
        val body = mapper.writeValueAsString(
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, state.version, 1L)
        )
        fun postBody(json: String, actor: String? = null) = send(
            post(url).contentType(MediaType.APPLICATION_JSON).content(json), actor
        )

        assertEquals(401, postBody(body, null).status)
        assertEquals(403, postBody(body, "coord").status)
        assertEquals(403, postBody(body, "vol").status)
        assertEquals(403, postBody(body, "other-owner").status)
        assertEquals(400, postBody("{bad json", "owner").status)

        val first = postBody(body, "owner")
        assertEquals(200, first.status)
        assertEquals("no-store", first.getHeader("Cache-Control"))
        val firstJson = mapper.readTree(first.contentAsString)
        assertTrue(firstJson["created"].asBoolean())
        assertTrue(firstJson["replacement"]["awaitingCheckIn"].asBoolean())
        assertEquals(0, firstJson["coverage"]["remainingReplacementNeed"].asInt())

        val text = first.contentAsString
        for (forbidden in listOf("@example.invalid", "+373", "private note", "\"email\"", "\"phone\"", "\"age\"")) {
            assertFalse(text.contains(forbidden), "Unexpected leak: $forbidden")
        }

        // Stale version rejected with 409 STALE_PLAN
        val stale = postBody(body, "owner")
        assertEquals(409, stale.status)
        assertEquals("STALE_PLAN", mapper.readTree(stale.contentAsString)["code"].asString())

        // Repeat with current version is idempotent
        val nextVer = h.planStore.read(h.eventId).version
        val retryBody = mapper.writeValueAsString(
            ConfirmReplacementBody(h.alex.personId, h.candPref.personId, nextVer, 1L)
        )
        val retry = postBody(retryBody, "owner")
        assertEquals(200, retry.status)
        assertFalse(mapper.readTree(retry.contentAsString)["created"].asBoolean())
    }
}
