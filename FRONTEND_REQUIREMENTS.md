# Frontend requirements for the shift backlog

For the teammate building the Angular screens. Everything here describes the backend on branch `fix/backlog-backend` (based on `main` at 5577324) after the backlog fixes. It was checked against the running Compose stack, not copied from the Codex report. Where the report and the code disagreed, this file follows the code.

Backlog items are numbered as in `Volunteer-Feature-Backlog.md`. The five essentials are items 1 to 5. Item 10 (compare strategies) is the extra to build once they work. Items 11 and 14 have a backend part that is now done; their frontend part is listed at the end.

## 0. What changed in the backend (read this first)

| Change | What the frontend must do |
|---|---|
| `PUT /coordinators` no longer treats an empty scope as the whole event. It needs `shiftIds` (non-empty) **or** `allShifts: true`. | Add an explicit **All shifts** choice. Sending neither answers 400 `SCOPE_REQUIRED`. |
| `CoordinatorView` and `GET /api/v1/shifts/coordinated` now carry `allShifts: boolean`. `shiftIds` is `[]` when `allShifts` is true. | Read `allShifts`, never infer it from an empty list. |
| `POST /roster/{shiftId}/cover` is now the replacement logic. It answers 409 `NOT_ABSENT` when nobody on the shift is absent, and accepts an optional `absentPersonId`. | Offer **Cover** only for a shift with an absent row. Send `absentPersonId` when two absences are open (else 400 `AMBIGUOUS_ABSENCE`). |
| Correcting an absent person back to present while a replacement holds the seat answers 409 `CAPACITY_EXCEEDED_WITH_REPLACEMENT`. | Show the message and offer to keep the replacement. |
| The public schedule lists scheduled people only. A replacement's hours count in `totals.workedMinutes` but the replacement's name is not listed. | Do not expect a replacement in `volunteers`. Never show more names than `max`. |
| `GET /publication` returns `changes[]` and `unpublishedChanges` is true for any change to times, post, limits or listed people. | Use it for the "preview publication changes" panel. |
| New `POST /plan/compare`. | Item 10. |
| Event attachment uploads refuse signup sheets with 422. | Show the message, point to **Import volunteers**. |

The planner can no longer double-book. The two failures from the report now give exactly one missing seat and no overlapping assignment (covered by unit tests and by `local/backlog_check.py` on the live stack). The frontend needs no change for this, but it must still trust the server's `missing`, `note` and `summary` and never recompute coverage itself.

## 1. Conventions that apply to every screen

**Base URL.** `environment.apiUrl` already ends in `/api` (local `'/api'`, production `https://…/api`). Build `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts/...`. Paths below are written relative to that `.../events/{eventId}/shifts` prefix unless they start with `/api/`.

**Auth.** Use `HttpClient` so the bearer interceptor adds the token. Never use `<a href>` or `window.open` for an authenticated endpoint (that includes `issues.csv` and `hours.csv`: fetch as `blob`, then save). `GET /api/v1/public/schedule/{publicId}` is the only anonymous endpoint, and the only one that may be called without a token.

**Errors.** Every shift endpoint answers `{ "code": string, "message": string }` with a stable `code`. Switch on `code`, show `message`. Exceptions:

- 401 has an empty body (not JSON). Treat any 401 as "sign in again".
- Event file upload (`/api/v1/events/{id}/files`) errors use the older shape `{ timestamp, status, error, message, path }`. Switch on `status`.
- Import messages (preview, import) are in Romanian. Planner messages are in English. Show them as they come; do not parse them.

**Status codes.** 400 bad input, 401 not signed in, 403 no access (the same 403 for "not your event" and "does not exist"), 404 not found, 409 conflict or stale, 413 file too large, 415 wrong content type, 422 impossible value. The backend answers 4xx for any malformed request (fuzzed on the live stack: no 5xx). A 5xx is a server fault: show a generic retry message.

**Never cache or persist** rosters, people, contacts or ages in `localStorage`, `sessionStorage`, IndexedDB or a service worker. Every shift response is `Cache-Control: no-store`.

