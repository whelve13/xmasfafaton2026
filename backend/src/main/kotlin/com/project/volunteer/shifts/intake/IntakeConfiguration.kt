package com.project.volunteer.shifts.intake

import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.repository.UserRepository
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.mongodb.core.MongoTemplate

private const val DEFAULT_AI_TIMEOUT_SECONDS = 30L

@Configuration(proxyBeanMethods = false)
class IntakeConfiguration {
    @Bean
    fun aiConfigStore(mongo: MongoTemplate, env: Environment): AiConfigStore {
        val defaults = AiConfig(
            enabled = env.getProperty("shifts.ai.enabled", Boolean::class.java, false),
            baseUrl = env.getProperty("shifts.ai.base-url", "").trim(),
            model = env.getProperty("shifts.ai.model", "qwen/qwen3-1.7b").trim(),
            apiKey = env.getProperty("shifts.ai.api-key", "").trim()
        )
        val local = env.matchesProfiles("local", "test") && !env.matchesProfiles("prod")
        val memory = env.getProperty("shifts.store", if (local) "memory" else "mongo") == "memory"
        return if (local && memory) MemoryAiConfigStore(defaults) else MongoAiConfigStore(mongo, defaults)
    }

    @Bean
    fun aiConfigController(store: AiConfigStore, env: Environment): AiConfigController {
        val allowLocal = env.matchesProfiles("local", "test") && !env.matchesProfiles("prod")
        return AiConfigController(store, allowLocal)
    }

    @Bean
    fun portalEnrollmentSync(
        intake: IntakeStore,
        enrollments: EnrollmentRepository,
        users: UserRepository
    ): PortalEnrollmentSync = PortalEnrollmentBridge(intake, enrollments, users)

    @Bean
    fun importService(
        store: IntakeStore,
        aiConfigStore: AiConfigStore,
        env: Environment,
        portalSync: PortalEnrollmentSync
    ): ImportService {
        val timeout = env.getProperty("shifts.ai.timeout-seconds", Long::class.java, DEFAULT_AI_TIMEOUT_SECONDS)
        return ImportService(
            store,
            aiClient = DynamicAiAvailabilityClient(aiConfigStore, timeout),
            portalSync = portalSync
        )
    }

    // Until the shared port is available, use the existing verified event owner.
    // Never accept a caller role from the browser in this feature.
    @Bean
    @ConditionalOnMissingBean(IntakeStore::class)
    fun intakeStore(mongo: MongoTemplate, events: EventRepository, users: UserRepository,
        env: Environment): IntakeStore {
        val adapter = MongoIntakeStore(mongo, events, users)
        val local = env.matchesProfiles("local", "test") && !env.matchesProfiles("prod")
        val memory = env.getProperty("shifts.store", if (local) "memory" else "mongo") == "memory"
        return if (local && memory) MemoryIntakeStore(adapter) else adapter
    }
}

internal class MemoryIntakeStore(private val access: IntakeStore) : IntakeStore {
    private val events = mutableMapOf<String, IntakeSnapshot>()

    override fun requireOrganizer(event: String, actor: String) = access.requireOrganizer(event, actor)

    @Synchronized
    override fun read(event: String) = events[event] ?: IntakeSnapshot()

    @Synchronized
    override fun save(event: String, expected: Long, next: IntakeSnapshot) {
        if (read(event).revision != expected) conflict()
        events[event] = next
    }
}
