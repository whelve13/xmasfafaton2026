# Shift planner API (backend)

Builds on the intake import (`fixtures/intake/README.md`). Everything is REST and JSON. Errors are `{ "code", "message" }` with stable codes. Plan state is stored in the same `shiftEvents` document under `assignments`, `attendance`, `coordinators`, `links`, `publication` and `planVersion`. The intake revision, people and shifts are never written here. In the local profile the plan lives in memory, like the intake store.

## Roles per event

- **Organizer** is the event owner with an active NGO, moderator or admin account. Plans, imports, sees contacts and age, grants access, publishes. Admins and moderators have no automatic access to another owner’s plan.
- **Coordinator** is granted by the organizer for one event, optionally for chosen shifts only. Reads the roster (first names) and records attendance. Never receives contact, age or source rows. It is not a Keycloak role: any active volunteer account enrolled in the event (`ENROLLED`, `CONFIRMED` or `COMPLETED`) can be granted, and stays a volunteer with its own shifts and QR code. The grant is tied to that enrollment and is checked on every request and again inside every write: when the person leaves the event, the account is disabled or deleted, or the grant is revoked, access ends at once. Enrolling again does not bring it back (`REGRANT_REQUIRED`). Deleting a shift removes it from every scope and never widens one.
- **Volunteer** is a participant the organizer linked to an account. Reads only their own shifts and minutes.
- **Anonymous** reads the published schedule.

## Endpoints

Base `/api/v1/events/{eventId}/shifts`, all need a login unless noted.

| Who | Call | Purpose |
|---|---|---|
| Organizer | `GET /plan` | Shifts, seats, `missing`, shortage `note`, eligible `candidates`, `summary.uncovered`, `version` |
| Organizer | `POST /plan/compare` `{keepManual?}` | Read-only comparison of `MINIMUM` and `OPTIONAL_FILLED` staffing from one plan `version` and intake `revision`: seats, missing, optional seats filled, unassigned people |
| Organizer | `POST /plan/generate` `{preview?, keepManual?, fillOptional?, expectedVersion?}` | Plan. `preview:true` saves nothing. Manual seats and seats with attendance are kept |
| Organizer | `POST /plan/assignments` `{shiftId, personId}` | Manual assign. 409 `NOT_AVAILABLE`, `OVERLAP`, `FULL`, `ALREADY_ASSIGNED` |
| Organizer | `DELETE /plan/assignments/{shiftId}/{personId}` | Remove. 409 `ATTENDANCE_RECORDED` if attendance exists |
| Organizer | `POST /plan/assignments/move` `{personId, fromShiftId, toShiftId}` | Atomic move |
| Organizer, coordinator | `GET /people` | Organizer: full records. Coordinator: `{personId, label}` only |
| Organizer | `GET /access`, `PUT /coordinators` `{userId \| email, shiftIds?, allShifts?}` (one of `userId` or `email`; scope is explicit: a non-empty `shiftIds`, or `allShifts: true`; an empty scope is refused with `SCOPE_REQUIRED`, both with `INVALID_SCOPE`), `DELETE /coordinators/{userId}` | Coordinator access. Refusals: 409 `NOT_ENROLLED` (no active enrollment with an account in this event, so CSV-only rows cannot be granted), 409 `ACCOUNT_NOT_ACTIVE`, 409 `SELF_GRANT`, 404 `NO_ACCOUNT` (email), 404 `NOT_FOUND` (unknown shift), 403 `FORBIDDEN`. Each coordinator in `GET /access` has `state` (`ACTIVE`, `NOT_ENROLLED`, `ACCOUNT_NOT_ACTIVE`, `REGRANT_REQUIRED`) and `active` |
| Anyone signed in | `GET /access/me` | The caller's role on the event (`ORGANIZER`, `COORDINATOR`, `VOLUNTEER`, `NONE`), scope and capability flags (`recordAttendance`, `scanCodes`, `coverAbsences`, `approveSwaps`, `eventHours`, `exportHours`, `manageAccess`, `publish`, `editShifts`, `configureSwaps`). 403 for `NONE` |
| Organizer | `PUT /people/{personId}/account` `{email}`, `DELETE ...` | Link a participant to an account |
| Organizer, coordinator | `GET /roster`, `GET /roster/{shiftId}` | Shifts in scope, rows with status, arrival, minutes, `rev`; a replacement's row has `replacing` and a covered absence has `coveredBy` (first-name labels) |
| Organizer, coordinator | `POST /attendance` `{shiftId, personId, status, arrival?, departure?, expectedRev?}` | `PRESENT`, `LATE` (arrival required, after start), `ABSENT`, `PENDING` clears. Repeats change nothing |
| Organizer | `PUT /shift/{shiftId}` `{day, start, end, post, min, max, confirm?}`, `DELETE /shift/{shiftId}?confirm=` | Create, edit or delete a shift. Works after assignments exist. If seats become impossible it answers 409 `WOULD_UNASSIGN` (lists names) until `confirm=true`. Recorded attendance blocks it (`ATTENDANCE_RECORDED`) |
| Organizer, coordinator | `GET /roster/{shiftId}/replacements?absentPersonId=` | Candidates in the replacement engine's order (preferred post, then fewest assigned minutes, then fewest shifts): `{personId, label, rank, bestMatch, preferredPostMatch, reasons[]}`. `bestMatch` is set only on the first candidate and only when it is ahead on a real criterion. 409 `VACANCY_ALREADY_FILLED` when that absence is already covered |
| Organizer, coordinator | `POST /roster/{shiftId}/cover` `{personId, absentPersonId?}` | Cover an absence. This is the same as confirming a replacement (one record, one headcount, same capacity checks); the absent person keeps their seat and record. `absentPersonId` may be left out when exactly one absence is open |
| Organizer, coordinator | `POST /roster/{shiftId}/scan` `{code}` | QR check-in. The volunteer's `checkInCode` comes from `GET /api/v1/shifts/mine`. Marks present once. Earlier marks are kept |
| Volunteer (linked), organizer, coordinator | `GET /swaps` | Open offers. Volunteers see first names and `canTake` for themselves. Organizers and coordinators also get `offeredById`/`claimedById` |
| Volunteer (linked) | `POST /swaps` `{shiftId}` | Offer one of your own seats. Organizer or coordinator in scope may add `personId` to offer for someone. 404 if not seated, 409 `ALREADY_OFFERED`, `ATTENDANCE_RECORDED` |
| Volunteer (linked) | `POST /swaps/{id}/take` | Take an open offer. Re-checked at save: `NOT_AVAILABLE`, `OVERLAP`, `FULL`, `ALREADY_ASSIGNED`. With approval on it becomes `CLAIMED` (409 `ALREADY_CLAIMED` for the next person) |
| Organizer, coordinator | `POST /swaps/{id}/approve` `{personId?}` | Approve the claim, or choose any eligible person. The seat changes hands in one save |
| Organizer, coordinator | `POST /swaps/{id}/reject` | Put a claimed offer back to open |
| Offerer, organizer, coordinator | `DELETE /swaps/{id}` | Cancel an open or claimed offer |
| Organizer | `PUT /swaps/settings` `{requireApproval}` | `true`: takes are claims that a coordinator approves. Default `false`: an eligible volunteer takes it directly |
| Organizer | `GET /hours.csv` | Name, shift, status and minutes per assignment. No contacts. Formula characters are neutralized |
| Organizer | `GET /hours` | Minutes per person and event total (provisional) |
| Organizer | `GET`, `POST`, `DELETE /publication` | State, publish or republish (same link), withdraw |
| Volunteer | `GET /api/v1/shifts/mine` | Own shifts and minutes across events |
| Volunteer | `GET /api/v1/shifts/mine.ics`, `/mine/{eventId}.ics`, `/mine/{eventId}/{shiftId}.ics` | RFC 5545 `.ics` calendar download for own assigned shifts (UTC from `shifts.notifications.zone`, default `Europe/Chisinau`, `-PT30M` reminder, no contacts or check-in codes) |
| Coordinator | `GET /api/v1/shifts/coordinated` | Events with an active grant: title, start date, location, scope, `planReady`, `shiftCount`, `nextShift` and a `coverage` summary of counts only |
| Anyone | `GET /api/v1/public/schedule/{publicId}` | Published shifts, first names, coverage, total minutes |