**Identifiers.** `personId` and `shiftId` are opaque stable strings. Use them as `trackBy` keys and in URLs; never use a display name as a key (two people can share a first name, the server then returns labels like `Alex K. #1`).

**Times.** `day` is `SAT` or `SUN`. `start`, `end`, `arrival`, `departure` are `HH:mm` local event time, half-open (09:00-10:00 and 10:00-11:00 do not overlap). `publishedAt` is epoch milliseconds.

**Concurrency.** Two counters protect writes:

| Field | Where it comes from | What to send it in |
|---|---|---|
| `version` (plan) | `PlanView.version`, `ShiftResult.plan.version` | `expectedVersion` on `/plan/generate`, `/plan/assignments`, `/plan/assignments/move`, and `?expectedVersion=` on `DELETE /plan/assignments/...` |
| `revision` (import) | `IntakePreview.revision`, `PlanView.revision` | `expectedRevision` on `/import` |
| `rev` (one check-in row) | `RosterRow.rev` | `expectedRev` on `/attendance` |

On `STALE_PLAN`, `STALE_REVISION` or `STALE_MARK` (all 409): reload, show what changed, let the user retry. Do not retry blindly.

### Roles and guards

| Role | How the server decides | Can |
|---|---|---|
| Organizer | Owner of the event | everything for their event |
| Coordinator | Granted by the organizer, per event and per shift scope | roster, attendance, QR scan, cover, replacements for shifts in scope; `GET /people` with ids and first names only |
| Volunteer | Account linked by the organizer to one participant | `GET /api/v1/shifts/mine`, swaps for their own seats |
| Anyone else | none | 403 |

**Route guard problem (item 3).** The demo moderator account has the global role `MODERATOR` and becomes a coordinator only per event. `app.routes.ts` currently guards `events/:id/check-in` with `roles: [NGO, COORDINATOR]`, which rejects that account and any real coordinator whose global role is `VOLUNTEER`. Fix:

1. Guard check-in with `authGuard` only. Do not use `roleGuard`.
2. The server is the authority. Call `GET /api/v1/shifts/coordinated` to find the events a user may check in, and open `GET /roster` for the chosen event. A 403 means no access: clear all roster state, show "You do not have access to this event", and navigate away.
3. The same applies to the organizer screens (`import`, `shifts`): `roleGuard` for NGO is acceptable there for navigation comfort, but the real check is the server's 403 on the first call. Handle 403 by clearing the screen, never by trusting the role in the token.
4. Never hide data in the template as a security measure. The server already withholds it.

## 2. Item 1: Open the real importer from an event

**Routes.** `events/:id/import` (organizer, `authGuard` plus the NGO check). It must open `IntakePage` (`pages/shifts/intake`, `INTAKE_ROUTES`), not the placeholder `pages/shift-planning/import`. Add an **Import volunteers** button to the NGO event card next to Edit and Preview. After a successful commit show **Continue to planning** linking to `events/:id/shifts`.

**Endpoints** (organizer only):

