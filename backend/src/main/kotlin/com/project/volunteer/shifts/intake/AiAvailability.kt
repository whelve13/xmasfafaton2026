package com.project.volunteer.shifts.intake

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private const val DEFAULT_TIMEOUT_SEC = 30L
private const val DEFAULT_MAX_TOKENS = 1600
private const val BATCH_SIZE = 8
private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299

data class AiPhraseInput(val id: Int, val text: String, val notes: String)
data class AiPhraseOutput(val id: Int, val status: String, val windows: List<Window>, val reason: String)
data class AiSuggestion(val personId: String, val status: String, val windows: List<Window>, val reason: String)
data class AiSuggestResponse(val suggestions: List<AiSuggestion>, val analyzedCount: Int, val model: String)

interface AiAvailabilityClient {
    val modelName: String
    fun suggest(items: List<AiPhraseInput>, bounds: Map<String, Window>): List<AiPhraseOutput>
}

private val scheduleNoteRegex = Regex(
    """(\d|samb|dum|sat|sun|ora|dimineata|seara|dupa|inainte|pot|doar|only|after|before)""",
    RegexOption.IGNORE_CASE
)

private val explicitDayRegex = Regex(
    """\b(sambata|samb|saturday|sat|duminica|dum|sunday|sun|""" +
        """суббота|субботу|воскресенье|ambele zile|weekend|oricand|both days)\b""",
    RegexOption.IGNORE_CASE
)

private val nonEventDayRegex = Regex(
    """\b(luni|marti|miercuri|joi|vineri|monday|tuesday|wednesday|thursday|friday|""" +
        """понедельник|вторник|среда|среду|четверг|пятница|пятницу)\b""",
    RegexOption.IGNORE_CASE
)

private val negateSunRegex = Regex(
    """(?:nu pot|nu sunt disponibil|not|cannot|can'?t)(?: in)? (?:duminica|dum|sunday|sun)\.?"""
)
private val negateSatRegex = Regex(
    """(?:nu pot|nu sunt disponibil|not|cannot|can'?t)(?: in)? (?:sambata|samb|saturday|sat)\.?"""
)

internal fun scheduleRelevantNote(notes: String): String =
    notes.trim().takeIf { it.isNotEmpty() && scheduleNoteRegex.containsMatchIn(fold(it)) }.orEmpty()

internal fun applyAiGuardrails(
    rawText: String,
    output: AiPhraseOutput,
    bounds: Map<String, Window>
): AiPhraseOutput {
    val folded = fold(rawText)
    val sat = bounds["SAT"]
    val sun = bounds["SUN"]
    return when {
        negateSunRegex.matches(folded) && sat != null -> output.copy(
            status = "INFERRED_REVIEW",
            windows = listOf(sat),
            reason = "Nu poate duminică; dedus sâmbătă, confirmați cu voluntarul."
        )
        negateSatRegex.matches(folded) && sun != null -> output.copy(
            status = "INFERRED_REVIEW",
            windows = listOf(sun),
            reason = "Nu poate sâmbătă; dedus duminică, confirmați cu voluntarul."
        )
        else -> {
            val clamped = clampAiWindows(output.windows, bounds)
            when {
                nonEventDayRegex.containsMatchIn(folded) && !explicitDayRegex.containsMatchIn(folded) -> output.copy(
                    status = "AMBIGUOUS_REVIEW",
                    windows = emptyList(),
                    reason = "Ziua menționată nu este în zilele evenimentului (sâmbătă/duminică)."
                )
                clamped.isNotEmpty() && !explicitDayRegex.containsMatchIn(folded) -> output.copy(
                    status = "INFERRED_REVIEW",
                    windows = expandDaylessWindows(clamped, bounds),
                    reason = "Ziua lipsește; interval sugerat de AI — confirmați cu voluntarul."
                )
                else -> {
                    val status = when {
                        clamped.isEmpty() -> "AMBIGUOUS_REVIEW"
                        output.status == "INFERRED_REVIEW" -> "INFERRED_REVIEW"
                        else -> "OK"
                    }
                    output.copy(status = status, windows = clamped)
                }
            }
        }
    }
}

