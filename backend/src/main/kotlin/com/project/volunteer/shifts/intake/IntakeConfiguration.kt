package com.project.volunteer.shifts.intake

import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.repository.UserRepository
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.mongodb.core.MongoTemplate

@Configuration(proxyBeanMethods = false)
class IntakeConfiguration {
    @Bean
    fun importService(store: IntakeStore) = ImportService(store)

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
