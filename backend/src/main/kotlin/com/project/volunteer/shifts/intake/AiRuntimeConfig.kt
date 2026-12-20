package com.project.volunteer.shifts.intake

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private const val GLOBAL_CONFIG_ID = "global"
private const val DEFAULT_CONFIG_TIMEOUT_SEC = 30L
private const val MAX_URL_LENGTH = 500
private const val MAX_MODEL_LENGTH = 120
private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299
private const val DEFAULT_CHAT_MAX_TOKENS = 1600

data class AiConfig(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val model: String = "qwen/qwen3-1.7b",
    val apiKey: String = ""
) {
    fun toView() = AiConfigView(enabled, baseUrl, model, apiKey.isNotBlank())
}

data class AiConfigView(
    val enabled: Boolean,
    val baseUrl: String,
    val model: String,
    val hasApiKey: Boolean
)

data class AiConfigUpdateRequest(
    val enabled: Boolean,
    val baseUrl: String = "",
    val model: String = "",
    val apiKey: String? = null
)

interface AiConfigStore {
    fun read(): AiConfig
    fun save(next: AiConfig): AiConfig
}

class MemoryAiConfigStore(initial: AiConfig = AiConfig()) : AiConfigStore {
    @Volatile
    private var current = initial

    override fun read(): AiConfig = current

    @Synchronized
    override fun save(next: AiConfig): AiConfig {
        current = next
        return current
    }
}

@Document(collection = "shifts_ai_config")
internal data class AiConfigDocument(
    @Id val id: String = GLOBAL_CONFIG_ID,
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val model: String = "qwen/qwen3-1.7b",
    val apiKey: String = ""
) {
    fun toConfig() = AiConfig(enabled, baseUrl, model, apiKey)
}

class MongoAiConfigStore(
    private val mongo: MongoTemplate,
    private val defaults: AiConfig
) : AiConfigStore {
    override fun read(): AiConfig =
        mongo.findById(GLOBAL_CONFIG_ID, AiConfigDocument::class.java)?.toConfig() ?: defaults

    override fun save(next: AiConfig): AiConfig {
        mongo.save(AiConfigDocument(GLOBAL_CONFIG_ID, next.enabled, next.baseUrl, next.model, next.apiKey))
        return next
    }
}

private val BLOCKED_LOCAL_HOSTS = setOf("host.docker.internal", "localhost")

internal fun validateAiBaseUrl(rawUrl: String, allowLocal: Boolean): String {
    val trimmed = rawUrl.trim().trimEnd('/')
    if (trimmed.isEmpty()) invalid("Specificați baseUrl când AI-ul este activat.")
    if (trimmed.length > MAX_URL_LENGTH) invalid("URL-ul AI este prea lung.")
    val uri = parseAiUri(trimmed, allowLocal)
    if (!allowLocal) requirePublicHost(uri.host.trim().lowercase())
    return trimmed
}

private fun parseAiUri(trimmed: String, allowLocal: Boolean): URI {
    val uri = try {
        URI(trimmed)
    } catch (ex: IllegalArgumentException) {
        throw IntakeError("INVALID_INPUT", "URL invalid: ${ex.message ?: "format incorect"}.").apply { initCause(ex) }
    }
    val scheme = uri.scheme?.lowercase().orEmpty()
    val validScheme = scheme == "https" || (allowLocal && scheme == "http")
    if (!validScheme) {
        val msg = if (allowLocal) "Folosiți http:// sau https://." else "În producție este permis doar https://."
        invalid(msg)
    }
    if (!uri.userInfo.isNullOrBlank()) invalid("URL-ul nu trebuie să conțină credențiale.")
    if (uri.host.isNullOrBlank()) invalid("Lipsește hostul din URL.")
    return uri
}

private fun requirePublicHost(host: String) {
    if (host in BLOCKED_LOCAL_HOSTS || host.endsWith(".local")) {
        invalid("Hostul local nu este permis în producție.")
    }
    val addresses = try {
        InetAddress.getAllByName(host)
    } catch (ex: UnknownHostException) {
        throw IntakeError("INVALID_INPUT", "Host necunoscut: ${ex.message ?: host}.").apply { initCause(ex) }
    }
    val hasPrivate = addresses.any {
        it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress
    }
    if (hasPrivate) invalid("Adresele interne sau loopback nu sunt permise.")
}

class DynamicAiAvailabilityClient(
    private val store: AiConfigStore,
    private val timeoutSeconds: Long = DEFAULT_CONFIG_TIMEOUT_SEC
) : AiAvailabilityClient {
    override val modelName: String
        get() = store.read().model.ifBlank { "qwen/qwen3-1.7b" }

    override fun suggest(items: List<AiPhraseInput>, bounds: Map<String, Window>): List<AiPhraseOutput> {
        val cfg = store.read()
        if (!cfg.enabled || cfg.baseUrl.isBlank()) {
            throw IntakeError(
                "AI_UNAVAILABLE",
                "Asistentul AI nu este activat pe acest mediu.",
                HttpURLConnection.HTTP_UNAVAILABLE
            )
        }
        val model = cfg.model.ifBlank { "qwen/qwen3-1.7b" }
        return HttpAiAvailabilityClient(cfg.baseUrl, model, cfg.apiKey, timeoutSeconds).suggest(items, bounds)
    }
}

