package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.AiChatTransport
import com.project.volunteer.shifts.intake.AiConfigStore
import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.MemoryAiConfigStore
import com.project.volunteer.shifts.intake.fold
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.HttpURLConnection
import java.security.Principal as JavaPrincipal

private const val DEFAULT_PLAN_AI_TIMEOUT_SEC = 45L
private const val DEFAULT_PLAN_AI_MAX_TOKENS = 2400
private const val MAX_PROMPT_LENGTH = 2000
private const val MAX_CONTEXT_PEOPLE = 120
private const val MAX_SHIFT_ID_LEN = 40
private const val MAX_SLUG_LEN = 16
private const val ADULT_AGE = 18
private const val DEFAULT_MODEL_NAME = "qwen/qwen3-1.7b"

private const val AI_PLANNER_SYSTEM_PROMPT = """/no_think
You are an action-executing AI shift planner for a weekend volunteer event (SAT and SUN only).
Given the organizer's instruction, current shifts, and volunteer roster (with personId, windows, preferredPost, tags), output ONLY JSON matching the schema to create/update/delete shifts and arrange people.
Rules:
1. Days must be "SAT" or "SUN". Times must be 24h "HH:MM" with start < end. 0 <= min <= max and max > 0.
2. To create or edit shifts, put entries in upsertShifts. Omit shiftId when creating a new shift (or reuse an existing shiftId when editing an existing shift).
3. To remove shifts, put their exact shiftId in deleteShiftIds.
4. For specific named volunteers or constraints (e.g. "put Alex on Registration", "move Maria to Stage"), use exact personId and shiftId from the input in assignments, moves, or unassignments. Never invent personIds.
5. Whenever the user wants volunteers arranged, scheduled, balanced, or assigned across shifts (including "create shifts and arrange people"), set autoArrange=true so the constraint solver fills remaining seats without overlaps or availability violations.
6. Set keepManual=false only if the user explicitly asks to clear/rearrange all manual assignments from scratch. Set fillOptional=false only if they ask for minimums only.
7. Write a concise summary in the same language as the user instruction."""

data class AiPlanRequest(
    val prompt: String? = null,
    val expectedVersion: Long? = null
)

data class AiAppliedAction(
    val type: String,
    val detail: String
)

data class AiPlanResult(
    val model: String,
    val summary: String,
    val actions: List<AiAppliedAction>,
    val warnings: List<String>,
    val plan: PlanView
)

data class AiShiftDirective(
    val shiftId: String? = null,
    val day: String = "",
    val start: String = "",
    val end: String = "",
    val post: String = "",
    val min: Int = 1,
    val max: Int = 1
)

data class AiSeatDirective(
    val shiftId: String = "",
    val personId: String = ""
)

data class AiMoveDirective(
    val personId: String = "",
    val fromShiftId: String = "",
    val toShiftId: String = ""
)

data class AiPlanDirectives(
    val summary: String = "",
    val upsertShifts: List<AiShiftDirective> = emptyList(),
    val deleteShiftIds: List<String> = emptyList(),
    val assignments: List<AiSeatDirective> = emptyList(),
    val unassignments: List<AiSeatDirective> = emptyList(),
    val moves: List<AiMoveDirective> = emptyList(),
    val autoArrange: Boolean = false,
    val keepManual: Boolean = true,
    val fillOptional: Boolean = true
)

data class AiContextShift(
    val shiftId: String,
    val day: String,
    val start: String,
    val end: String,
    val post: String,
    val min: Int,
    val max: Int,
    val assignedIds: List<String>
)

data class AiContextPerson(
    val personId: String,
    val name: String,
    val preferredPost: String?,
    val windows: List<String>,
    val assignedShiftIds: List<String>,
    val tags: List<String>
)

data class AiPlanContext(
    val shifts: List<AiContextShift>,
    val people: List<AiContextPerson>,
    val totalPeople: Int
)

interface AiPlanClient {
    val modelName: String
    fun plan(prompt: String, context: AiPlanContext): AiPlanDirectives
}

