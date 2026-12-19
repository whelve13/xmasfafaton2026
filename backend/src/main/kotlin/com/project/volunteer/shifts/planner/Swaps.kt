package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.intake.IntakeError
import java.time.Clock

enum class SwapStatus { OPEN, CLAIMED, DONE, CANCELLED }

// One offer to hand a seat over. History stays in the plan state, so every change is traceable.
data class Swap(
    val id: String, val shiftId: String, val offeredBy: String, val status: SwapStatus = SwapStatus.OPEN,
    val claimedBy: String? = null, val takenBy: String? = null, val createdAt: Long = 0,
    val resolvedAt: Long? = null, val resolvedBy: String? = null
)

data class SwapRequest(val shiftId: String? = null, val personId: String? = null)

data class SwapSettings(val requireApproval: Boolean? = null)

// Volunteers get first names only. The id fields are filled for organizers and coordinators.
data class SwapView(
    val id: String, val status: SwapStatus, val shift: Shift, val offeredBy: String, val claimedBy: String?,
    val takenBy: String?, val mine: Boolean, val canTake: Boolean, val createdAt: Long,
    val offeredById: String? = null, val claimedById: String? = null
)

data class SwapList(val requireApproval: Boolean, val swaps: List<SwapView>)

// Hook for notifications: called after a swap was saved. Must not throw into the request.
fun interface SwapObserver {
    fun changed(event: String, swap: Swap)
}

// Who is asking: an operator (scope) and/or a linked participant. Anyone else gets a 403.
private class Caller(val operator: Operator?, val person: String?)

private const val MAX_HISTORY = 500
private const val SHOWN_RESOLVED = 50

private val ACTIVE = setOf(SwapStatus.OPEN, SwapStatus.CLAIMED)

internal fun isLive(plan: Plan, s: Swap) = s.status in ACTIVE &&
    plan.seats(s.shiftId).any { it.personId == s.offeredBy && !plan.recorded(it) }

private fun withoutSeat(plan: Plan, s: Swap) =
    plan.assignments.filterNot { it.shiftId == s.shiftId && it.personId == s.offeredBy }

private fun isReplacementOnShift(plan: Plan, shiftId: String, personId: String) =
    plan.replacements.any { it.shiftId == shiftId && it.replacementPersonId == personId }

// Counts ABSENT original seats already covered by an active (non-absent) replacement.
// Uncovered absences are never discounted so swaps cannot grow a shift past max.
private fun coveredAbsent(plan: Plan, shiftId: String, list: List<Assignment>): Int {
    val covered = plan.replacements.filter {
        it.shiftId == shiftId &&
            list.none { a -> a.shiftId == shiftId && a.personId == it.replacementPersonId } &&
            (it.attendance ?: plan.mark(shiftId, it.replacementPersonId))?.status != Status.ABSENT
    }.map { it.replacedPersonId }.toSet()
    return list.count {
        it.shiftId == shiftId &&
            it.personId in covered &&
            plan.mark(shiftId, it.personId)?.status == Status.ABSENT
    }
}

private fun isTakeable(plan: Plan, s: Swap, me: String?): Boolean {
    val open = s.status == SwapStatus.OPEN && isLive(plan, s)
    if (me == null || !open) return false
    val rest = withoutSeat(plan, s)
    return me != s.offeredBy && !isReplacementOnShift(plan, s.shiftId, me) &&
        plan.refusalFor(rest, s.shiftId, me, coveredAbsent(plan, s.shiftId, rest)) == null
}

private fun checkTaker(plan: Plan, swap: Swap, taker: String) {
    if (taker == swap.offeredBy) conflict("OWN_OFFER", "The seat is already theirs.")
    if (isReplacementOnShift(plan, swap.shiftId, taker)) {
        val name = plan.people[taker]?.displayName ?: "This volunteer"
        conflict("ALREADY_ASSIGNED", "$name already has ${swap.shiftId}.")
    }
    val rest = withoutSeat(plan, swap)
    plan.refusalFor(rest, swap.shiftId, taker, coveredAbsent(plan, swap.shiftId, rest))
        ?.let { conflict(it.code, it.message) }
}

private fun replaceSwap(plan: Plan, next: Swap) =
    plan.state.copy(swaps = plan.state.swaps.map { if (it.id == next.id) next else it })

