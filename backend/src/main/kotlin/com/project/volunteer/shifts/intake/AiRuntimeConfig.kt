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
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

private const val GLOBAL_CONFIG_ID = "global"
private const val DEFAULT_CONFIG_TIMEOUT_SEC = 30L
private const val MAX_URL_LENGTH = 500
private const val MAX_MODEL_LENGTH = 120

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
