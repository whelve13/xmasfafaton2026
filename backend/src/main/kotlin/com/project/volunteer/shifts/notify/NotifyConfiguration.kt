package com.project.volunteer.shifts.notify

import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.notification.service.EmailService
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanStore
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.util.concurrent.RejectedExecutionException
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Component

// shifts.notifications.enabled=false turns every shift email off. With no SMTP server a failed send is only
// logged, so the local demo works either way (Mailpit shows the mail on :8025). Reminders:
// shifts.notifications.reminder-hours (24) and shifts.notifications.zone (Europe/Chisinau, the zone of the
// imported shift times).
@Configuration(proxyBeanMethods = false)
class NotifyConfiguration {
    // A dedicated executor keeps mail delivery off planner requests without changing other email callers.
    @Bean(defaultCandidate = false)
    fun shiftMailExecutor() = ThreadPoolTaskExecutor().apply {
        corePoolSize = MAIL_WORKERS
        maxPoolSize = MAIL_WORKERS
        queueCapacity = MAIL_QUEUE_CAPACITY
        setThreadNamePrefix("shift-mail-")
        setRejectedExecutionHandler { task, executor ->
            if (executor.isShutdown) throw RejectedExecutionException("Shift mail executor is shutting down")
            task.run()
        }
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(MAIL_SHUTDOWN_SECONDS)
    }

    @Bean
    fun shiftNotifications(
        emails: EmailService, events: EventRepository,
        @Value("\${shifts.notifications.enabled:true}") enabled: Boolean
    ) = ShiftNotifications(emails, { id -> events.findById(id).map { it.details.title.ro }.orElse(null) }, enabled)

    @Bean
    @ConditionalOnMissingBean(ReminderLog::class)
    fun reminderLog(mongo: MongoTemplate, env: Environment): ReminderLog {
        val local = env.matchesProfiles("local", "test") && !env.matchesProfiles("prod")
        val memory = env.getProperty("shifts.store", if (local) "memory" else "mongo") == "memory"
        return if (local && memory) MemoryReminderLog() else MongoReminderLog(mongo)
    }

    @Bean
    fun shiftReminders(
        kit: PlanKit, store: PlanStore, notifications: ShiftNotifications, log: ReminderLog, events: EventRepository,
        @Value("\${shifts.notifications.reminder-hours:24}") hours: Long,
        @Value("\${shifts.notifications.zone:Europe/Chisinau}") zone: String
    ): ShiftReminders {
        val id = ZoneId.of(zone)
        return ShiftReminders(kit, store, notifications, log, Duration.ofHours(hours), id, Clock.systemUTC()) { event ->
            events.findById(event).map { it.details.startTime.atZone(id).toLocalDate() }.orElse(null)
        }
    }

    private companion object {
        const val MAIL_WORKERS = 4
        const val MAIL_QUEUE_CAPACITY = 2500
        const val MAIL_SHUTDOWN_SECONDS = 30
    }
}

@Component
class ShiftReminderScheduler(private val reminders: ShiftReminders) {
    @Scheduled(cron = "0 5 * * * *")
    fun sendDueShiftReminders() {
        reminders.sendDue()
    }
}