| Call | Notes |
|---|---|
| `POST /preview` multipart parts `volunteers` and `shifts` (CSV, UTF-8 or Excel's ANSI, at most 1 MiB and 2,500 rows each) | Nothing is saved. Response `IntakePreview`. Preview ids expire after 15 minutes. |
| `POST /import` JSON `{ previewId, expectedRevision, corrections: [] }` | Response `{ revision, imported, added, skipped, shifts }`. |
| `GET /preview/{previewId}/issues.csv` | Authenticated blob download (see conventions). 409 after the preview expired. |

`IntakePreview`: `{ previewId, revision, expiresAt, previouslySkipped[], people[], shifts[], issues[], counts }`. `counts` is `{ rows, identities, merged, shifts, review }`. A `people[]` entry (`PersonReview`) has `personId, displayName, email, phone, age, shirt, notes, preferredPost, availability, windows[{day,start,end}], sources[], matches[], warnings[]`. `issues[]` is `{ file, row, message }`. A correction is `{ personId, displayName?, email?, phone?, windows?, skip? }`.

**Errors.** 400 `INVALID_INPUT` (bad or missing file, wrong headers, file over the limit), 409 `STALE_REVISION` (another import happened; reload the preview), 409 `PLAN_EXISTS` (a plan already exists; the import would change people under it; tell the organizer to use a new event or to clear the plan), 403 not the organizer, 413 `FILE_TOO_LARGE`.

**Privacy.** The preview contains names, emails, phones and ages. Show them only on this screen, only to the organizer. Do not log them, do not put them in a URL, do not store them. The import files must never be uploaded through the event attachment form (the server refuses it, item 11).

**Acceptance check.** `fixtures/signup.csv` plus `fixtures/intake/demo.csv`: `counts.rows = 7`, 5 participant records, 3 schedulable (`windows` not empty), 2 needing review (Kim needs hours, Pat needs a contact), Alex's three rows merged (`matches = ["email","telefon"]`). Importing the same files again returns `added: 0`.

**390 px.** One column. File pickers full width, the people list as cards (not a wide table), the review filter as a select or chips that wrap, a sticky **Confirm import** bar at the bottom.

## 3. Item 2: Assignment board

**Route.** `events/:id/shifts` (organizer). The current `ShiftsComponent` and `shift-plan.service.ts` already call most of these endpoints; keep them and add what is missing below.

| Call | Notes |
|---|---|
| `GET /plan` | Saved plan, `saved: true`. |
| `POST /plan/generate` `{ preview?, keepManual?, fillOptional?, expectedVersion? }` | `preview: true` computes and returns the plan with `saved: false` and changes nothing: no assignments saved, no notifications sent. `preview: false` (or omitted) saves. Defaults: `keepManual: true`, `fillOptional: true`. |
| `POST /plan/assignments` `{ shiftId, personId, expectedVersion? }` | Manual seat (source `MANUAL`). |
| `DELETE /plan/assignments/{shiftId}/{personId}?expectedVersion=` | |
| `POST /plan/assignments/move` `{ personId, fromShiftId, toShiftId, expectedVersion? }` | |
| `PUT /shift/{shiftId}` `{ day, start, end, post, min, max, confirm? }` and `DELETE /shift/{shiftId}?confirm=true` | Edit or add (new id) or remove a shift. Response `{ shift, removedSeats[], plan }`. |
| `GET /people` | Organizer: full records. Coordinator: `{ personId, label }`. |

**`PlanView`** (response of every plan call): `{ eventId, version, revision, saved, shifts[], unassigned[], summary }`.

- `shifts[]` (`ShiftView`): `shift { shiftId, day, start, end, post, min, max }`, `assigned`, `missing`, `open` (seats left to the max), `covered` (`missing == 0`), `eligible`, `note` (the server's plain-language reason when `missing > 0`, else `null`), `volunteers[] { personId, name, source: AUTO|MANUAL, attendanceRecorded }`, `candidates[] { personId, name }` (people who could still be added without breaking a rule).
- `unassigned[]`: `{ personId, name }` of schedulable people with no seat.
- `summary`: `{ shifts, requiredSeats, assignedSeats, missingSeats, uncovered: shiftId[] }`.

**Save flow.** Press **Preview plan** → `generate { preview: true }`, show the result and remember its `version`. Press **Save plan** → `generate { preview: false, expectedVersion: <that version> }`. On 409 `STALE_PLAN` reload with `GET /plan`, tell the user the plan changed, and ask them to preview again. Show the shortage of the preview before the user saves.

**Board contents.** Per shift: time range, post, names, `assigned / min / max`, a clear **N missing** badge, and the server's `note`. A global **Uncovered only** filter (`covered === false`). Keep manual seats visible with a marker (`source === 'MANUAL'`); seats with `attendanceRecorded` cannot be removed or moved (409 `ATTENDANCE_RECORDED`): disable those controls.

**Refusal codes** for assign and move (409): `ALREADY_ASSIGNED`, `NOT_AVAILABLE`, `OVERLAP`, `FULL`, `ATTENDANCE_RECORDED`, `STALE_PLAN`. 404 `NOT_FOUND` for an unknown shift or person. 404 `NO_PLAN` when the event has no import yet: show "Import volunteers first" with a link.

**Acceptance check.** With `signup.csv` and `demo.csv`: Sam at Registration, Alex and Rae in Hall, `missingSeats = 0`. With `shortage.csv` (adds S3): `missingSeats = 1`, `uncovered = ["S3"]`, the note explains why, and nobody is on two overlapping shifts. A preview followed by a reload shows an unchanged saved plan.

**390 px.** One shift per card, names as wrapping chips, add/move as a bottom sheet with the `candidates` list, the filter toggle in a sticky header.

## 4. Item 3: Check in on a phone

**Route.** `events/:id/check-in` with `authGuard` only (see the guard section above). Add an entry point that lists the user's events from `GET /api/v1/shifts/coordinated`.

| Call | Notes |
|---|---|
| `GET /api/v1/shifts/coordinated` (not event-scoped) | `[ { eventId, title, allShifts, shiftIds[] } ]`. An event disappears here after the grant is revoked. |
| `GET /roster` | `[ { shift, assigned, counts { pending, present, late, absent } } ]`, only shifts in scope. |
| `GET /roster/{shiftId}` | `{ shift, counts, rows[] }`. A row (`RosterRow`) is `{ personId, label, status: PENDING|PRESENT|LATE|ABSENT, arrival, departure, minutes, rev }`. |
| `POST /attendance` `{ shiftId, personId, status, arrival?, departure?, expectedRev? }` | Returns the updated `RosterRow`. `status` accepts `PRESENT`, `LATE`, `ABSENT`, and `PENDING` to undo. |
| `POST /roster/{shiftId}/scan` `{ code }` | QR check-in. Marks present once; scanning again changes nothing. 404 `INVALID_CODE` for a code that does not belong to the shift. |
| `GET /{shiftId}/live-coverage` | Coverage with absences and replacements, in scope (path is `.../shifts/{shiftId}/live-coverage`, without `roster`). |
| `GET /roster/{shiftId}/replacements` | `[ { personId, label } ]` people who can take over now. Empty when nobody is absent. |
| `POST /roster/{shiftId}/cover` `{ personId, absentPersonId? }` | Returns `RosterView` (`{ shift, counts, rows }`). |

Organizers also have `GET /{shiftId}/replacement-candidates` (ranked candidates) and `POST /{shiftId}/replacements` (confirm one); both are organizer only, see `fixtures/replacement/FRONTEND.md`. Coordinators use `.../roster/{shiftId}/replacements` and `.../cover` above, which apply the same eligibility and capacity rules.

**Screen.** Open on the shift list, then a shift's roster. Pending people first, then everyone else, sorted by label. A search box filters by label. Each row has three large buttons, **Present**, **Late**, **Absent** (at least 48 px high). **Late** opens +5, +10, +15 and a custom time (`HH:mm`, must be after the shift start and before the end, else 422 `INVALID_TIME`). Disable the row's buttons while its request is in flight. After a save show the returned `minutes` and an **Undo** (`status: "PENDING"`). Always send `expectedRev` from the row; on 409 `STALE_MARK` refresh the row and say who changed it.

A QR scan is optional. Manual marking must work without camera permission, and a denied camera must not block the screen. The existing `scanare-prezenta` scanner confirms event enrolment, not shift attendance; do not reuse it.

**Absence and cover.** When a row is `ABSENT` and the shift is short, show **Find cover** → `replacements` → pick one → `cover { personId }`. Handle 409 `NOT_ABSENT`, `FULL`, `NO_REPLACEMENT_NEEDED`, `VACANCY_ALREADY_FILLED`, `ALREADY_ASSIGNED`, `OVERLAP`, `NOT_AVAILABLE`. A retry of the same cover is safe and returns the same roster. When someone later corrects the absent person to present while the cover holds the seat, the server answers 409 `CAPACITY_EXCEEDED_WITH_REPLACEMENT`; show it and keep the cover.

**Errors.** 403 on any call: clear the screen (no rows left in memory) and say access ended. 404 `NOT_FOUND` for an unknown shift. 409 `STALE_MARK`. 422 `INVALID_TIME` or `INVALID_INPUT` for a bad status or time.

**Privacy.** A coordinator receives `personId` and `label` (first name) only. No email, phone, age or notes exist in these responses, and none may be requested from `GET /people` (it returns the same safe shape for coordinators).

**Acceptance check.** At 390 px wide, mark someone present within five seconds of opening the roster. Sam present (60), Alex late at 09:15 (165), Rae absent (0) gives `GET /hours` `totalMinutes = 225`. Correct Rae to present (180) and retry: the total stays 405 and `rev` does not increase on the second identical request.

## 5. Item 4: Published link that opens signed out

**Routes.** `program/:publicId` with no guard, placed before the wildcard (it already exists; keep it unguarded and make sure the bare `schedule` route without an id shows a friendly "link missing" state, not a crash). Organizer-side, a **Publish** panel on the shifts screen.

| Call | Notes |
|---|---|
| `GET /api/v1/public/schedule/{publicId}` | Anonymous. 404 `NOT_FOUND` for a wrong, malformed or withdrawn link: always show the same "This schedule is not available" message. |
| `GET /publication` | Organizer. `{ published, active, publicId, path, version, publishedAt, unpublishedChanges, changes[] }`. |
| `POST /publication` | Publish or republish (the link stays the same). |
| `DELETE /publication` | Withdraw. The link then answers 404. |

Copy the link as `window.location.origin + publication.path` (`path` is `/program/{publicId}`). Do not build it from the API origin.

**Public response** (`PublicSchedule`): `{ publicId, title, version, publishedAt, shifts[], totals }`. `shifts[]`: `{ shiftId, day, start, end, post, min, max, assigned, missing, covered, volunteers: string[] }` (first names, sorted). `totals`: `{ shifts, requiredSeats, assignedSeats, missingSeats, workedMinutes, workedLabel }`. Group by `day`, keep empty shifts visible, show scheduled coverage (`assigned/min`), shortages and `workedLabel`. Add a **Refresh** action that refetches; the total updates without republishing because worked hours are read live from attendance, while names and seats stay frozen until the organizer republishes.

**Privacy: never display or request** individual attendance status, arrival, departure, contact details, ages, internal `personId`, or who is absent. The public response contains none of them, and the page must not add them from any other call. A signed-out visitor must not trigger a call to an authenticated endpoint (no token, no redirect to login on this route).

**Acceptance check.** Open the copied URL in a private window and reload: same page. After Sam present, Alex late 09:15, Rae absent the total is 3 h 45 min; correcting Rae to present changes it to 6 h 45 min on **Refresh** without republishing. Draft assignment changes stay private until `POST /publication` again. After `DELETE /publication` the link shows the unavailable message.

**390 px.** Shift cards stacked per day, large coverage badge, the total in a sticky footer, no horizontal scroll.

## 6. Item 5: Grant access and personal shifts

**Organizer screen** (a tab or panel on `events/:id/shifts`). A fresh event needs an import first: until then every call answers 404 `NO_PLAN`; show "Import volunteers first".

| Call | Notes |
|---|---|
| `GET /access` | `{ coordinators[ { userId, name, allShifts, shiftIds[] } ], links[ { personId, name, userId, account } ] }`. |
| `PUT /coordinators` `{ email, shiftIds?, allShifts? }` | Grants or replaces that account's scope. Response `{ userId, name, allShifts, shiftIds }`. |
| `DELETE /coordinators/{userId}` | `{ revoked: true }`. |
| `PUT /people/{personId}/account` `{ email }` | Links a participant to an existing active account. Response `{ personId, name, userId, account }`. |
| `DELETE /people/{personId}/account` | `{ unlinked: true }`. |

**Scope control.** Two radio options: **Selected shifts** (checklist of shifts, at least one) and **All shifts**. Never send an empty `shiftIds`. Default to neither selected; the **Grant** button stays disabled until one is chosen. Before saving a link show the selected participant and the account email, with a confirm step.

**Errors.** 400 `SCOPE_REQUIRED`, 400 `INVALID_SCOPE` (both chosen), 404 `NO_ACCOUNT` (no active account has that email), 404 `NOT_FOUND` (unknown shift or participant), 409 `ACCOUNT_LINKED` (that account is already linked to another participant), 403 not the organizer.

**Volunteer workspace: My shifts.** `GET /api/v1/shifts/mine` (not event-scoped) returns `[ { eventId, title, shifts[ { shift, status, minutes, checkInCode } ], totalMinutes, total } ]`. Show shift, post, time, status (`PENDING|PRESENT|LATE|ABSENT`) and personal hours (`minutes`, `total`). Unlinked volunteers get `[]`: show a clear empty state ("Your organizer has not linked your account yet"). `checkInCode` is the volunteer's own QR payload; render it as a QR code only on this screen and never log or share it.

**Acceptance check.** Grant one coordinator `shiftIds: ["S1"]`: that coordinator can open S1, gets 403 on S2 and on any other event, and `coordinated` lists `shiftIds: ["S1"], allShifts: false`. Link the volunteer to Sam: `mine` shows only Sam's assignment. Revoke the grant and refresh: `GET /roster` answers 403 and the roster screen clears.

## 7. Item 10: Compare staffing strategies (build after 1 to 5 pass rehearsal)

**Route.** A **Compare strategies** panel on `events/:id/shifts` (organizer).

`POST /plan/compare` with body `{ keepManual? }` (an empty body is fine). Read-only: it saves nothing and notifies nobody. Both strategies are computed from the same loaded plan, so they share `version` and `revision`. Response:

```json
{
  "eventId": "…", "version": 3, "revision": 1,
  "strategies": [
    { "strategy": "MINIMUM", "fillOptional": false, "requiredSeats": 83, "maxSeats": 132,
      "assignedSeats": 82, "optionalSeatsFilled": 0, "missingSeats": 1, "uncovered": ["T05"],
      "volunteersAssigned": 82, "unassigned": [ { "personId": "…", "name": "…" } ] },
    { "strategy": "OPTIONAL_FILLED", "fillOptional": true, "…": "same fields" }
  ]
}
```

`optionalSeatsFilled` counts seats above each shift's minimum. `unassigned` lists schedulable people with no seat in that strategy; some of them may simply be unavailable for the open gap, so word the UI as "not assigned", not "wasted".

Show two columns side by side (stacked on a phone): missing seats, assigned volunteers, remaining unassigned. A **Use this strategy** button runs `POST /plan/generate { preview: true, fillOptional: <that strategy's value> }` and then the normal save flow with the `version` from that preview. If `version` or `revision` changed between compare and save the server answers 409 `STALE_PLAN` / `STALE_REVISION`: re-run the comparison.

**Acceptance check.** On a larger event with optional capacity (the 14-shift fixture has 83 required seats and room for 132), `OPTIONAL_FILLED.assignedSeats >= MINIMUM.assignedSeats`, both have the same `requiredSeats`, and `GET /plan` is unchanged afterwards.

## 8. Extras with a backend part (item 11, 14)

**Item 11, signup upload warning.** The server now refuses an event attachment that looks like a signup sheet (CSV, text or Excel with at least three of name, email, phone, availability, age as column headings, or at least three email addresses). `POST /api/v1/events/{eventId}/files` and `/files/batch` answer 422 with `message: "This file looks like a volunteer signup sheet with personal data…"`. Images and PDFs are never checked. Frontend: on a 422 from those endpoints, show the message with a button **Go to Import volunteers** (`events/:id/import`) and keep the form usable. Optionally do a client-side check of the file name and first line before upload, but the server is the enforcement.

**Item 14, preview publication changes.** `GET /publication` returns `changes[]` of `{ shiftId, kind, detail }` with `kind` one of `SHIFT_ADDED`, `SHIFT_REMOVED`, `TIME`, `POST`, `LIMITS`, `VOLUNTEER_ADDED`, `VOLUNTEER_REMOVED`. `detail` is a short text (for example `Înregistrare -> Welcome desk` or `SAT 09:00-10:00 -> SAT 09:00-11:00`; volunteer changes carry the first name). `unpublishedChanges` is true when `changes` is not empty, including a rename alone. Show the list in the **Publish** panel, and enable **Republish** with the count. Never show an id or contact in these rows. A replacement for an absence is not a published change.

## 9. Extras that are frontend-only (6 to 9, 13) and extras still to specify (12, 15)

- **6 Single-CSV onboarding** and **7 Column mapping**: generate or remap the CSV in the browser before `POST /preview`. The server only needs the final two files. It accepts header aliases in Romanian and English; unmapped files get 400 `INVALID_INPUT` listing the missing columns.
- **8 Bulk availability correction**: build `corrections[]` (`{ personId, windows }`) and send them in `POST /import`. Exclude people the organizer edited by hand or skipped.
- **9 Available / scheduled / worked hours**: combine `GET /people` (organizer, `windows`), `GET /plan` (scheduled seats and shift times) and `GET /hours` (`people[ { personId, name, minutes, label, shifts[] } ]`) by `personId`. Merge overlapping windows before summing to avoid double counting.
- **13 Recover interrupted check-ins**: after a timeout call `GET /roster/{shiftId}`, compare the row's `rev` with the one you sent, and only offer retry if `rev` is unchanged. Do not cache rosters.
- **12 "I'm coming" confirmation** (not built; needs the server): a volunteer confirms a future shift; coordinators see who has not replied. It must be stored apart from attendance (never counted as worked time, never public). Suggested endpoints: `PUT /api/v1/events/{eventId}/shifts/mine/{shiftId}/commitment` (volunteer), `GET .../roster/{shiftId}/commitments` (coordinator, in scope, returns `personId` and `label` only).
- **15 Live and completed hours** (not built; needs the server and an agreed event time zone): today `workedMinutes` assumes the shift is complete. A correct version needs real calendar dates on shifts and the server clock in the event's time zone, capping live credit at the current time and zero for future shifts.

## 10. Error code reference

| Code | HTTP | Where | What to show or do |
|---|---|---|---|
| `LOGIN` | 401 | any | Sign in again |
| `FORBIDDEN` | 403 | any | No access; clear the screen |
| `NOT_FOUND` | 404 | any | Unknown shift, person, preview or link |
| `NO_PLAN` | 404 | plan, access | Import volunteers first |
| `INVALID_INPUT` | 400 | any | Show `message` |
| `SCOPE_REQUIRED` | 400 | `PUT /coordinators` | Choose shifts or All shifts |
| `INVALID_SCOPE` | 400 | `PUT /coordinators` | Pick one of the two |
| `AMBIGUOUS_ABSENCE` | 400 | `POST /cover` | Send `absentPersonId` |
| `NO_ACCOUNT` | 404 | grant, link | No active account with that email |
| `ACCOUNT_LINKED` | 409 | link | Account already linked elsewhere |
| `STALE_PLAN` | 409 | plan writes, replacements | Reload the plan and retry |
| `STALE_REVISION` | 409 | import, plan writes | Imported data changed; reload |
| `STALE_MARK` | 409 | `/attendance` | Refresh the row and retry |
| `PLAN_EXISTS` | 409 | `/import` | A plan exists; the import would change it |
| `ATTENDANCE_RECORDED` | 409 | unassign, move | Seat has attendance; clear it first |
| `WOULD_UNASSIGN` | 409 | shift edit/remove | Confirm the listed removals, resend with `confirm: true` |
| `ALREADY_ASSIGNED`, `NOT_AVAILABLE`, `OVERLAP`, `FULL` | 409 | assign, move, cover | Show `message` |
| `NOT_ASSIGNED` | 409 | `/attendance` | Person is not on this shift |
| `NOT_ABSENT`, `NO_REPLACEMENT_NEEDED`, `VACANCY_ALREADY_FILLED`, `MARKED_ABSENT`, `ALREADY_REPLACING` | 409 | cover, confirm | Show `message` |
| `CAPACITY_EXCEEDED_WITH_REPLACEMENT` | 409 | `/attendance` | A replacement holds the seat |
| `INVALID_TIME` | 422 | `/attendance` | Fix arrival or departure |
| `INVALID_CODE` | 404 | `/scan` | Code does not belong to this shift |
| `FILE_TOO_LARGE` | 413 | uploads | Smaller file |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | JSON endpoints | Programming error |
| Signup sheet refusal | 422 | event file upload | Go to Import volunteers |

## 11. Privacy matrix (what may appear where)

| Data | Organizer | Coordinator | Volunteer | Public link |
|---|---|---|---|---|
| Full name, email, phone, age, notes | import preview, `GET /people` | never | never | never |
| First name or label | yes | yes | own only | yes (published names) |
| Internal `personId` | yes | yes (needed as a key; never display) | no | never |
| Attendance status, arrival | yes | yes, in scope | own status | never |
| Worked minutes | per person | per row in scope | own | total only |
| Check-in QR code | no | scans it | own code | never |

## 12. 390 px mobile requirements (all screens)

- Layout is one column at 390 px with no horizontal scroll. Test at 390 x 844 in Chrome devtools and on the coordinator's real phone over HTTPS (local Compose is bound to loopback, so use the hosted build for the phone test).
- Tap targets at least 44 px, primary check-in buttons at least 48 px, 8 px gaps between them.
- Present, Late and Absent are labelled by text, not by colour alone. Status colours need a non-colour cue (icon or word).
- Search and filters sit in a sticky header. Use `inputmode` and `autocomplete="off"` on people search; use `type="time"` for arrival.
- Show pending, saving, saved and error states on each row. Disable a row while its request is in flight to prevent repeat taps.
- Do not rely on hover, drag and drop or a wide table. Use bottom sheets for add, move, cover and late-time pickers.
- Respect `prefers-reduced-motion`. Keep the first meaningful screen under a second on a throttled connection by loading routes lazily.

## 13. Rehearsal checklist for the frontend

1. Import `signup.csv` and `demo.csv`: 7 rows, 5 records, 3 schedulable, 2 for review, Alex merged; repeat adds nobody.
2. Generate: Sam at Registration, Alex and Rae in Hall. On a second event with `shortage.csv`: one missing seat, `uncovered: ["S3"]`.
3. Grant the coordinator access after import (a scope is required), link the volunteer to Sam.
4. On the coordinator phone: Sam present, Alex late 09:15, Rae absent. Hours total 225 min.
5. Publish, open the copied link in a private window: two shifts, coverage, 3 h 45 min.
6. Correct Rae to present, retry, refresh the public link: 6 h 45 min, no personal attendance anywhere on the page.
7. Compare strategies on a larger event.
8. Absence cover demo needs a separate event with a fourth eligible volunteer (the standard rehearsal has no spare). Run `python3 local/demo.py --only story --pause` as an API fallback.

## 14. Known limits (backend)

- The memory store of the local profile loses plans on restart; keep the backend running during the demo.
- Saving assignments can send assignment emails before publication; use synthetic signups and Mailpit.
- Importer messages are Romanian, planner messages English.
- `ApplicationTests` (context load) fails on this machine because the checked-in configuration points at an external database whose credentials are rejected. It is unrelated to these changes. All other backend tests, detekt, `local/demo.py` and `local/backlog_check.py` pass.