class DynamicAiPlanClient(
    private val store: AiConfigStore,
    private val timeoutSeconds: Long = DEFAULT_PLAN_AI_TIMEOUT_SEC
) : AiPlanClient {
    override val modelName: String
        get() = store.read().model.ifBlank { DEFAULT_MODEL_NAME }

    override fun plan(prompt: String, context: AiPlanContext): AiPlanDirectives {
        val cfg = store.read()
        if (!cfg.enabled || cfg.baseUrl.isBlank()) {
            throw IntakeError(
                "AI_UNAVAILABLE",
                "Local AI assistant is not enabled on this environment.",
                HttpURLConnection.HTTP_UNAVAILABLE
            )
        }
        val model = cfg.model.ifBlank { DEFAULT_MODEL_NAME }
        return HttpAiPlanClient(cfg.baseUrl, model, cfg.apiKey, timeoutSeconds).plan(prompt, context)
    }
}

class HttpAiPlanClient(
    baseUrl: String,
    override val modelName: String,
    apiKey: String = "",
    timeoutSeconds: Long = DEFAULT_PLAN_AI_TIMEOUT_SEC
) : AiPlanClient {
    private val transport = AiChatTransport(baseUrl, modelName, apiKey, timeoutSeconds)
    private val mapper = JsonMapper.builder().build()

    override fun plan(prompt: String, context: AiPlanContext): AiPlanDirectives {
        val userPayload = mapper.writeValueAsString(
            mapOf(
                "instruction" to prompt,
                "currentShifts" to context.shifts,
                "people" to context.people,
                "totalPeople" to context.totalPeople
            )
        )
        val raw = transport.completeJson(
            systemPrompt = AI_PLANNER_SYSTEM_PROMPT,
            userContent = userPayload,
            schema = aiPlannerSchema(),
            maxTokens = DEFAULT_PLAN_AI_MAX_TOKENS
        )
        return parseDirectives(raw)
    }

    private fun parseDirectives(raw: String): AiPlanDirectives = try {
        val node = mapper.readTree(raw)
        AiPlanDirectives(
            summary = node["summary"]?.asString().orEmpty().trim(),
            upsertShifts = parseShiftDirectives(node["upsertShifts"]),
            deleteShiftIds = parseStringList(node["deleteShiftIds"]),
            assignments = parseSeatDirectives(node["assignments"]),
            unassignments = parseSeatDirectives(node["unassignments"]),
            moves = parseMoveDirectives(node["moves"]),
            autoArrange = node["autoArrange"]?.asBoolean() ?: false,
            keepManual = node["keepManual"]?.asBoolean() ?: true,
            fillOptional = node["fillOptional"]?.asBoolean() ?: true
        )
    } catch (ex: JacksonException) {
        throw IntakeError(
            "AI_UNAVAILABLE",
            "AI planner response could not be parsed (${ex.originalMessage ?: "invalid JSON"}).",
            HttpURLConnection.HTTP_UNAVAILABLE
        ).apply { initCause(ex) }
    }

    private fun parseStringList(node: JsonNode?): List<String> =
        if (node != null && node.isArray) node.mapNotNull { it.asString()?.trim()?.takeIf(String::isNotEmpty) }
        else emptyList()

    private fun parseShiftDirectives(node: JsonNode?): List<AiShiftDirective> =
        if (node != null && node.isArray) node.mapNotNull(::parseSingleShiftDirective) else emptyList()

    private fun parseSingleShiftDirective(entry: JsonNode): AiShiftDirective? {
        val post = entry["post"]?.asString()?.trim().orEmpty()
        val day = entry["day"]?.asString()?.trim().orEmpty()
        val start = entry["start"]?.asString()?.trim().orEmpty()
        val end = entry["end"]?.asString()?.trim().orEmpty()
        val min = entry["min"]?.asInt() ?: 1
        val max = entry["max"]?.asInt() ?: maxOf(min, 1)
        val hasRequired = listOf(post, day, start, end).all(String::isNotEmpty)
        return if (hasRequired) {
            AiShiftDirective(
                shiftId = entry["shiftId"]?.asString()?.trim()?.takeIf(String::isNotEmpty),
                day = day,
                start = start,
                end = end,
                post = post,
                min = min,
                max = max
            )
        } else {
            null
        }
    }

    private fun parseSeatDirectives(node: JsonNode?): List<AiSeatDirective> {
        if (node == null || !node.isArray) return emptyList()
        return node.mapNotNull { entry ->
            val shiftId = entry["shiftId"]?.asString()?.trim().orEmpty()
            val personId = entry["personId"]?.asString()?.trim().orEmpty()
            if (shiftId.isEmpty() || personId.isEmpty()) null else AiSeatDirective(shiftId, personId)
        }
    }

    private fun parseMoveDirectives(node: JsonNode?): List<AiMoveDirective> {
        if (node == null || !node.isArray) return emptyList()
        return node.mapNotNull { entry ->
            val personId = entry["personId"]?.asString()?.trim().orEmpty()
            val fromShiftId = entry["fromShiftId"]?.asString()?.trim().orEmpty()
            val toShiftId = entry["toShiftId"]?.asString()?.trim().orEmpty()
            if (personId.isEmpty() || fromShiftId.isEmpty() || toShiftId.isEmpty()) {
                null
            } else {
                AiMoveDirective(personId, fromShiftId, toShiftId)
            }
        }
    }
}

