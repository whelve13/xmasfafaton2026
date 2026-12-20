package com.project.volunteer.shifts.planner

import com.project.volunteer.enrollment.EnrollmentStatus
import com.project.volunteer.enrollment.repository.EnrollmentRepository
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.shifts.intake.IntakeStore
import com.project.volunteer.shifts.intake.PortalEnrollmentSync
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import java.time.Clock
import java.time.ZoneId
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.mongodb.core.MongoTemplate

internal class UserAccounts(private val users: UserRepository) : Accounts {
    private fun active(id: String?, email: String?) = (id?.let { users.findById(it).orElse(null) }
        ?: email?.let { users.findByEmail(it).orElse(null) })?.takeIf { it.status == UserStatus.ACTIVE }
        ?.let { Account(it.id.orEmpty(), "${it.firstName} ${it.lastName}".trim(), it.role == UserRole.VOLUNTEER) }

    override fun byEmail(email: String) = active(null, email)

    override fun byId(id: String) = active(id, null)
}

// Only the account's own portal enrollment counts. Withdrawing deletes it, and a CSV row without an
// account has no userId, so neither can hold coordinator rights.
internal class EnrollmentMemberships(private val enrollments: EnrollmentRepository) : Memberships {
    private val active = setOf(EnrollmentStatus.ENROLLED, EnrollmentStatus.CONFIRMED, EnrollmentStatus.COMPLETED)

    override fun activeEnrollment(event: String, userId: String): String? =
        enrollments.findByUserId(userId).filter { it.eventId == event && it.status in active }
            .mapNotNull { it.id }.minOrNull()
}

@Configuration(proxyBeanMethods = false)
class PlannerConfiguration {
    // Same storage choice as the intake feature, so both always read and write the same place.
    @Bean
    @ConditionalOnMissingBean(PlanStore::class)
    fun planStore(mongo: MongoTemplate, env: Environment, intake: IntakeStore): PlanStore {
        val local = env.matchesProfiles("local", "test") && !env.matchesProfiles("prod")
        val memory = env.getProperty("shifts.store", if (local) "memory" else "mongo") == "memory"
        return if (local && memory) MemoryPlanStore { intake.read(it).revision } else MongoPlanStore(mongo)
    }

    @Bean
    @ConditionalOnMissingBean(Accounts::class)
    internal fun accounts(users: UserRepository): Accounts = UserAccounts(users)

    @Bean
    @ConditionalOnMissingBean(Memberships::class)
    internal fun memberships(enrollments: EnrollmentRepository): Memberships = EnrollmentMemberships(enrollments)

    @Bean
    fun planKit(intake: IntakeStore, store: PlanStore, listener: PlanListener) = PlanKit(intake, store, listener)

    @Bean
    fun planAccess(intake: IntakeStore, store: PlanStore, accounts: Accounts, kit: PlanKit, memberships: Memberships) =
        PlanAccess(intake, store, accounts, kit, memberships)

    @Bean
    fun planService(kit: PlanKit, access: PlanAccess, portalSync: PortalEnrollmentSync) =
        PlanService(kit, access, portalSync)

    @Bean
    fun shiftExtras(
        kit: PlanKit,
        access: PlanAccess,
        enrollments: EnrollmentRepository,
        users: UserRepository,
        portalSync: PortalEnrollmentSync
    ) = ShiftExtras(kit, access, Clock.systemUTC(), enrollments, users, portalSync)

    @Bean
    fun shiftService(kit: PlanKit, access: PlanAccess) = ShiftService(kit, access)

    private fun titles(events: EventRepository): (String) -> String? =
        { id -> events.findById(id).map { it.details.title.display() }.orElse(null) }

    @Bean
    fun attendanceService(
        kit: PlanKit,
        access: PlanAccess,
        store: PlanStore,
        events: EventRepository,
        @Value("\${shifts.notifications.zone:$DEFAULT_SHIFT_TIMEZONE}") zone: String
    ): AttendanceService {
        val zoneId = ZoneId.of(zone)
        val meta: (String) -> CalendarEventMeta = { id ->
            events.findById(id).map {
                CalendarEventMeta(
                    title = it.details.title.display(),
                    startDate = it.details.startTime.atZone(zoneId).toLocalDate(),
                    location = it.details.location
                )
            }.orElse(CalendarEventMeta())
        }
        return AttendanceService(kit, access, store, titles(events), Clock.systemUTC(), meta, zoneId)
    }

    @Bean
    fun publicationService(kit: PlanKit, access: PlanAccess, store: PlanStore, events: EventRepository) =
        PublicationService(kit, access, store, titles(events))
}

@Configuration(proxyBeanMethods = false)
class SwapConfiguration {
    // Other features may define their own SwapObserver to react to swaps, for example to notify people.
    @Bean
    @ConditionalOnMissingBean(SwapObserver::class)
    fun swapObserver() = SwapObserver { _, _ -> }

    @Bean
    fun swapService(kit: PlanKit, access: PlanAccess, observer: SwapObserver) = SwapService(kit, access, observer)
}
