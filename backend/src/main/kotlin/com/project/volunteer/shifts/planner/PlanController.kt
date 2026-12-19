package com.project.volunteer.shifts.planner

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.shifts.intake.IntakeError
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.security.Principal as JavaPrincipal

internal fun actorOf(principal: JavaPrincipal?): String = (principal as? Principal)?.userId
    ?: throw IntakeError("LOGIN", "Sign in first.", HTTP_UNAUTHORIZED)

private const val HTTP_UNAUTHORIZED = 401

private fun <T : Any> fresh(body: T): ResponseEntity<T> =
    ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body)

internal fun problem(error: IntakeError) = ResponseEntity.status(error.status).body(
    buildMap<String, Any> {
        put("code", error.code)
        put("message", error.message)
    }
)

// Planning and access, organizer only.
@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class PlanController(private val plans: PlanService, private val shifts: ShiftService) {
    @GetMapping("/plan")
    fun plan(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(plans.view(eventId, actorOf(principal)))

    @PostMapping("/plan/generate")
    fun generate(
        @PathVariable eventId: String, @RequestBody(required = false) request: GenerateRequest?,
        principal: JavaPrincipal?
    ) = fresh(plans.generate(eventId, actorOf(principal), request ?: GenerateRequest()))

    // Read-only: minimum staffing against optional seats filled, from one plan version.
    @PostMapping("/plan/compare")
    fun compare(
        @PathVariable eventId: String, @RequestBody(required = false) request: GenerateRequest?,
        principal: JavaPrincipal?
    ) = fresh(plans.compare(eventId, actorOf(principal), request ?: GenerateRequest()))

    @PostMapping("/plan/assignments")
    fun assign(@PathVariable eventId: String, @RequestBody request: SeatRequest, principal: JavaPrincipal?) =
        fresh(plans.assign(eventId, actorOf(principal), request))

    @DeleteMapping("/plan/assignments/{shiftId}/{personId}")
    fun unassign(
        @PathVariable eventId: String, @PathVariable shiftId: String, @PathVariable personId: String,
        @RequestParam(required = false) expectedVersion: Long?, principal: JavaPrincipal?
    ) = fresh(plans.unassign(eventId, actorOf(principal), shiftId, personId, expectedVersion))

    @PostMapping("/plan/assignments/move")
    fun move(@PathVariable eventId: String, @RequestBody request: MoveRequest, principal: JavaPrincipal?) =
        fresh(plans.move(eventId, actorOf(principal), request))

    @PutMapping("/shift/{shiftId}")
    fun saveShift(
        @PathVariable eventId: String, @PathVariable shiftId: String, @RequestBody request: ShiftRequest,
        principal: JavaPrincipal?
    ) = fresh(shifts.save(eventId, actorOf(principal), shiftId, request))

    @DeleteMapping("/shift/{shiftId}")
    fun removeShift(
        @PathVariable eventId: String, @PathVariable shiftId: String,
        @RequestParam(required = false) confirm: Boolean?, principal: JavaPrincipal?
    ) = fresh(shifts.remove(eventId, actorOf(principal), shiftId, confirm))

    // Organizers get contacts and age. Coordinators get ids and first names.
    @GetMapping("/people")
    fun people(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(plans.people(eventId, actorOf(principal)))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}

// Who may do what in this event: coordinators and the account links of participants. Organizer only.
@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class AccessController(private val access: PlanAccess) {
    @GetMapping("/access")
    fun access(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(access.view(eventId, actorOf(principal)))

    @PutMapping("/coordinators")
    fun grant(@PathVariable eventId: String, @RequestBody request: CoordinatorRequest, principal: JavaPrincipal?) =
        fresh(access.grant(eventId, actorOf(principal), request))

    @DeleteMapping("/coordinators/{userId}")
    fun revoke(@PathVariable eventId: String, @PathVariable userId: String, principal: JavaPrincipal?) =
        fresh(access.revoke(eventId, actorOf(principal), userId).let { mapOf("revoked" to true) })

    @PutMapping("/people/{personId}/account")
    fun link(
        @PathVariable eventId: String, @PathVariable personId: String, @RequestBody request: LinkRequest,
        principal: JavaPrincipal?
    ) = fresh(access.link(eventId, actorOf(principal), personId, request))

    @DeleteMapping("/people/{personId}/account")
    fun unlink(@PathVariable eventId: String, @PathVariable personId: String, principal: JavaPrincipal?) =
        fresh(access.unlink(eventId, actorOf(principal), personId).let { mapOf("unlinked" to true) })

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}

// Check-in, hours and publishing. Coordinators may use the roster and attendance endpoints.
@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class AttendanceController(private val attendance: AttendanceService, private val publication: PublicationService) {
    // The caller's own role and allowed actions in this event. 403 for anyone without a role here.
    @GetMapping("/access/me")
    fun capabilities(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(attendance.capabilities(eventId, actorOf(principal)))

    @GetMapping("/roster")
    fun shifts(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(attendance.roster(eventId, actorOf(principal)))

    @GetMapping("/roster/{shiftId}")
    fun roster(@PathVariable eventId: String, @PathVariable shiftId: String, principal: JavaPrincipal?) =
        fresh(attendance.shiftRoster(eventId, actorOf(principal), shiftId))

    @PostMapping("/attendance")
    fun mark(@PathVariable eventId: String, @RequestBody request: MarkRequest, principal: JavaPrincipal?) =
        fresh(attendance.mark(eventId, actorOf(principal), request))

    @GetMapping("/hours")
    fun hours(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(attendance.hours(eventId, actorOf(principal)))

    @GetMapping("/publication")
    fun state(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(publication.state(eventId, actorOf(principal)))

    @PostMapping("/publication")
    fun publish(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(publication.publish(eventId, actorOf(principal)))

    @DeleteMapping("/publication")
    fun withdraw(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(publication.withdraw(eventId, actorOf(principal)))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}

// Absences, QR check-in and export.
@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class ExtrasController(private val extras: ShiftExtras) {
    @GetMapping("/roster/{shiftId}/replacements")
    fun replacements(
        @PathVariable eventId: String, @PathVariable shiftId: String,
        @RequestParam(required = false) absentPersonId: String?, principal: JavaPrincipal?
    ) = fresh(extras.replacements(eventId, actorOf(principal), shiftId, absentPersonId))

    @PostMapping("/roster/{shiftId}/cover")
    fun cover(
        @PathVariable eventId: String, @PathVariable shiftId: String, @RequestBody request: CoverRequest,
        principal: JavaPrincipal?
    ) = fresh(
        extras.cover(eventId, actorOf(principal), shiftId, required(request.personId, "personId"),
            request.absentPersonId)
    )

    @PostMapping("/roster/{shiftId}/scan")
    fun scan(
        @PathVariable eventId: String, @PathVariable shiftId: String, @RequestBody request: ScanRequest,
        principal: JavaPrincipal?
    ) = fresh(extras.scan(eventId, actorOf(principal), shiftId, request))

    @GetMapping("/hours.csv", produces = ["text/csv"])
    fun export(@PathVariable eventId: String, principal: JavaPrincipal?) = ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header("Content-Disposition", "attachment; filename=\"hours.csv\"")
        .body(extras.hoursCsv(eventId, actorOf(principal)))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}

// The signed-in user's own view across events.
@RestController
@RequestMapping("/api/v1/shifts")
class MyShiftsController(private val attendance: AttendanceService) {
    @GetMapping("/mine")
    fun mine(principal: JavaPrincipal?) = fresh(attendance.mine(actorOf(principal)))

    @GetMapping("/mine.ics", produces = [ICS_MEDIA_TYPE])
    fun mineCalendar(principal: JavaPrincipal?) =
        icsResponse(attendance.calendar(actorOf(principal)))

    @GetMapping("/mine/{eventId}.ics", produces = [ICS_MEDIA_TYPE])
    fun eventCalendar(@PathVariable eventId: String, principal: JavaPrincipal?) =
        icsResponse(attendance.calendar(actorOf(principal), eventId = eventId))

    @GetMapping("/mine/{eventId}/{shiftId}.ics", produces = [ICS_MEDIA_TYPE])
    fun shiftCalendar(
        @PathVariable eventId: String, @PathVariable shiftId: String, principal: JavaPrincipal?
    ) = icsResponse(attendance.calendar(actorOf(principal), eventId = eventId, shiftId = shiftId))

    @GetMapping("/coordinated")
    fun coordinated(principal: JavaPrincipal?) = fresh(attendance.coordinated(actorOf(principal)))

    private fun icsResponse(file: Pair<String, ByteArray>): ResponseEntity<ByteArray> = ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(ICS_MEDIA_TYPE))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.first).build().toString()
        )
        .header("X-Content-Type-Options", "nosniff")
        .body(file.second)

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)
}

// Anonymous. The link is a random token, and only published data leaves this class.
@RestController
@RequestMapping("/api/v1/public/schedule")
class PublicScheduleController(private val publication: PublicationService) {
    @GetMapping("/{publicId}")
    fun schedule(@PathVariable publicId: String) = fresh(publication.schedule(publicId))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)
}

// Quick swaps: offer a seat, take it, or let a coordinator approve.
@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts/swaps")
class SwapController(private val swaps: SwapService) {
    @GetMapping
    fun list(@PathVariable eventId: String, principal: JavaPrincipal?) =
        fresh(swaps.list(eventId, actorOf(principal)))

    @PostMapping
    fun offer(@PathVariable eventId: String, @RequestBody request: SwapRequest, principal: JavaPrincipal?) =
        fresh(swaps.offer(eventId, actorOf(principal), request))

    @PutMapping("/settings")
    fun settings(@PathVariable eventId: String, @RequestBody request: SwapSettings, principal: JavaPrincipal?) =
        fresh(swaps.settings(eventId, actorOf(principal), request))

    @PostMapping("/{swapId}/take")
    fun take(@PathVariable eventId: String, @PathVariable swapId: String, principal: JavaPrincipal?) =
        fresh(swaps.take(eventId, actorOf(principal), swapId))

    @PostMapping("/{swapId}/approve")
    fun approve(
        @PathVariable eventId: String, @PathVariable swapId: String,
        @RequestBody(required = false) request: SwapRequest?, principal: JavaPrincipal?
    ) = fresh(swaps.approve(eventId, actorOf(principal), swapId, request ?: SwapRequest()))

    @PostMapping("/{swapId}/reject")
    fun reject(@PathVariable eventId: String, @PathVariable swapId: String, principal: JavaPrincipal?) =
        fresh(swaps.reject(eventId, actorOf(principal), swapId))

    @DeleteMapping("/{swapId}")
    fun cancel(@PathVariable eventId: String, @PathVariable swapId: String, principal: JavaPrincipal?) =
        fresh(swaps.cancel(eventId, actorOf(principal), swapId))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "The request body could not be read.", HTTP_BAD_REQUEST))
}