class AiPlanService(
    private val kit: PlanKit,
    private val access: PlanAccess,
    private val client: AiPlanClient
) {
    fun execute(event: String, actor: String, request: AiPlanRequest): AiPlanResult {
        access.organizer(event, actor)
        val prompt = request.prompt.orEmpty().trim()
        if (prompt.isEmpty()) {
            throw IntakeError("INVALID_INPUT", "Enter an instruction for the AI planner.", HTTP_BAD_REQUEST)
        }
        if (prompt.length > MAX_PROMPT_LENGTH) {
            throw IntakeError("INVALID_INPUT", "Prompt is too long (max $MAX_PROMPT_LENGTH chars).", HTTP_BAD_REQUEST)
        }

        val initial = kit.loadAllowingEmpty(event)
        kit.requireVersion(initial, request.expectedVersion)
        val directives = client.plan(prompt, buildContext(initial))

        val outcome = kit.updateAllowingEmpty(event) { plan ->
            kit.requireVersion(plan, request.expectedVersion)
            applyDirectives(plan, directives)
        }
        val finalView = planView(kit.load(event), true)
        val summary = directives.summary.ifBlank {
            if (outcome.actions.isEmpty()) "No changes applied."
            else "Applied ${outcome.actions.size} action(s) with ${client.modelName}."
        }
        return AiPlanResult(client.modelName, summary, outcome.actions, outcome.warnings, finalView)
    }

    private fun buildContext(plan: Plan): AiPlanContext {
        val shifts = plan.shifts.values
            .sortedWith(compareBy({ it.day }, { it.start }, { it.shiftId }))
            .map { s ->
                AiContextShift(
                    shiftId = s.shiftId,
                    day = s.day,
                    start = s.start,
                    end = s.end,
                    post = s.post,
                    min = s.min,
                    max = s.max,
                    assignedIds = plan.seats(s.shiftId).map { it.personId }
                )
            }
        val assignedByPerson = plan.assignments.groupBy({ it.personId }, { it.shiftId })
        val peopleList = plan.people.values
            .sortedWith(compareBy({ it.displayName.lowercase() }, { it.personId }))
            .take(MAX_CONTEXT_PEOPLE)
            .map { p ->
                AiContextPerson(
                    personId = p.personId,
                    name = p.displayName,
                    preferredPost = p.preferredPost?.takeIf { it.isNotBlank() },
                    windows = p.windows.map { "${it.day} ${it.start}-${it.end}" },
                    assignedShiftIds = assignedByPerson[p.personId].orEmpty(),
                    tags = extractSafeTags(p)
                )
            }
        return AiPlanContext(shifts, peopleList, plan.people.size)
    }

    private fun applyDirectives(plan: Plan, directives: AiPlanDirectives): Change<ApplyOutcome> {
        val working = WorkingPlan(plan)
        directives.deleteShiftIds.forEach { deleteOneShift(working, it) }
        directives.upsertShifts.forEach { upsertOneShift(working, it) }
        directives.unassignments.forEach { unassignOne(working, it) }
        directives.moves.forEach { moveOne(working, it) }
        directives.assignments.forEach { assignOne(working, it) }
        if (directives.autoArrange) {
            applyAutoArrange(working, directives.keepManual, directives.fillOptional)
        }
        if (working.shifts.isEmpty()) {
            throw IntakeError(
                "AI_NO_SHIFTS",
                "No shifts exist yet and the AI did not specify any valid shifts to create.",
                HTTP_BAD_REQUEST
            )
        }
        return Change(working.toState(), ApplyOutcome(working.actions, working.warnings))
    }

    private fun deleteOneShift(w: WorkingPlan, rawId: String) {
        val shiftId = w.resolveShiftId(rawId)
        if (shiftId == null) {
            w.warnings += "Shift '$rawId' was not found to delete."
            return
        }
        val seats = w.assignments.filter { it.shiftId == shiftId }
        if (seats.any { w.plan.recorded(it) }) {
            w.warnings += "Skipped deleting shift $shiftId because attendance is already recorded."
            return
        }
        w.assignments.removeAll { it.shiftId == shiftId }
        w.shifts.remove(shiftId)
        w.customShifts.removeAll { it.shiftId == shiftId }
        if (w.plan.snapshot.shifts.any { it.shiftId == shiftId }) {
            w.removedShifts += shiftId
        }
        w.coordinators = w.coordinators.map { it.copy(shiftIds = it.shiftIds - shiftId) }
        w.actions += AiAppliedAction("DELETE_SHIFT", "Deleted shift $shiftId")
    }

    private fun upsertOneShift(w: WorkingPlan, dir: AiShiftDirective) {
        val parsed = buildValidatedShift(w, dir)
        if (parsed == null) {
            w.warnings += "Skipped invalid shift '${dir.post}' (${dir.day} ${dir.start}-${dir.end})."
            return
        }
        val (shift, isUpdate) = parsed
        if (isUpdate && !reconcileUpdatedShiftSeats(w, shift)) return
        w.shifts[shift.shiftId] = shift
        w.customShifts.removeAll { it.shiftId == shift.shiftId }
        w.customShifts += shift
        w.removedShifts.remove(shift.shiftId)
        val type = if (isUpdate) "UPDATE_SHIFT" else "CREATE_SHIFT"
        val label = "${shift.shiftId}: ${shift.day} ${shift.start}-${shift.end} ${shift.post} " +
            "(${shift.min}..${shift.max})"
        w.actions += AiAppliedAction(type, label)
    }

    private fun buildValidatedShift(w: WorkingPlan, dir: AiShiftDirective): Pair<Shift, Boolean>? {
        val existingId = dir.shiftId?.let { w.resolveShiftId(it) }
        val isUpdate = existingId != null
        val targetId = existingId ?: w.allocateShiftId(dir.shiftId, dir.day, dir.post)
        val req = ShiftRequest(
            day = dir.day,
            start = dir.start,
            end = dir.end,
            post = dir.post,
            min = dir.min.coerceAtLeast(0),
            max = maxOf(dir.max, maxOf(dir.min, 1))
        )
        return try {
            checkedShift(targetId, req) to isUpdate
        } catch (_: IntakeError) {
            null
        }
    }

    private fun reconcileUpdatedShiftSeats(w: WorkingPlan, shift: Shift): Boolean {
        val rest = w.assignments.filter { it.shiftId != shift.shiftId }
        val own = w.assignments.filter { it.shiftId == shift.shiftId }
            .sortedWith(compareBy({ !w.plan.recorded(it) }, { it.source != Source.MANUAL }, { it.personId }))
        val kept = mutableListOf<Assignment>()
        for (seat in own) {
            val person = w.plan.people[seat.personId] ?: continue
            val held = w.plan.held(seat.personId, rest)
            if (refusal(person, shift, held, kept.size) == null) kept += seat
        }
        val dropped = own.filter { it !in kept }
        if (dropped.any { w.plan.recorded(it) }) {
            w.warnings += "Skipped updating ${shift.shiftId}: would drop a seat with recorded attendance."
            return false
        }
        w.assignments.removeAll { it.shiftId == shift.shiftId }
        w.assignments += kept
        if (dropped.isNotEmpty()) {
            w.warnings += "Updating ${shift.shiftId} removed ${dropped.size} conflicting seat(s)."
        }
        return true
    }

    private fun unassignOne(w: WorkingPlan, item: AiSeatDirective) {
        val shiftId = w.resolveShiftId(item.shiftId)
        val personId = w.resolvePersonId(item.personId)
        if (shiftId == null || personId == null) {
            w.warnings += "Could not unassign '${item.personId}' from '${item.shiftId}': unknown shift or person."
        } else {
            val seat = w.assignments.firstOrNull { it.shiftId == shiftId && it.personId == personId }
            if (seat != null && w.plan.recorded(seat)) {
                w.warnings += "Kept ${w.personLabel(personId)} on $shiftId: attendance already recorded."
            } else if (seat != null) {
                w.assignments.remove(seat)
                w.actions += AiAppliedAction("UNASSIGN", "Removed ${w.personLabel(personId)} from $shiftId")
            }
        }
    }

    private fun moveOne(w: WorkingPlan, item: AiMoveDirective) {
        val personId = w.resolvePersonId(item.personId)
        val fromId = w.resolveShiftId(item.fromShiftId)
        val toId = w.resolveShiftId(item.toShiftId)
        if (personId == null || fromId == null || toId == null) {
            w.warnings += "Could not move '${item.personId}' (${item.fromShiftId} -> ${item.toShiftId})."
            return
        }
        val fromSeat = w.assignments.firstOrNull { it.shiftId == fromId && it.personId == personId }
        val refusal = fromSeat?.let { w.refusalFor(w.assignments.filter { a -> a != it }, toId, personId) }
        when {
            fromSeat == null -> w.warnings += "${w.personLabel(personId)} is not assigned to $fromId."
            w.plan.recorded(fromSeat) ->
                w.warnings += "Cannot move ${w.personLabel(personId)} from $fromId: attendance already recorded."
            refusal != null ->
                w.warnings += "Could not move ${w.personLabel(personId)} to $toId: ${refusal.message}"
            else -> {
                w.assignments.remove(fromSeat)
                w.assignments += Assignment(toId, personId, Source.MANUAL)
                w.actions += AiAppliedAction("MOVE", "Moved ${w.personLabel(personId)} from $fromId to $toId")
            }
        }
    }

    private fun assignOne(w: WorkingPlan, item: AiSeatDirective) {
        val shiftId = w.resolveShiftId(item.shiftId)
        val personId = w.resolvePersonId(item.personId)
        if (shiftId == null || personId == null) {
            w.warnings += "Could not assign '${item.personId}' to '${item.shiftId}': unknown shift or person."
        } else if (w.assignments.none { it.shiftId == shiftId && it.personId == personId }) {
            val refusal = w.refusalFor(w.assignments, shiftId, personId)
            if (refusal != null) {
                w.warnings += "Could not assign ${w.personLabel(personId)} to $shiftId: ${refusal.message}"
            } else {
                w.assignments += Assignment(shiftId, personId, Source.MANUAL)
                w.actions += AiAppliedAction("ASSIGN", "Assigned ${w.personLabel(personId)} to $shiftId")
            }
        }
    }

    private fun applyAutoArrange(w: WorkingPlan, keepManual: Boolean, fillOptional: Boolean) {
        if (w.plan.people.isEmpty()) {
            w.warnings += "No volunteers with availability windows yet; import or add volunteers to assign seats."
            return
        }
        val fixed = w.assignments.filter { (keepManual && it.source == Source.MANUAL) || w.plan.recorded(it) }
        val generated = Generator(w.shifts.values.toList(), w.plan.people.values.toList(), fixed).run(fillOptional)
        w.assignments.clear()
        w.assignments += generated
        w.actions += AiAppliedAction(
            "AUTO_ARRANGE",
            "Arranged ${generated.size} assignment(s) across ${w.shifts.size} shift(s)"
        )
    }

    private data class ApplyOutcome(val actions: List<AiAppliedAction>, val warnings: List<String>)

    private class WorkingPlan(val plan: Plan) {
        val shifts = plan.shifts.toMutableMap()
        val customShifts = plan.state.customShifts.toMutableList()
        val removedShifts = plan.state.removedShifts.toMutableSet()
        val assignments = plan.assignments.toMutableList()
        var coordinators = plan.state.coordinators
        val actions = mutableListOf<AiAppliedAction>()
        val warnings = mutableListOf<String>()

        fun resolveShiftId(raw: String): String? {
            val clean = raw.trim()
            val byId = if (clean in shifts) clean else shifts.keys.firstOrNull { it.equals(clean, ignoreCase = true) }
            val folded = fold(clean)
            return byId ?: shifts.values.filter { fold(it.post) == folded }.singleOrNull()?.shiftId
        }

        fun resolvePersonId(raw: String): String? {
            val clean = raw.trim()
            val byId = if (clean in plan.people) {
                clean
            } else {
                plan.people.keys.firstOrNull { it.equals(clean, ignoreCase = true) }
            }
            val folded = fold(clean)
            return byId ?: plan.people.values.filter { fold(it.displayName) == folded }.singleOrNull()?.personId
        }

        fun personLabel(personId: String): String = plan.people[personId]?.displayName ?: personId

        fun refusalFor(list: List<Assignment>, shiftId: String, personId: String): Refusal? {
            val shift = shifts[shiftId]
            val person = plan.people[personId]
            return if (shift == null || person == null) {
                null
            } else {
                val held = list.filter { it.personId == personId }.mapNotNull { shifts[it.shiftId] }
                val others = list.count { it.shiftId == shiftId }
                refusal(person, shift, held, others)
            }
        }

        fun allocateShiftId(preferred: String?, day: String, post: String): String {
            val cleaned = preferred?.trim().orEmpty().replace(Regex("""[^A-Za-z0-9_.-]"""), "-")
                .trim('-').take(MAX_SHIFT_ID_LEN)
            if (cleaned.isNotEmpty() && cleaned !in shifts) return cleaned
            val dayPart = day.trim().uppercase().takeIf { it == "SAT" || it == "SUN" } ?: "SAT"
            val slug = fold(post).replace(Regex("""[^a-z0-9]+"""), "-").trim('-').uppercase()
                .take(MAX_SLUG_LEN).ifEmpty { "SHIFT" }
            var index = 1
            while (true) {
                val candidate = "AI-$dayPart-$slug-$index".take(MAX_SHIFT_ID_LEN)
                if (candidate !in shifts) return candidate
                index++
            }
        }

        fun toState(): PlanState = plan.state.copy(
            assignments = assignments.distinctBy { it.shiftId to it.personId },
            customShifts = customShifts.distinctBy { it.shiftId },
            removedShifts = removedShifts.toList(),
            coordinators = coordinators
        )
    }
}