private fun expandDaylessWindows(clamped: List<Window>, bounds: Map<String, Window>): List<Window> {
    if (clamped.map { it.day }.distinct().size > 1) return clamped
    val expanded = bounds.entries.flatMap { (day, limit) ->
        clamped.mapNotNull { w ->
            val start = maxOf(w.start, limit.start)
            val end = minOf(w.end, limit.end)
            Window(day, start, end).takeIf { start < end }
        }
    }
    return mergeWindows(expanded)
}

internal fun clampAiWindows(windows: List<Window>, bounds: Map<String, Window>): List<Window> {
    val valid = windows.mapNotNull { w ->
        val day = w.day.trim().uppercase()
        val limit = bounds[day] ?: return@mapNotNull null
        val start = clock(w.start) ?: return@mapNotNull null
        val end = clock(w.end) ?: return@mapNotNull null
        val cStart = maxOf(start, limit.start)
        val cEnd = minOf(end, limit.end)
        Window(day, cStart, cEnd).takeIf { cStart < cEnd }
    }
    return mergeWindows(valid)
}

internal fun shiftBounds(shifts: List<IntakeShift>): Map<String, Window> =
    shifts.groupBy { it.day }.mapValues { (day, items) ->
        Window(day, items.minOf { it.start }, items.maxOf { it.end })
    }

internal fun suggestForPreview(
    people: List<PersonReview>,
    shifts: List<IntakeShift>,
    client: AiAvailabilityClient
): AiSuggestResponse {
    val bounds = shiftBounds(shifts)
    val candidates = people.filter {
        it.availability.isNotBlank() && (
            it.windows.isEmpty() ||
                WARN_INFERRED_DAY in it.warnings ||
                WARN_NO_WHOLE_SHIFT in it.warnings ||
                scheduleRelevantNote(it.notes).isNotEmpty()
            )
    }
    if (candidates.isEmpty()) {
        return AiSuggestResponse(emptyList(), 0, client.modelName)
    }
    val groups = candidates.groupBy { it.availability.trim() to scheduleRelevantNote(it.notes) }
    val entries = groups.keys.mapIndexed { idx, (text, notes) -> AiPhraseInput(idx + 1, text, notes) }
    val byId = mutableMapOf<Int, AiPhraseOutput>()
    for (chunk in entries.chunked(BATCH_SIZE)) {
        val batchResults = client.suggest(chunk, bounds).associateBy { it.id }.toMutableMap()
        for (item in chunk) {
            val current = batchResults[item.id]
            val needsRetry = current == null ||
                (current.status == "AMBIGUOUS_REVIEW" && explicitDayRegex.containsMatchIn(fold(item.text)))
            val resolved = if (needsRetry) {
                client.suggest(listOf(item), bounds).firstOrNull { it.id == item.id } ?: current
            } else {
                current
            }
            val raw = resolved ?: AiPhraseOutput(
                item.id, "AMBIGUOUS_REVIEW", emptyList(), "Nu s-a putut interpreta automat."
            )
            byId[item.id] = applyAiGuardrails(item.text, raw, bounds)
        }
    }
    val keyByEntry = groups.keys.toList()
    val suggestions = entries.flatMap { entry ->
        val parsed = byId.getValue(entry.id)
        val matchingPeople = groups.getValue(keyByEntry[entry.id - 1])
        matchingPeople.map { person ->
            AiSuggestion(person.personId, parsed.status, parsed.windows, parsed.reason)
        }
    }
    return AiSuggestResponse(suggestions, candidates.size, client.modelName)
}

