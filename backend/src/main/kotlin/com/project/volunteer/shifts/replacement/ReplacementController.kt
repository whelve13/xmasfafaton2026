package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.intake.IntakeError
import com.project.volunteer.shifts.planner.HTTP_BAD_REQUEST
import com.project.volunteer.shifts.planner.actorOf
import com.project.volunteer.shifts.planner.problem
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.security.Principal as JavaPrincipal

@RestController
@RequestMapping("/api/v1/events/{eventId}/shifts")
class ReplacementController(private val service: ReplacementService) {
    @GetMapping("/{shiftId}/live-coverage")
    fun liveCoverage(
        @PathVariable eventId: String,
        @PathVariable shiftId: String,
        principal: JavaPrincipal?
    ): ResponseEntity<LiveCoverageView> = ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.liveCoverage(eventId, shiftId, actorOf(principal)))

    @GetMapping("/{shiftId}/replacement-candidates")
    fun replacementCandidates(
        @PathVariable eventId: String,
        @PathVariable shiftId: String,
        @RequestParam(required = false) absentPersonId: String?,
        @RequestParam(required = false) limit: Int?,
        @RequestParam(required = false, defaultValue = "false") all: Boolean,
        principal: JavaPrincipal?
    ): ResponseEntity<ReplacementRecommendationsView> = ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            service.recommendCandidates(
                eventId = eventId,
                shiftId = shiftId,
                actor = actorOf(principal),
                query = RecommendationQuery(absentPersonId, limit, all)
            )
        )

    @PostMapping("/{shiftId}/replacements")
    fun confirmReplacement(
        @PathVariable eventId: String,
        @PathVariable shiftId: String,
        @RequestBody body: ConfirmReplacementBody,
        principal: JavaPrincipal?
    ): ResponseEntity<ReplacementConfirmationView> = ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.confirmReplacement(eventId, shiftId, actorOf(principal), body))

    @ExceptionHandler(IntakeError::class)
    fun failure(error: IntakeError) = problem(error)

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = problem(IntakeError("INVALID_INPUT", "Corpul cererii nu a putut fi citit.", HTTP_BAD_REQUEST))
}
