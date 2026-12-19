package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

class PlanHttpTest {
    private fun user(id: String) = Principal(id, "$id@example.invalid", "Demo", id,
        Jwt.withTokenValue("synthetic").header("alg", "none").subject(id).build(), emptyList())

    private val h = Harness()
    private val mapper = JsonMapper.builder().build()
    private val mvc = MockMvcBuilders.standaloneSetup(
        PlanController(h.plans, h.shifts), AccessController(h.access),
        AttendanceController(h.attendance, h.publication), ExtrasController(h.extras),
        MyShiftsController(h.attendance), PublicScheduleController(h.publication), SwapController(h.swaps)
    ).build()
    private val base = "/api/v1/events/E1/shifts"

    private fun send(request: MockHttpServletRequestBuilder, who: String? = null) =
        mvc.perform(if (who == null) request else request.principal(user(who))).andReturn().response

    private fun sendJson(request: MockHttpServletRequestBuilder, who: String, payload: Any) =
        send(request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(payload)), who)

    private fun tree(request: MockHttpServletRequestBuilder, who: String? = null) =
        mapper.readTree(send(request, who).contentAsString)

    @Test fun fullFlowOverHttp() {
        assertEquals(401, send(get("$base/plan")).status)
        assertEquals(403, send(get("$base/plan"), "coord").status)
        val plan = send(post("$base/plan/generate"), "owner")
        assertEquals(200, plan.status)
        assertEquals("no-store", plan.getHeader("Cache-Control"))
        assertEquals(0, mapper.readTree(plan.contentAsString)["summary"]["missingSeats"].asInt())
        val everything = CoordinatorRequest("coord@example.invalid", allShifts = true)
        val grant = sendJson(put("$base/coordinators"), "owner", everything)
        assertEquals(200, grant.status)
        val sam = h.personId("Sam")
        val mark = sendJson(post("$base/attendance"), "coord", MarkRequest("S1", sam, "present"))
        assertEquals(200, mark.status)
        assertEquals(60, mapper.readTree(mark.contentAsString)["minutes"].asInt())
        val bad = sendJson(post("$base/attendance"), "coord", MarkRequest("S1", sam, "late", arrival = "nine"))
        assertEquals(422, bad.status)
        assertEquals("INVALID_TIME", mapper.readTree(bad.contentAsString)["code"].asString())
        val broken = post("$base/attendance").contentType(MediaType.APPLICATION_JSON).content("{not json")
        val garbage = send(broken, "coord")
        assertEquals(400, garbage.status)
        assertFalse(send(get("$base/people"), "coord").contentAsString.contains("example.invalid"))
        assertTrue(send(get("$base/people"), "owner").contentAsString.contains("sam@example.invalid"))
    }

    @Test fun partialBodiesUseDefaultsOrAreRejectedClearly() {
        fun raw(path: String, text: String) =
            send(post(path).contentType(MediaType.APPLICATION_JSON).content(text), "owner")
        assertEquals(200, raw("$base/plan/generate", "{}").status)
        assertEquals(200, raw("$base/plan/generate", """{"preview":true}""").status)
        assertEquals(400, raw("$base/plan/assignments", "{}").status)
        assertEquals(400, raw("$base/plan/assignments", """{"shiftId":"S1"}""").status)
        assertEquals(400, raw("$base/attendance", """{"shiftId":"S1","personId":"x"}""").status)
        assertEquals(400, raw("$base/plan/assignments/move", "{}").status)
        val keep = raw("$base/plan/generate", """{"keepManual":null}""")
        assertEquals(200, keep.status)
    }

    @Test fun publicLinkNeedsNoLoginAndLeaksNothing() {
        send(post("$base/plan/generate"), "owner")
        val id = tree(post("$base/publication"), "owner")["publicId"].asString()
        val open = send(get("/api/v1/public/schedule/$id"))
        assertEquals(200, open.status)
        assertEquals("no-store", open.getHeader("Cache-Control"))
        assertEquals(3, mapper.readTree(open.contentAsString)["shifts"].sumOf { it["volunteers"].size() })
        assertFalse(open.contentAsString.contains("example.invalid"))
        send(delete("$base/publication"), "owner")
        assertEquals(404, send(get("/api/v1/public/schedule/$id")).status)
        assertEquals(404, send(get("/api/v1/public/schedule/short")).status)
    }

    @Test fun myShiftsComesFromTheSignedInAccount() {
        send(post("$base/plan/generate"), "owner")
        val link = LinkRequest("vol@example.invalid")
        sendJson(put("$base/people/${h.personId("Sam")}/account"), "owner", link)
        val mine = tree(get("/api/v1/shifts/mine"), "vol")
        assertEquals(1, mine.size())
        assertEquals("S1", mine[0]["shifts"][0]["shift"]["shiftId"].asString())
        assertEquals(0, tree(get("/api/v1/shifts/mine"), "vol2").size())
        assertEquals(401, send(get("/api/v1/shifts/mine")).status)
    }

    @Test fun swapsOverHttp() {
        h.access.link("E1", "owner", h.personId("Sam"), LinkRequest("vol@example.invalid"))
        h.access.link("E1", "owner", h.personId("Rae"), LinkRequest("vol3@example.invalid"))
        send(post("$base/plan/generate"), "owner")
        assertEquals(401, send(get("$base/swaps")).status)
        assertEquals(403, send(get("$base/swaps"), "stranger").status)
        val offer = sendJson(post("$base/swaps"), "vol", SwapRequest("S1"))
        assertEquals(200, offer.status)
        val id = mapper.readTree(offer.contentAsString)["id"].asString()
        val refused = send(post("$base/swaps/$id/take"), "vol3")
        assertEquals(409, refused.status)
        assertEquals("OVERLAP", mapper.readTree(refused.contentAsString)["code"].asString())
        assertEquals(403, sendJson(put("$base/swaps/settings"), "vol", SwapSettings(true)).status)
        val approved = sendJson(post("$base/swaps/$id/approve"), "owner", SwapRequest(personId = "p_none"))
        assertEquals(404, approved.status)
        val list = send(get("$base/swaps"), "vol3").contentAsString
        assertFalse(list.contains("example.invalid"))
    }
}