class HttpAiAvailabilityClient(
    baseUrl: String,
    override val modelName: String,
    private val apiKey: String = "",
    timeoutSeconds: Long = DEFAULT_TIMEOUT_SEC
) : AiAvailabilityClient {
    private val endpoint = baseUrl.trimEnd('/') + "/chat/completions"
    private val http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(timeoutSeconds))
        .build()
    private val timeout = Duration.ofSeconds(timeoutSeconds)
    private val mapper = JsonMapper.builder().build()

    private fun aiUnavailable(message: String): Nothing =
        throw IntakeError("AI_UNAVAILABLE", message, HttpURLConnection.HTTP_UNAVAILABLE)

    override fun suggest(items: List<AiPhraseInput>, bounds: Map<String, Window>): List<AiPhraseOutput> {
        if (items.isEmpty()) return emptyList()
        val first = sendChat(buildPayload(items, bounds, strictSchema = true))
        val response = if (first.statusCode() == HttpURLConnection.HTTP_BAD_REQUEST) {
            sendChat(buildPayload(items, bounds, strictSchema = false))
        } else {
            first
        }
        if (response.statusCode() !in HTTP_OK_MIN..HTTP_OK_MAX) {
            aiUnavailable("Serviciul AI a răspuns cu cod ${response.statusCode()}.")
        }
        return parseResponse(response.body())
    }

    private fun sendChat(payload: Map<String, Any>): HttpResponse<String> {
        val body = mapper.writeValueAsString(payload)
        val builder = HttpRequest.newBuilder(URI.create(endpoint))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer $apiKey")
        }
        return try {
            http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        } catch (ex: IOException) {
            aiUnavailable("Serviciul AI local nu răspunde (${ex.message ?: "conexiune eșuată"}).")
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt()
            aiUnavailable("Analiza AI a fost întreruptă (${ex.message ?: "întrerupt"}).").also { }
        }
    }

    private fun parseResponse(json: String): List<AiPhraseOutput> = try {
        val root = mapper.readTree(json)
        val content = root["choices"]?.get(0)?.get("message")?.get("content")?.asString().orEmpty()
        val cleaned = stripThinkAndFences(content)
        val node = mapper.readTree(cleaned)
        val arrayNode: JsonNode = when {
            node.has("items") && node["items"].isArray -> node["items"]
            node.isArray -> node
            else -> return emptyList()
        }
        arrayNode.mapNotNull { entry ->
            val id = entry["id"]?.asInt() ?: return@mapNotNull null
            val status = entry["status"]?.asString() ?: "AMBIGUOUS_REVIEW"
            val reason = entry["reason"]?.asString().orEmpty()
            val windows = entry["windows"]?.mapNotNull { w ->
                val day = w["day"]?.asString() ?: return@mapNotNull null
                val start = w["start"]?.asString() ?: return@mapNotNull null
                val end = w["end"]?.asString() ?: return@mapNotNull null
                Window(day, start, end)
            }.orEmpty()
            AiPhraseOutput(id, status, windows, reason)
        }
    } catch (ex: JacksonException) {
        aiUnavailable("Răspunsul AI nu a putut fi citit (${ex.originalMessage ?: "JSON invalid"}).").also { }
    }

    private fun stripThinkAndFences(raw: String): String {
        val noThink = raw.replace(Regex("""<think>.*?</think>""", RegexOption.DOT_MATCHES_ALL), "").trim()
        val fenced = Regex("""```(?:json)?\s*(.*?)```""", RegexOption.DOT_MATCHES_ALL).find(noThink)
        return fenced?.groupValues?.get(1)?.trim() ?: noThink
    }

    private fun buildPayload(
        items: List<AiPhraseInput>,
        bounds: Map<String, Window>,
        strictSchema: Boolean
    ): Map<String, Any> = mapOf(
        "model" to modelName,
        "temperature" to 0,
        "max_tokens" to DEFAULT_MAX_TOKENS,
        "response_format" to if (strictSchema) responseSchema() else mapOf("type" to "json_object"),
        "messages" to listOf(
            mapOf("role" to "system", "content" to systemPrompt(bounds)),
            mapOf("role" to "user", "content" to mapper.writeValueAsString(items))
        )
    )

    private fun systemPrompt(bounds: Map<String, Window>): String {
        val sat = bounds["SAT"]
        val sun = bounds["SUN"]
        val satStr = sat?.let { "${it.start}-${it.end}" } ?: "NONE"
        val sunStr = sun?.let { "${it.start}-${it.end}" } ?: "NONE"
        val satStart = sat?.start ?: "08:00"
        val satEnd = sat?.end ?: "20:00"
        val sunStart = sun?.start ?: "08:00"
        val sunEnd = sun?.end ?: "23:00"
        return """/no_think
You parse Romanian/English/Russian volunteer availability into SAT/SUN HH:MM-HH:MM windows.
Event bounds: SAT=$satStr, SUN=$sunStr.
Rules:
- morning/dimineata/утро = day_start to 12:00; afternoon/dupa-amiaza/dupa pranz = 12:00 to 16:00.
- evening/seara = 16:00 to day_end; all day/toata ziua = day_start to day_end.
- ambele zile/weekend/oricand = both SAT and SUN full bounds (only existing event days).
- doar sambata = SAT only; doar duminica = SUN only.
- nu pot sambata -> status="INFERRED_REVIEW", SUN full bounds.
- nu pot duminica -> status="INFERRED_REVIEW", SAT full bounds.
- Missing day WITH hours/period (e.g. "dimineata", "dupa ora 14"):
  suggest status="INFERRED_REVIEW" with those hours on BOTH SAT and SUN (clamped to bounds).
- Wrong day ("vineri seara") or undecided ("depinde", "inca nu stiu"): status="AMBIGUOUS_REVIEW", windows=[].
Examples:
- "de la 10 la 14 sâmbătă" -> status="OK", SAT 10:00-14:00
- "dimineața" -> status="INFERRED_REVIEW", SAT $satStart-12:00 and SUN $sunStart-12:00
- "după ora 14" -> status="INFERRED_REVIEW", SAT 14:00-$satEnd and SUN 14:00-$sunEnd
- "nu pot sâmbătă" -> status="INFERRED_REVIEW", SUN $sunStart-$sunEnd
- "vineri seara" -> status="AMBIGUOUS_REVIEW", windows=[]
Return JSON {"items":[{"id":int,"status":"OK"|"INFERRED_REVIEW"|"AMBIGUOUS_REVIEW",
"windows":[{"day":"SAT"|"SUN","start":"HH:MM","end":"HH:MM"}],"reason":"short Romanian explanation"}]}."""
    }

    private fun responseSchema(): Map<String, Any> = mapOf(
        "type" to "json_schema",
        "json_schema" to mapOf(
            "name" to "availability_batch",
            "strict" to true,
            "schema" to mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "items" to mapOf(
                        "type" to "array",
                        "items" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "id" to mapOf("type" to "integer"),
                                "status" to mapOf(
                                    "type" to "string",
                                    "enum" to listOf("OK", "INFERRED_REVIEW", "AMBIGUOUS_REVIEW")
                                ),
                                "windows" to mapOf(
                                    "type" to "array",
                                    "items" to mapOf(
                                        "type" to "object",
                                        "properties" to mapOf(
                                            "day" to mapOf("type" to "string", "enum" to listOf("SAT", "SUN")),
                                            "start" to mapOf("type" to "string"),
                                            "end" to mapOf("type" to "string")
                                        ),
                                        "required" to listOf("day", "start", "end"),
                                        "additionalProperties" to false
                                    )
                                ),
                                "reason" to mapOf("type" to "string")
                            ),
                            "required" to listOf("id", "status", "windows", "reason"),
                            "additionalProperties" to false
                        )
                    )
                ),
                "required" to listOf("items"),
                "additionalProperties" to false
            )
        )
    )
}