@Configuration(proxyBeanMethods = false)
class AiPlanConfiguration {
    @Bean
    fun aiPlanService(
        kit: PlanKit,
        access: PlanAccess,
        @Autowired(required = false) aiConfigStore: AiConfigStore?,
        env: Environment
    ): AiPlanService {
        val timeout = env.getProperty("shifts.ai.timeout-seconds", Long::class.java, DEFAULT_PLAN_AI_TIMEOUT_SEC)
        val store = aiConfigStore ?: MemoryAiConfigStore()
        return AiPlanService(kit, access, DynamicAiPlanClient(store, timeout))
    }
}

@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class AiPlanController(private val ai: AiPlanService) {
    @PostMapping("/plan/ai-assist", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun assist(
        @PathVariable eventId: String,
        @RequestBody request: AiPlanRequest,
        principal: JavaPrincipal?
    ): ResponseEntity<AiPlanResult> {
        val actor = (principal as? Principal)?.userId
            ?: throw IntakeError("LOGIN", "Sign in first.", HttpURLConnection.HTTP_UNAUTHORIZED)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ai.execute(eventId, actor, request))
    }

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}

private fun extractSafeTags(person: Person): List<String> {
    val note = fold(person.notes.orEmpty())
    val tags = mutableListOf<String>()
    if (person.age != null && person.age < ADULT_AGE) {
        tags += if ("acord parinte" in note) "minor_consent" else "minor_no_consent"
    }
    if ("masina" in note || Regex("""\bcar\b""").containsMatchIn(note)) tags += "has_car"
    if ("anul trecut" in note || "returning" in note) tags += "returning"
    if ("prima data" in note || "first time" in note) tags += "first_timer"
    if ("alerg" in note || "allerg" in note) tags += "health_note"
    if ("prieten" in note) tags += "bring_friend"
    return tags
}

