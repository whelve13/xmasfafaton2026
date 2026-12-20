package com.project.volunteer.shifts.intake

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.contracts.Window
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiAvailabilityTest {
    private val owner = Principal(
        "owner", "owner@example.invalid", "Demo", "Owner",
        Jwt.withTokenValue("synthetic").header("alg", "none").subject("owner").build(), emptyList()
    )
    private val root = Path.of("../fixtures")
    private val path = "/api/v1/events/E-DEMO/shifts"

    private class Memory : IntakeStore {
        var state = IntakeSnapshot()
        override fun requireOrganizer(event: String, actor: String) {
            if (actor != "owner" || event != "E-DEMO") throw IntakeError("FORBIDDEN", "Interzis", 403)
        }
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (state.revision != expected) conflict()
            state = next
        }
    }

    @Test
    fun guardrailsFailClosedOnDaylessTextAndProtectNegations() {
        val bounds = mapOf("SAT" to Window("SAT", "08:00", "20:00"), "SUN" to Window("SUN", "08:00", "23:00"))
        val dayless = applyAiGuardrails(
            "dimineața",
            AiPhraseOutput(1, "INFERRED_REVIEW", listOf(Window("SAT", "08:00", "12:00")), "morning"),
            bounds
        )
        assertEquals("INFERRED_REVIEW", dayless.status)
        assertEquals(listOf(Window("SAT", "08:00", "12:00"), Window("SUN", "08:00", "12:00")), dayless.windows)

        val friday = applyAiGuardrails(
            "vineri seara",
            AiPhraseOutput(4, "OK", listOf(Window("SAT", "16:00", "20:00")), "guessed"),
            bounds
        )
        assertEquals("AMBIGUOUS_REVIEW", friday.status)
        assertEquals(emptyList(), friday.windows)

        val negated = applyAiGuardrails(
            "nu pot duminică",
            AiPhraseOutput(2, "INFERRED_REVIEW", listOf(Window("SUN", "08:00", "23:00")), "wrong"),
            bounds
        )
        assertEquals("INFERRED_REVIEW", negated.status)
        assertEquals(listOf(Window("SAT", "08:00", "20:00")), negated.windows)

        val clamped = applyAiGuardrails(
            "sâmbătă 06:00-22:00",
            AiPhraseOutput(3, "OK", listOf(Window("SAT", "06:00", "22:00")), "Saturday"),
            bounds
        )
        assertEquals("OK", clamped.status)
        assertEquals(listOf(Window("SAT", "08:00", "20:00")), clamped.windows)
    }

    @Test
    fun aiSuggestEndpointEnforcesAuthAndReturnsPiiFreeSuggestions() {
        val capturedInputs = mutableListOf<AiPhraseInput>()
        val fakeClient = object : AiAvailabilityClient {
            override val modelName = "test-qwen"
            override fun suggest(items: List<AiPhraseInput>, bounds: Map<String, Window>): List<AiPhraseOutput> {
                capturedInputs += items
                return items.map {
                    AiPhraseOutput(it.id, "AMBIGUOUS_REVIEW", emptyList(), "Lipsește ziua.")
                }
            }
        }
        val service = ImportService(MemoryIntakeStore(Memory()), aiClient = fakeClient)
        val mvc = MockMvcBuilders.standaloneSetup(IntakeController(service)).build()
        val previewRes = mvc.perform(
            multipart("$path/preview")
                .file(MockMultipartFile("volunteers", Files.readAllBytes(root.resolve("signup.csv"))))
                .file(MockMultipartFile("shifts", Files.readAllBytes(root.resolve("intake/demo.csv"))))
                .principal(owner)
        ).andReturn().response
        assertEquals(200, previewRes.status)
        val mapper = JsonMapper.builder().build()
        val previewId = mapper.readTree(previewRes.contentAsByteArray)["previewId"].asString()

        assertEquals(401, mvc.perform(post("$path/preview/$previewId/ai-suggest")).andReturn().response.status)
        assertEquals(
            403,
            mvc.perform(post("$path/preview/$previewId/ai-suggest".replace("E-DEMO", "other")).principal(owner))
                .andReturn().response.status
        )

        val aiRes = mvc.perform(post("$path/preview/$previewId/ai-suggest").principal(owner)).andReturn().response
        assertEquals(200, aiRes.status)
        assertEquals("no-store", aiRes.getHeader("Cache-Control"))
        val body = mapper.readTree(aiRes.contentAsByteArray)
        assertEquals("test-qwen", body["model"].asString())
        assertTrue(body["analyzedCount"].asInt() >= 1)
        assertTrue(capturedInputs.none { it.text.contains("kim", ignoreCase = true) })
        assertFalse(capturedInputs.any { it.text.contains("@") })
    }

    @Test
    fun disabledAiReturnsServiceUnavailable() {
        val service = ImportService(MemoryIntakeStore(Memory()), aiClient = null)
        val mvc = MockMvcBuilders.standaloneSetup(IntakeController(service)).build()
        val previewRes = mvc.perform(
            multipart("$path/preview")
                .file(MockMultipartFile("volunteers", Files.readAllBytes(root.resolve("signup.csv"))))
                .file(MockMultipartFile("shifts", Files.readAllBytes(root.resolve("intake/demo.csv"))))
                .principal(owner)
        ).andReturn().response
        val previewId = JsonMapper.builder().build().readTree(previewRes.contentAsByteArray)["previewId"].asString()
        val aiRes = mvc.perform(post("$path/preview/$previewId/ai-suggest").principal(owner)).andReturn().response
        assertEquals(503, aiRes.status)
    }

    @Test
    fun runtimeConfigValidatesProdUrlsAndHidesApiKey() {
        assertFailsWith<IntakeError> { validateAiBaseUrl("http://example.com/v1", allowLocal = false) }
        assertFailsWith<IntakeError> { validateAiBaseUrl("https://localhost:1234/v1", allowLocal = false) }
        assertFailsWith<IntakeError> { validateAiBaseUrl("https://127.0.0.1/v1", allowLocal = false) }
        assertFailsWith<IntakeError> { validateAiBaseUrl("https://169.254.169.254/latest", allowLocal = false) }
        assertFailsWith<IntakeError> { validateAiBaseUrl("https://host.docker.internal:1234/v1", allowLocal = false) }
        assertEquals(
            "http://host.docker.internal:1234/v1",
            validateAiBaseUrl("http://host.docker.internal:1234/v1/", allowLocal = true)
        )

        val store = MemoryAiConfigStore(AiConfig(enabled = false, baseUrl = "", model = "qwen/qwen3-1.7b"))
        val mvc = MockMvcBuilders.standaloneSetup(AiConfigController(store, allowLocal = true)).build()
        val mapper = JsonMapper.builder().build()

        val updateRes = mvc.perform(
            put("/api/v1/admin/shifts/ai-config")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"enabled":true,"baseUrl":"http://localhost:1234/v1/","model":"qwen/qwen3-1.7b",""" +
                        """"apiKey":"secret"}"""
                )
        ).andReturn().response
        assertEquals(200, updateRes.status)
        assertEquals("no-store", updateRes.getHeader("Cache-Control"))
        val view = mapper.readTree(updateRes.contentAsByteArray)
        assertTrue(view["enabled"].asBoolean())
        assertEquals("http://localhost:1234/v1", view["baseUrl"].asString())
        assertTrue(view["hasApiKey"].asBoolean())
        assertFalse(updateRes.contentAsString.contains("secret"))

        val getRes = mvc.perform(get("/api/v1/admin/shifts/ai-config")).andReturn().response
        assertEquals(200, getRes.status)
        assertFalse(getRes.contentAsString.contains("secret"))

        // Dynamic client throws 503 when toggled back off
        mvc.perform(
            put("/api/v1/admin/shifts/ai-config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"enabled":false,"baseUrl":"","model":""}""")
        )
        val dynamic = DynamicAiAvailabilityClient(store)
        val err = assertFailsWith<IntakeError> {
            dynamic.suggest(listOf(AiPhraseInput(1, "sat", "")), emptyMap())
        }
        assertEquals(503, err.status)

        val annotation = AiConfigController::class.java
            .getAnnotation(org.springframework.security.access.prepost.PreAuthorize::class.java)
        assertEquals("hasRole('ADMIN')", annotation?.value)
    }

    @Test
    fun liveLmStudioHttpClientParsesMessyPhrasesWithGuardrails() {
        val liveUrl = System.getenv("LIVE_AI_URL")?.takeIf { it.isNotBlank() } ?: return
        val client = HttpAiAvailabilityClient(liveUrl, "qwen/qwen3-1.7b")
        val shifts = listOf(
            IntakeShift("T1", "SAT", "08:00", "20:00", "Info", 1, 2),
            IntakeShift("T2", "SUN", "08:00", "23:00", "Info", 1, 2)
        )
        fun person(id: String, avail: String) = PersonReview(
            id, "Person $id", "$id@example.invalid", "", "22", "M", "", "", avail, emptyList(),
            listOf(Signup(1, "", "Person $id", "$id@example.invalid", "", "22", avail, "", "M", "")),
            emptyList(), listOf(WARN_MISSING_AVAILABILITY)
        )
        val people = listOf(
            person("p1", "de la 10 la 14 sâmbătă"),
            person("p2", "nu pot sâmbătă"),
            person("p3", "vineri seara"),
            person("p4", "dimineața"),
            person("p5", "după ora 14")
        )
        val response = suggestForPreview(people, shifts, client)
        val byId = response.suggestions.associateBy { it.personId }
        assertEquals("OK", byId.getValue("p1").status)
        assertEquals(listOf(Window("SAT", "10:00", "14:00")), byId.getValue("p1").windows)
        assertEquals("INFERRED_REVIEW", byId.getValue("p2").status)
        assertEquals(listOf(Window("SUN", "08:00", "23:00")), byId.getValue("p2").windows)
        assertEquals("AMBIGUOUS_REVIEW", byId.getValue("p3").status)
        assertEquals(emptyList(), byId.getValue("p3").windows)
        assertEquals("INFERRED_REVIEW", byId.getValue("p4").status)
        assertEquals(
            listOf(Window("SAT", "08:00", "12:00"), Window("SUN", "08:00", "12:00")),
            byId.getValue("p4").windows
        )
        assertEquals("INFERRED_REVIEW", byId.getValue("p5").status)
        assertEquals(
            listOf(Window("SAT", "14:00", "20:00"), Window("SUN", "14:00", "23:00")),
            byId.getValue("p5").windows
        )
    }
}
