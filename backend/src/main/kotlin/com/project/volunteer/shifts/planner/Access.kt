package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeStore

internal const val HTTP_FORBIDDEN = 403
private const val MAX_EMAIL = 320
private const val MAX_SCOPE = 500

// Scope must be explicit: either a non-empty shiftIds list, or allShifts = true with no shiftIds.
// An empty or missing scope is refused, so a forgotten field can never open the whole event.
data class CoordinatorRequest(
    val email: String? = null, val shiftIds: List<String>? = null, val allShifts: Boolean? = null
)

data class LinkRequest(val email: String? = null)

data class CoordinatorView(
    val userId: String, val name: String?, val allShifts: Boolean, val shiftIds: List<String>
)

data class LinkView(val personId: String, val name: String, val userId: String, val account: String?)

data class AccessView(val coordinators: List<CoordinatorView>, val links: List<LinkView>)

private fun requestedScope(request: CoordinatorRequest): List<String> {
    val scope = request.shiftIds.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    val (code, message) = when {
        request.allShifts == true && scope.isNotEmpty() ->
            "INVALID_SCOPE" to "Send either allShifts or a list of shiftIds, not both."
        request.allShifts != true && scope.isEmpty() ->
            "SCOPE_REQUIRED" to "Choose the shifts this coordinator may open, or set allShifts to true."
        scope.size > MAX_SCOPE -> "INVALID_INPUT" to "Too many shifts."
        else -> return scope
    }
    throw IntakeError(code, message, HTTP_BAD_REQUEST)
}

// scope null means every shift of the event.
class Operator(val role: Role, val scope: Set<String>?) {
    fun covers(shiftId: String) = scope == null || shiftId in scope
}

internal fun forbidden(): Nothing = throw IntakeError(
    "FORBIDDEN", "You do not have access to this event's plan.", HTTP_FORBIDDEN
)

// Event-level roles. The organizer is the event owner, a coordinator is granted by the organizer
// for this event only, and a volunteer is a participant the organizer linked to their account.
// Nothing here trusts an id the caller supplies without checking it against the event.
class PlanAccess(
    private val intake: IntakeStore, private val store: PlanStore,
    private val accounts: Accounts, private val kit: PlanKit
) {
    fun organizer(event: String, actor: String) = intake.requireOrganizer(event, actor)

    private fun isOrganizer(event: String, actor: String) = try {
        intake.requireOrganizer(event, actor)
        true
    } catch (e: IntakeError) {
        if (e.status != HTTP_FORBIDDEN) throw e
        false
    }

    fun roleOf(event: String, actor: String): Role {
        val state = store.read(event)
        return when {
            isOrganizer(event, actor) -> Role.ORGANIZER
            state.coordinators.any { it.userId == actor } -> Role.COORDINATOR
            state.links.any { it.userId == actor } -> Role.VOLUNTEER
            else -> Role.NONE
        }
    }

    // Organizer or coordinator. Everyone else gets the same 403, so existence is not revealed.
    fun operator(event: String, actor: String): Operator {
        val role = roleOf(event, actor)
        return when (role) {
            Role.ORGANIZER -> Operator(role, null)
            Role.COORDINATOR -> Operator(role, scopeOf(store.read(event), actor))
            else -> forbidden()
        }
    }

    private fun scopeOf(state: PlanState, actor: String): Set<String>? {
        val own = state.coordinators.filter { it.userId == actor }
        return if (own.any { it.shiftIds.isEmpty() }) null else own.flatMap { it.shiftIds }.toSet()
    }

    fun view(event: String, actor: String): AccessView {
        organizer(event, actor)
        val plan = kit.load(event)
        val coordinators = plan.state.coordinators.map {
            CoordinatorView(it.userId, accounts.byId(it.userId)?.name, it.shiftIds.isEmpty(), it.shiftIds)
        }
        val names = plan.snapshot.people().associate { it.personId to it.displayName }
        val links = plan.state.links.filter { it.personId in names }.map {
            LinkView(it.personId, names.getValue(it.personId), it.userId, accounts.byId(it.userId)?.name)
        }
        return AccessView(coordinators.sortedBy { it.userId }, links.sortedBy { it.personId })
    }

    private fun resolve(email: String?): Account {
        val clean = email.orEmpty().trim().lowercase()
        if (clean.isEmpty() || clean.length > MAX_EMAIL) {
            throw IntakeError("INVALID_INPUT", "Send the account email.", HTTP_BAD_REQUEST)
        }
        return accounts.byEmail(clean) ?: throw IntakeError(
            "NO_ACCOUNT", "No active account has that email.", HTTP_NOT_FOUND
        )
    }

    fun grant(event: String, actor: String, request: CoordinatorRequest): CoordinatorView {
        organizer(event, actor)
        val account = resolve(request.email)
        val scope = requestedScope(request)
        val all = request.allShifts == true
        kit.update(event) { plan ->
            if (!plan.shifts.keys.containsAll(scope)) notFound("shift")
            val rest = plan.state.coordinators.filter { it.userId != account.id }
            Change(plan.state.copy(coordinators = rest + Coordinator(account.id, scope)), Unit)
        }
        return CoordinatorView(account.id, account.name, all, scope)
    }

    fun revoke(event: String, actor: String, userId: String) {
        organizer(event, actor)
        kit.update(event) { plan ->
            Change(plan.state.copy(coordinators = plan.state.coordinators.filter { it.userId != userId }), Unit)
        }
    }

    fun link(event: String, actor: String, personId: String, request: LinkRequest): LinkView {
        organizer(event, actor)
        val account = resolve(request.email)
        val name = kit.update(event) { plan ->
            val person = plan.snapshot.people().firstOrNull { it.personId == personId } ?: notFound("person")
            val taken = plan.state.links.firstOrNull { it.userId == account.id && it.personId != personId }
            if (taken != null) conflict("ACCOUNT_LINKED", "That account is already linked to another participant.")
            val rest = plan.state.links.filter { it.personId != personId }
            Change(plan.state.copy(links = rest + AccountLink(personId, account.id)), person.displayName)
        }
        return LinkView(personId, name, account.id, account.name)
    }

    fun unlink(event: String, actor: String, personId: String) {
        organizer(event, actor)
        kit.update(event) { plan ->
            Change(plan.state.copy(links = plan.state.links.filter { it.personId != personId }), Unit)
        }
    }
}