private fun aiPlannerSchema(): Map<String, Any> = mapOf(
    "type" to "json_schema",
    "json_schema" to mapOf(
        "name" to "ai_shift_plan",
        "strict" to true,
        "schema" to mapOf(
            "type" to "object",
            "properties" to mapOf(
                "summary" to mapOf("type" to "string"),
                "upsertShifts" to shiftDirectiveSchema(),
                "deleteShiftIds" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                "assignments" to seatListSchema(),
                "unassignments" to seatListSchema(),
                "moves" to moveListSchema(),
                "autoArrange" to mapOf("type" to "boolean"),
                "keepManual" to mapOf("type" to "boolean"),
                "fillOptional" to mapOf("type" to "boolean")
            ),
            "required" to listOf(
                "summary", "upsertShifts", "deleteShiftIds", "assignments",
                "unassignments", "moves", "autoArrange", "keepManual", "fillOptional"
            ),
            "additionalProperties" to false
        )
    )
)

private fun shiftDirectiveSchema(): Map<String, Any> = mapOf(
    "type" to "array",
    "items" to mapOf(
        "type" to "object",
        "properties" to mapOf(
            "shiftId" to mapOf("type" to "string"),
            "day" to mapOf("type" to "string", "enum" to listOf("SAT", "SUN")),
            "start" to mapOf("type" to "string"),
            "end" to mapOf("type" to "string"),
            "post" to mapOf("type" to "string"),
            "min" to mapOf("type" to "integer"),
            "max" to mapOf("type" to "integer")
        ),
        "required" to listOf("day", "start", "end", "post", "min", "max"),
        "additionalProperties" to false
    )
)

private fun moveListSchema(): Map<String, Any> = mapOf(
    "type" to "array",
    "items" to mapOf(
        "type" to "object",
        "properties" to mapOf(
            "personId" to mapOf("type" to "string"),
            "fromShiftId" to mapOf("type" to "string"),
            "toShiftId" to mapOf("type" to "string")
        ),
        "required" to listOf("personId", "fromShiftId", "toShiftId"),
        "additionalProperties" to false
    )
)

private fun seatListSchema(): Map<String, Any> = mapOf(
    "type" to "array",
    "items" to mapOf(
        "type" to "object",
        "properties" to mapOf(
            "shiftId" to mapOf("type" to "string"),
            "personId" to mapOf("type" to "string")
        ),
        "required" to listOf("shiftId", "personId"),
        "additionalProperties" to false
    )
)
