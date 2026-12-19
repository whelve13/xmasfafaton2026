# Smart Replacement & Live Coverage

Independent bonus module (`com.project.volunteer.shifts.replacement`) that computes live shift coverage separately from planned staffing, recommends eligible conflict-free replacement volunteers when someone is marked `ABSENT`, and validates replacement confirmation without erasing attendance history.

## Eligibility Rules

A volunteer is eligible only when all of the following hold:
- Present in the event's `snapshot.roster()` (imported, valid name/contact/windows, belonging to this event).
- Not manually skipped (`manualSkips`) and not automatically excluded (`skipped`).
- Available for the **entire** target shift (`Person.availableFor`, half-open `[start, end)` intervals).
- Not already assigned to the target shift and not already an active replacement for it.
- Not marked `ABSENT` on the target shift.
- Has no overlapping shift across all existing assignments and active replacements. Back-to-back shifts (e.g. `09:00-12:00` and `12:00-15:00`) are allowed.
- Replacing an absent volunteer is allowed even when `originallyAssigned == shift.max`, as long as `expectedEffectiveStaffing < shift.max`.

## Deterministic Ranking

No randomness, no external AI APIs, no PII signals (never uses age, gender, email, phone, or notes):
1. Matching preferred post (`fold(preferredPost) == fold(shift.post)`).
2. Fewer already assigned working minutes (assignments + active replacements).
3. Fewer existing assigned shifts.
4. Stable `personId` tie-breaker.

Each recommendation returns a safe display label (`safeLabels`), workload numbers, stable `RecommendationReasonCode` values, and Romanian explanations. Defaults to top 3 (`limit=3`); `all=true` returns the full ranked list.

## Live Coverage Formulas

- `originalIds`: distinct assigned volunteers for the shift.
- `activeReplacements`: distinct active replacement volunteers not already in `originalIds` (no double-counting).
- `actualAttendanceCount = presentCount + lateCount` (`PENDING` and replacements awaiting check-in do not count as arrived; `ABSENT` never counts).
- `expectedEffectiveStaffing = (originallyAssigned - originalAbsent) + (confirmedReplacements - replacementAbsent)`.
- `schedulingShortage = max(0, minRequired - originallyAssigned)`.
- `remainingReplacementNeed = max(0, minRequired - expectedEffectiveStaffing)`.
- `absenceInducedShortage = max(0, remainingReplacementNeed - schedulingShortage)`.
- `shortageType`: `NONE`, `SCHEDULING_SHORTAGE`, `ABSENCE_SHORTAGE`, or `COMBINED_SHORTAGE`.
- `plannedCoveragePercent` / `actualCoveragePercent`: `100` when `minRequired == 0`, otherwise rounded `0..100`.
- Published schedules are never rewritten automatically.

Example (`S1`, `min=3, max=3`, originally Ana, Maria, Alex):
- Before replacement (Ana `PRESENT`, Maria `PRESENT`, Alex `ABSENT`): `actualAttendanceCount=2`, `expectedEffectiveStaffing=2`, `remainingReplacementNeed=1`.
- After confirming Elena (awaiting check-in): `actualAttendanceCount=2`, `replacementsAwaitingCheckIn=1`, `expectedEffectiveStaffing=3`, `remainingReplacementNeed=0`.
- After Elena checks in `PRESENT`: `actualAttendanceCount=3`, `replacementsAwaitingCheckIn=0`, `remainingReplacementNeed=0`, `actualCoveragePercent=100`.

## Implemented API Endpoints

| Method & Path | Who | Notes |
|---|---|---|
| `GET /api/v1/events/{eventId}/shifts/{shiftId}/live-coverage` | Organizer, in-scope coordinator | Returns `LiveCoverageView` (`Cache-Control: no-store`). No PII. |
| `GET /api/v1/events/{eventId}/shifts/{shiftId}/replacement-candidates` | Organizer only | Query params: `absentPersonId?`, `limit?` (default 3), `all?` (default false). Returns `ReplacementRecommendationsView` (`Cache-Control: no-store`). No PII. |
| `POST /api/v1/events/{eventId}/shifts/{shiftId}/replacements` | Organizer only | Body: `{ absentPersonId, replacementPersonId, expectedVersion?, expectedIntakeRevision? }`. Idempotent, atomic via `PlanKit.update` (`planVersion` + `revision`). Returns safe DTO (`Cache-Control: no-store`). |

## Limitations & Notes

- Replacements are stored atomically in the shared `shiftEvents` document under `replacements` (missing field defaults to empty list for backwards compatibility).
- Confirmed replacements count in `Roster.kt`, `Views.kt` (`hoursView`), and `Publication.kt` (0 min before check-in; `workedMinutes` after check-in via existing `POST /attendance`).
- `ShiftExtras.hoursCsv` (`da2c754`) was not modified in this branch; check whether CSV export should also include `plan.allAssignments()`.
- Published schedules are never rewritten automatically on absences.
- Full-shift availability only (no partial-shift relief windows).

## 30-Second Live Demo Scenario

1. Open `S1` (`Înregistrare`, Saturday `09:00-12:00`, min 3 / max 3) with Ana (`PRESENT`), Maria (`PRESENT`), and Alex (`ABSENT`).
2. Highlight live coverage: `2/3` arrived (`67%`), `1` absence-induced shortage, Alex preserved as `ABSENT`.
3. Click **Găsește înlocuitor** -> show top 3 ranked candidates (Elena #1 preferred post + 0 h, Radu #2 preferred post + 3 h back-to-back, Dan #3 0 h other post); Nina (partial), Victor (overlap), and Paul (skipped) are excluded automatically.
4. Confirm Elena (after persistence integration) -> `actualAttendanceCount=2`, `replacementsAwaitingCheckIn=1`, `remainingReplacementNeed=0`.
5. Check Elena in -> `actualAttendanceCount=3` (`100%`), Alex remains `ABSENT` with `0` min.
