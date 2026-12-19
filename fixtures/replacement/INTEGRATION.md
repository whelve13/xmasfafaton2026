# Integration Requirements (Post `fix/planner-intake-revision`)

This module intentionally avoids modifying shared planner, intake, contract, or frontend files while Claude's `fix/planner-intake-revision` branch is in progress.

## Files Affected When Integrating Persistence & Write Endpoint

1. **`backend/src/main/kotlin/com/project/volunteer/shifts/planner/Model.kt`**
   - Add `val replacements: List<ReplacementRecord> = emptyList()` to `PlanState` (or a dedicated planner-owned relief assignment record referencing `replacedPersonId`).
   - Add `intakeRevision` alignment if Claude's concurrency fix records it on `PlanState` / `PlanDocument`.

2. **`backend/src/main/kotlin/com/project/volunteer/shifts/planner/Stores.kt`**
   - Add `val replacements: List<ReplacementRecord> = emptyList()` to `PlanDocument` (`@Document("shiftEvents")`).
   - Update `MongoPlanStore.save(...)` to persist `replacements` in the same conditional `updateFirst` guarded by `planVersion` (and `intakeRevision` once added by Claude), preventing duplicate active replacements for the same `(shiftId, replacedPersonId)` vacancy under concurrent requests.
   - Bind a real `ReplacementRepository` (and `ReplacementReader`) bean reading/writing that section so `EmptyReplacementReader` is automatically replaced via `@ConditionalOnMissingBean`.

3. **`backend/src/main/kotlin/com/project/volunteer/shifts/planner/Plan.kt`**
   - Include active replacements in `Plan.held(personId)` so manual planner moves/assignments cannot double-book a volunteer already acting as an active replacement on an overlapping shift.

4. **`backend/src/main/kotlin/com/project/volunteer/shifts/planner/Attendance.kt` & `Hours.kt`**
   - Support marking check-in (`PRESENT`, `LATE`, `ABSENT`) for a replacement person on `ReplacementRecord.attendance` without erasing the original `ABSENT` mark on `replacedPersonId`.
   - Call `validateAbsenceCorrection(...)` from `LiveCoverage.kt` when changing an `ABSENT` mark back to `PRESENT` or `LATE` if an active replacement exists for that vacancy (prevents silent over-capacity staffing).
   - Reuse `computeShiftReplacementHours(...)` (or extend `hoursView` / `PublicSchedule`) so total worked minutes count checked-in replacements and keep absent/awaiting-check-in rows at `0`.

5. **`backend/src/main/kotlin/com/project/volunteer/shifts/planner/Roster.kt`**
   - Include confirmed replacement rows (marked as replacement, safe label only, awaiting check-in until marked) in the coordinator shift roster so coordinators can check them in from a phone.

6. **`backend/src/main/kotlin/com/project/volunteer/shifts/replacement/ReplacementController.kt`**
   - Add `POST /api/v1/events/{eventId}/shifts/{shiftId}/replacements` delegating to `ReplacementService.confirmReplacement(...)` once the shared `ReplacementRepository` bean is wired.

7. **Cross-check with `fix/planner-intake-revision`**
   - Re-verify `verifyVersions(...)` field names in `ReplacementService.kt` match Claude's final `PlanState` revision/version contract before merging.
   - Ensure `MongoPlanStore` and `MongoIntakeStore` continue to share one optimistic-concurrency guard on `shiftEvents`.