Send `expectedVersion` (from `plan.version`) to refuse a stale plan with 409 `STALE_PLAN`. Without it the server still revalidates every change, so two clients competing for the last seat cannot both win.

## Personal data

- `getUserById` answers only for the caller's own id or an admin. Everyone else gets an access-denied error, whether or not the id exists. `getCurrentUser` is unchanged.
- `getAllUsers` and the Keycloak user routes were already admin or service only. Anonymous health checks no longer show component details.
- Signup contacts and age exist only in organizer responses of the planner. Event contact fields on public events are the organization's own published contact.

## Rules

- Quick swaps keep the head count of the shift, so minimum and maximum hold. An offer dies when its seat is removed or attendance is recorded for it. Offers and results are stored in the plan state (`swaps`, `swapApproval`). Features such as notifications can define a `SwapObserver` bean that is called after each saved change.

- Shift edits are stored as an overlay in the plan state (`customShifts`, `removedShifts`), so the intake document is never rewritten and imports keep working.
- A check-in code is an HMAC of event, shift and person under a per-event secret. It works only for its own shift.

- Eligible only when available for the whole shift (touching windows count as one), not already in the shift, not in an overlapping shift, and the shift is below its maximum. Intervals are half open, so back-to-back shifts are fine.
- Generation fills minimum seats first, most constrained shift first, moving a blocked person out of the shift that blocks them when someone else can take that seat. Optional seats are then spread evenly. Ties break on ids, so results repeat. Impossible seats stay empty and the shift gets `missing = max(0, min - assigned)` plus a note.
- Hours: present counts from the later of arrival and start to the earlier of departure and end. Late needs an arrival after the start. Absent and unmarked count 0. Marked shifts count as completed because the imported shifts carry weekdays, not dates. Confirm this with the mentors.
- Public labels are first names. Duplicates become `Alex K.`, then `Alex K. #2`. A name that looks like a contact becomes `Volunteer`.
- The published roster is frozen until republished. Only worked minutes follow attendance.

## Rehearsal result (checked on the Compose stack)

`signup.csv` with `intake/demo.csv`: Sam takes S1, Alex and Rae take S2, nothing missing. Sam present, Alex late 09:15, Rae absent gives 225 min (3 h 45 min). Correcting Rae to present gives 405 min (6 h 45 min), also on the public link.


## Backlog fixes (this branch)

- The planner can no longer double-book. A person moved out of a blocking shift is reserved at the new shift before the refill, and the final plan is validated (no duplicate seat, overlap, unavailable person or overfull shift) before a preview or save; automatic seats that break a rule are dropped, pinned seats are kept.
- `POST /roster/{shiftId}/cover` goes through the replacement logic. The public headcount lists only scheduled people, so it never exceeds the maximum; a replacement's hours still count in the public total once they are marked.
- `GET /publication` returns `changes` (shift day, times, post and limit changes, volunteers added or removed) and `unpublishedChanges` is true for any of them, including a post rename alone.
- Event attachments that look like volunteer signup sheets (CSV, text or Excel with name, email, phone, availability or age columns, or many email addresses) are refused with 422 `SIGNUP_SHEET_DETECTED`. Use the private import instead.