private fun swapView(plan: Plan, s: Swap, who: Caller): SwapView {
    val name = { id: String? -> id?.let { plan.labels[it] } }
    val ops = who.operator != null
    return SwapView(s.id, s.status, plan.shifts.getValue(s.shiftId), name(s.offeredBy) ?: "Volunteer",
        name(s.claimedBy), name(s.takenBy), s.offeredBy == who.person, isTakeable(plan, s, who.person),
        s.createdAt, if (ops) s.offeredBy else null, if (ops) s.claimedBy else null)
}

// One step: the seat changes hands, so the shift keeps its head count and its minimum stays met.
private fun handOver(plan: Plan, swap: Swap, taker: String, actor: String, now: Long): Change<Swap> {
    val done = swap.copy(status = SwapStatus.DONE, claimedBy = taker, takenBy = taker,
        resolvedAt = now, resolvedBy = actor)
    val seats = withoutSeat(plan, swap) + Assignment(swap.shiftId, taker, Source.MANUAL)
    return Change(replaceSwap(plan, done).copy(assignments = seats), done)
}

private fun protectedSeat(): Nothing = throw IntakeError(
    "ATTENDANCE_RECORDED", "Attendance is already recorded for this seat.", HTTP_CONFLICT
)

// Quick swaps. A linked volunteer offers a seat of theirs. Another eligible volunteer takes it, or,
// when the organizer asks for approval, claims it and a coordinator approves. Every change goes through
// the same checks as manual assignments (availability, overlap, maximum) at the moment it is saved.
class SwapService(
    private val kit: PlanKit, private val access: PlanAccess, private val observer: SwapObserver,
    private val clock: Clock = Clock.systemUTC()
) {
    private fun personOf(plan: Plan, actor: String) =
        plan.state.links.firstOrNull { it.userId == actor }?.personId?.takeIf { it in plan.people }

    // Who is asking: an operator (scope) and/or a linked participant. Anyone else gets a 403.

    private fun caller(event: String, actor: String, plan: Plan): Caller {
        val operator = if (access.roleOf(event, actor) in setOf(Role.ORGANIZER, Role.COORDINATOR)) {
            access.operator(event, actor)
        } else {
            null
        }
        val person = personOf(plan, actor)
        if (operator == null && person == null) forbidden()
        return Caller(operator, person)
    }

    fun list(event: String, actor: String): SwapList {
        val plan = kit.load(event)
        val who = caller(event, actor, plan)
        val known = plan.state.swaps.filter { it.shiftId in plan.shifts && it.offeredBy in plan.people }
        val visible = known.filter { s ->
            val scoped = who.operator?.covers(s.shiftId) == true
            val involved = who.person != null && who.person in setOf(s.offeredBy, s.claimedBy, s.takenBy)
            val active = isLive(plan, s)
            val me = who.person != null
            when {
                s.status in ACTIVE -> active && (scoped || involved || (s.status == SwapStatus.OPEN && me))
                else -> scoped || involved
            }
        }
        val open = visible.filter { it.status in setOf(SwapStatus.OPEN, SwapStatus.CLAIMED) }
        val done = visible.filterNot { it in open }.sortedByDescending { it.resolvedAt ?: it.createdAt }
            .take(SHOWN_RESOLVED)
        val ordered = (open.sortedBy { it.createdAt } + done)
        return SwapList(plan.state.swapApproval, ordered.map { swapView(plan, it, who) })
    }

    fun settings(event: String, actor: String, request: SwapSettings): SwapList {
        access.organizer(event, actor)
        val on = request.requireApproval
            ?: throw IntakeError("INVALID_INPUT", "Missing requireApproval.", HTTP_BAD_REQUEST)
        kit.update(event) { plan -> Change(plan.state.copy(swapApproval = on), Unit) }
        return list(event, actor)
    }

    fun offer(event: String, actor: String, request: SwapRequest): SwapView {
        val shiftId = required(request.shiftId, "shiftId")
        val saved = kit.update(event) { plan ->
            val who = caller(event, actor, plan)
            val owner = if (request.personId.isNullOrBlank()) who.person else request.personId.trim()
            // Only a coordinator in scope (or the organizer) may offer for someone else.
            if (owner != who.person && who.operator?.covers(shiftId) != true) forbidden()
            val person = owner?.takeIf { it in plan.people } ?: throw IntakeError(
                "NOT_LINKED", "Your account is not linked to a participant of this event.", HTTP_FORBIDDEN
            )
            val seat = plan.seats(shiftId).firstOrNull { it.personId == person } ?: notFound("assignment")
            if (plan.recorded(seat)) protectedSeat()
            if (plan.state.swaps.any { it.shiftId == shiftId && it.offeredBy == person && isLive(plan, it) }) {
                conflict("ALREADY_OFFERED", "This seat is already offered.")
            }
            val swap = Swap("w${plan.state.swaps.size + 1}", shiftId, person, createdAt = clock.millis())
            Change(plan.state.copy(swaps = (plan.state.swaps + swap).takeLast(MAX_HISTORY)), swap)
        }
        return finish(event, actor, saved)
    }

    fun cancel(event: String, actor: String, id: String): SwapView {
        val saved = kit.update(event) { plan ->
            val who = caller(event, actor, plan)
            val swap = openSwap(plan, id)
            val allowed = who.person == swap.offeredBy || who.operator?.covers(swap.shiftId) == true
            if (!allowed) forbidden()
            val next = swap.copy(status = SwapStatus.CANCELLED, resolvedAt = clock.millis(), resolvedBy = actor)
            Change(replaceSwap(plan, next), next)
        }
        return finish(event, actor, saved)
    }

    // A linked, eligible participant takes an open offer. With approval on, the offer is claimed instead.
    fun take(event: String, actor: String, id: String): SwapView {
        val saved = kit.update(event) { plan ->
            val who = caller(event, actor, plan)
            val me = who.person ?: throw IntakeError(
                "NOT_LINKED", "Your account is not linked to a participant of this event.", HTTP_FORBIDDEN
            )
            val swap = openSwap(plan, id)
            if (swap.status != SwapStatus.OPEN) conflict("ALREADY_CLAIMED", "Someone already claimed this seat.")
            if (swap.offeredBy == me) conflict("OWN_OFFER", "You offered this seat yourself.")
            checkTaker(plan, swap, me)
            if (plan.state.swapApproval) {
                val next = swap.copy(status = SwapStatus.CLAIMED, claimedBy = me)
                Change(replaceSwap(plan, next), next)
            } else {
                handOver(plan, swap, me, actor, clock.millis())
            }
        }
        return finish(event, actor, saved)
    }

    // A coordinator in scope (or the organizer) approves the claim, or picks an eligible person.
    fun approve(event: String, actor: String, id: String, request: SwapRequest): SwapView {
        val saved = kit.update(event) { plan ->
            val swap = openSwap(plan, id)
            if (!access.operator(event, actor).covers(swap.shiftId)) forbidden()
            val taker = request.personId?.trim()?.takeIf { it.isNotEmpty() } ?: swap.claimedBy ?: throw IntakeError(
                "INVALID_INPUT", "Choose who takes the shift.", HTTP_BAD_REQUEST
            )
            if (taker !in plan.people) notFound("person")
            checkTaker(plan, swap, taker)
            handOver(plan, swap, taker, actor, clock.millis())
        }
        return finish(event, actor, saved)
    }

    fun reject(event: String, actor: String, id: String): SwapView {
        val saved = kit.update(event) { plan ->
            val swap = openSwap(plan, id)
            if (!access.operator(event, actor).covers(swap.shiftId)) forbidden()
            val next = swap.copy(status = SwapStatus.OPEN, claimedBy = null)
            Change(replaceSwap(plan, next), next)
        }
        return finish(event, actor, saved)
    }

    private fun openSwap(plan: Plan, id: String): Swap {
        val swap = plan.state.swaps.firstOrNull { it.id == id } ?: notFound("swap")
        if (swap.status !in ACTIVE) {
            conflict("SWAP_CLOSED", "This swap is already closed.")
        }
        if (!isLive(plan, swap)) conflict("OFFER_GONE", "The offered seat no longer exists.")
        return swap
    }

    private fun finish(event: String, actor: String, swap: Swap): SwapView {
        runCatching { observer.changed(event, swap) }
        val plan = kit.load(event)
        return swapView(plan, swap, caller(event, actor, plan))
    }

}