class AiChatTransport(
    baseUrl: String,
    val modelName: String,
    private val apiKey: String = "",
    timeoutSeconds: Long = DEFAULT_CONFIG_TIMEOUT_SEC
) {
    private val endpoint = baseUrl.trimEnd('/') + "/chat/completions"
    private val http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(timeoutSeconds))
        .build()
    private val timeout = Duration.ofSeconds(timeoutSeconds)
    private val mapper = JsonMapper.builder().build()

    fun completeJson(
        systemPrompt: String,
        userContent: String,
        schema: Map<String, Any>,
        maxTokens: Int = DEFAULT_CHAT_MAX_TOKENS
    ): String {
        val first = sendChat(buildPayload(systemPrompt, userContent, schema, strictSchema = true, maxTokens))
        val response = if (first.statusCode() == HttpURLConnection.HTTP_BAD_REQUEST) {
            sendChat(buildPayload(systemPrompt, userContent, schema, strictSchema = false, maxTokens))
        } else {
            first
        }
        if (response.statusCode() !in HTTP_OK_MIN..HTTP_OK_MAX) {
            throw IntakeError(
                "AI_UNAVAILABLE",
                "Serviciul AI a răspuns cu cod ${response.statusCode()}.",
                HttpURLConnection.HTTP_UNAVAILABLE
            )
        }
        val root = mapper.readTree(response.body())
        val content = root["choices"]?.get(0)?.get("message")?.get("content")?.asString().orEmpty()
        return stripThinkAndFences(content)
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
            throw IntakeError(
                "AI_UNAVAILABLE",
                "Serviciul AI local nu răspunde (${ex.message ?: "conexiune eșuată"}).",
                HttpURLConnection.HTTP_UNAVAILABLE
            ).apply { initCause(ex) }
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IntakeError(
                "AI_UNAVAILABLE",
                "Analiza AI a fost întreruptă (${ex.message ?: "întrerupt"}).",
                HttpURLConnection.HTTP_UNAVAILABLE
            ).apply { initCause(ex) }
        }
    }

    private fun buildPayload(
        systemPrompt: String,
        userContent: String,
        schema: Map<String, Any>,
        strictSchema: Boolean,
        maxTokens: Int
    ): Map<String, Any> = mapOf(
        "model" to modelName,
        "temperature" to 0,
        "max_tokens" to maxTokens,
        "response_format" to if (strictSchema) schema else mapOf("type" to "json_object"),
        "messages" to listOf(
            mapOf("role" to "system", "content" to systemPrompt),
            mapOf("role" to "user", "content" to userContent)
        )
    )

    companion object {
        fun stripThinkAndFences(raw: String): String {
            val noThink = raw.replace(Regex("""<think>.*?</think>""", RegexOption.DOT_MATCHES_ALL), "").trim()
            val fenced = Regex("""```(?:json)?\s*(.*?)```""", RegexOption.DOT_MATCHES_ALL).find(noThink)
            return fenced?.groupValues?.get(1)?.trim() ?: noThink
        }
    }
}

@RestController
@RequestMapping("/api/v1/admin/shifts/ai-config")
@PreAuthorize("hasRole('ADMIN')")
class AiConfigController(
    private val store: AiConfigStore,
    private val allowLocal: Boolean = false
) {
    @GetMapping
    fun getConfig(): ResponseEntity<AiConfigView> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(store.read().toView())

    @PutMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun updateConfig(@RequestBody request: AiConfigUpdateRequest): ResponseEntity<AiConfigView> {
        val existing = store.read()
        val cleanUrl = if (request.enabled || request.baseUrl.isNotBlank()) {
            validateAiBaseUrl(request.baseUrl, allowLocal)
        } else {
            ""
        }
        val cleanModel = request.model.trim().ifEmpty { existing.model.ifBlank { "qwen/qwen3-1.7b" } }
        if (cleanModel.length > MAX_MODEL_LENGTH) invalid("Numele modelului este prea lung.")
        val cleanKey = request.apiKey?.trim() ?: existing.apiKey
        val saved = store.save(AiConfig(request.enabled, cleanUrl, cleanModel, cleanKey))
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(saved.toView())
    }

    @ExceptionHandler(IntakeError::class)
    fun problem(error: IntakeError) = ResponseEntity.status(error.status).body(
        mapOf("code" to error.code, "message" to error.message)
    )
}
