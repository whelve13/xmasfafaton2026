package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.intake.IntakeStore
import java.time.Clock

internal const val HTTP_FORBIDDEN = 403
private const val MAX_EMAIL = 320
private const val MAX_ID = 200
private const val MAX_SCOPE = 500

// Who becomes coordinator: either userId (picked from the event's enrolled volunteers) or the email of
// the account. Both paths run the same eligibility checks.
// Scope must be explicit: either a non-empty shiftIds list, or allShifts = true with no shiftIds.
// An empty or missing scope is refused, so a forgotten field can never open the whole event.
data class CoordinatorRequest(
    val email: String? = null, val shiftIds: List<String>? = null, val allShifts: Boolean? = null,
    val userId: String? = null
)

data class LinkRequest(val email: String? = null)

// Why a saved grant does not work right now. ACTIVE is the only state that gives access.
enum class GrantState { ACTIVE, NOT_ENROLLED, ACCOUNT_NOT_ACTIVE, REGRANT_REQUIRED }

// Organizer only. state says whether the grant gives access right now, and why not.
data class CoordinatorView(
    val userId: String, val name: String?, val allShifts: Boolean, val shiftIds: List<String>,
    val state: GrantState = GrantState.ACTIVE, val active: Boolean = state == GrantState.ACTIVE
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

private fun refused(code: String, message: String): Nothing = throw IntakeError(code, message, HTTP_CONFLICT)

private class Grantee(val account: Account, val enrollmentId: String)

// Event-level roles. The organizer is the event owner, a coordinator is an enrolled volunteer the
// organizer granted rights for this event only, and a volunteer is a participant the organizer linked
// to their account. Nothing here trusts an id the caller supplies without checking it against the event.
// A coordinator grant is checked against the current account and enrollment on every request, so
// withdrawing, a disabled account or a revoke takes effect on the next call, without a new token.
// Grant management and the per-request role checks belong together, so the access rules stay in one place.
@Suppress("TooManyFunctions")
class PlanAccess(
    private val intake: IntakeStore, private val store: PlanStore,
    private val accounts: Accounts, private val kit: PlanKit,
    private val memberships: Memberships, private val clock: Clock = Clock.systemUTC()
) {
    fun organizer(event: String, actor: String) = intake.requireOrganizer(event, actor)

    private fun isOrganizer(event: String, actor: String) = try {
        intake.requireOrganizer(event, actor)
        true
    } catch (e: IntakeError) {
        if (e.status != HTTP_FORBIDDEN) throw e
        false
    }

    // Whether this saved grant gives access now. Re-enrolling creates a new enrollment, so a grant made
    // for the old one stays inactive until the organizer grants it again.
    fun stateOf(event: String, grant: Coordinator): GrantState {
        val current = memberships.activeEnrollment(event, grant.userId)
        val account = accounts.byId(grant.userId)
        return when {
            account == null || !account.volunteer -> GrantState.ACCOUNT_NOT_ACTIVE
            current == null -> GrantState.NOT_ENROLLED
            grant.enrollmentId == current -> GrantState.ACTIVE
            else -> GrantState.REGRANT_REQUIRED
        }
    }

    private fun activeGrant(event: String, state: PlanState, actor: String): Coordinator? =
        state.coordinators.filter { it.userId == actor }.firstOrNull { stateOf(event, it) == GrantState.ACTIVE }

    // The caller's working grant for this event, if any. Used by the coordinator dashboard.
    fun grantOf(event: String, actor: String): Coordinator? = activeGrant(event, store.read(event), actor)

    fun roleOf(event: String, actor: String): Role = roleIn(event, store.read(event), actor)

    private fun roleIn(event: String, state: PlanState, actor: String): Role = when {
        isOrganizer(event, actor) -> Role.ORGANIZER
        activeGrant(event, state, actor) != null -> Role.COORDINATOR
        state.links.any { it.userId == actor } -> Role.VOLUNTEER
        else -> Role.NONE
    }

    // Organizer or coordinator. Everyone else gets the same 403, so existence is not revealed.
    fun operator(event: String, actor: String): Operator = operatorFor(event, store.read(event), actor)

    // The same check against the plan a write is about to change, so a retry after a conflict sees a
    // revoke or a lost enrollment that happened in between.
    internal fun operatorIn(plan: Plan, actor: String): Operator = operatorFor(plan.event, plan.state, actor)

    private fun operatorFor(event: String, state: PlanState, actor: String): Operator {
        if (isOrganizer(event, actor)) return Operator(Role.ORGANIZER, null)
        val grant = activeGrant(event, state, actor) ?: forbidden()
        return Operator(Role.COORDINATOR, if (grant.allShifts) null else grant.shiftIds.toSet())
    }

    fun view(event: String, actor: String): AccessView {
        organizer(event, actor)
        val plan = kit.load(event)
        val coordinators = plan.state.coordinators.map {
            CoordinatorView(it.userId, accounts.byId(it.userId)?.name, it.allShifts,
                if (it.allShifts) emptyList() else it.shiftIds, stateOf(event, it))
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

    private fun notEnrolled(): Nothing = refused(
        "NOT_ENROLLED", "Only volunteers enrolled in this event with their own account can become coordinators."
    )

    private fun selfGrant(): Nothing =
        refused("SELF_GRANT", "You organize this event, so you already manage every shift.")

    // Same rules for both ways of naming the person. The enrollment is checked before the account
    // state, so an unknown id answers like any account that is not enrolled here.
    private fun candidate(event: String, actor: String, request: CoordinatorRequest): Grantee {
        val byId = request.userId?.trim()?.takeIf { it.isNotEmpty() }
        val byEmail = request.email?.trim()?.takeIf { it.isNotEmpty() }
        if (byId != null && byEmail != null) {
            throw IntakeError("INVALID_INPUT", "Send either userId or email, not both.", HTTP_BAD_REQUEST)
        }
        if (byId != null && byId.length > MAX_ID) {
            throw IntakeError("INVALID_INPUT", "That account id is not valid.", HTTP_BAD_REQUEST)
        }
        val account = if (byId != null) {
            if (byId == actor) selfGrant()
            if (memberships.activeEnrollment(event, byId) == null) notEnrolled()
            accounts.byId(byId) ?: refused("ACCOUNT_NOT_ACTIVE", "This volunteer's account is not active.")
        } else {
            resolve(byEmail)
        }
        if (account.id == actor) selfGrant()
        if (!account.volunteer) {
            refused(
                "NOT_VOLUNTEER",
                "Only active volunteer accounts enrolled in this event can become coordinators."
            )
        }
        val enrollment = memberships.activeEnrollment(event, account.id) ?: notEnrolled()
        return Grantee(account, enrollment)
    }

    // Grants or changes a coordinator's scope. Repeating it replaces the earlier grant, never adds one.
    fun grant(event: String, actor: String, request: CoordinatorRequest): CoordinatorView {
        organizer(event, actor)
        val scope = requestedScope(request)
        val all = request.allShifts == true
        val chosen = candidate(event, actor, request)
        val userId = chosen.account.id
        kit.update(event) { plan ->
            // Checked again for every attempt, so a retry cannot save a grant that is no longer allowed.
            organizer(event, actor)
            if (memberships.activeEnrollment(event, userId) != chosen.enrollmentId) notEnrolled()
            if (!plan.shifts.keys.containsAll(scope)) notFound("shift")
            val rest = plan.state.coordinators.filter { it.userId != userId }
            val same = plan.state.coordinators.singleOrNull {
                it.userId == userId && it.allShifts == all && it.shiftIds == scope &&
                    it.enrollmentId == chosen.enrollmentId
            }
            val next = same ?: Coordinator(userId, scope, all, chosen.enrollmentId, clock.millis())
            Change(plan.state.copy(coordinators = rest + next), Unit)
        }
        return CoordinatorView(userId, chosen.account.name, all, scope)
    }

    fun revoke(event: String, actor: String, userId: String) {
        organizer(event, actor)
        kit.update(event) { plan ->
            organizer(event, actor)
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
