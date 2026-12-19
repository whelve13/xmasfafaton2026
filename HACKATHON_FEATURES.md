# Volunteer shift planner — backend and frontend checklist

**Goal** — An organizer can turn a messy signup CSV into a staffed schedule. A coordinator can check people in from a phone. Volunteers can find their shifts. Anyone with the public link can see who is scheduled, where help is missing and how many hours people actually worked.

**Current gap** — The app manages events and enrollment. The entire workflow from CSV to published shift totals still needs to be built. Start with event permissions and an import that produces usable availability. Assignment depends on those intervals, attendance depends on assignments, and public hours depend on attendance.

Reviewed on 19 December 2026 against commit `e9a8565` and *Hackathon challenge and judging.pptx* (slides 1–4 and speaker notes). The deck defines the scored outcomes below. The checklists describe a proposed implementation for this repo, including safeguards from the [README](README.md#technical-acceptance-plan). The suggested operation names, routes, algorithms and time rules are team choices. The mentors use the same test CSV for every team. [Our CSV](fixtures/signup.csv) is synthetic rehearsal data.

## 1. What the mentors will test

| Feature | Technical points | How the points are split | Current state |
|---|---:|---|---|
| [Import](#3-import-and-availability) | 10 | Read CSV 2 · merge duplicates 4 · interpret availability 4 | Missing |
| [Assignment](#4-shifts-and-assignment) | 10 | Availability 4 · minimum and maximum 3 · flag uncovered shifts 3 | Event headcount only |
| [Attendance](#5-phone-check-in-and-hours) | 8 | Phone check-in for all three statuses 4 · correct hours 4 | Event QR confirmation only |
| [Permissions](#2-roles-and-private-data) | 8 | Three distinct roles 3 · server-side protection of personal data 5 | Login exists, event permissions incomplete |
| [Publication](#6-public-schedule) | 6 | Shifts with volunteers 2 · per-shift coverage 2 · total hours 2 | Public event queries only |
| [Mobile and startup](#7-mobile-startup-and-stability) | 4 | One README command 2 · comfortable phone use 2 | Compose exists, planner untested |
| [Stability and code](#7-mobile-startup-and-stability) | 4 | Messy or incomplete data 2 · readable code and README 2 | Planner checks missing |
| **Technical total** | **50** | Only working features earn points. Technical score breaks ties. | |

The [jury](#10-submission-and-demo) awards the other 50 points. Treat the table as the definition of required scope. Check off tasks below after the corresponding behavior works through the app.

### What we can reuse

| Existing implementation | How it affects the work |
|---|---|
| [Event model](backend/src/main/kotlin/com/project/volunteer/event/Entity.kt) and [event service](backend/src/main/kotlin/com/project/volunteer/event/service/EventServiceImpl.kt) | Keep event creation, dates, owner and moderation. `nrVolunteers` is one event-wide number. Each shift needs its own limits. The event end can be missing. |
| [Enrollment service](backend/src/main/kotlin/com/project/volunteer/enrollment/service/EnrollmentServiceImpl.kt) and [QR scanner](frontend/src/app/pages/event-management/qr-scanner/qr-scanner.component.ts) | The scanner passes an enrollment code to a flow that sets `CONFIRMED`. It has no shift, lateness, absence or worked time. Keep manual shift attendance independent. |
| [GraphQL schemas](backend/src/main/resources/graphql) and [Angular routes](frontend/src/app/app.routes.ts) | Extend the existing private and public APIs. Add planning to the NGO event list and personal shifts to the volunteer workspace. The guest footer links to `/calendar`, but the router has no calendar page. |
| [Event editor](frontend/src/app/pages/event-management/add-event/add-event.ts) and [public operations](frontend/src/main/resources/graphql/public/operations.graphqls) | The editor recognizes a CSV attachment icon. Public operations can list event files. Give the signup import a separate private flow. |
| [Compose](compose.yaml) and [smoke test](local/smoke.py) | Keep the existing startup command and login checks. Add synthetic planner data and a coordinator access path. |

**Runtime check** — The guest page rendered. Angular, Mailpit, public GraphQL and anonymous rejection passed on localhost. The running demo used a temporary LAN issuer, so the localhost test stopped at the Keycloak form URL check. All four existing demo logins and private current-user queries passed through the LAN proxy. These checks used the running containers. A fresh build, phone workflow and mentor CSV run remain to be verified.

## 2. Roles and private data

**Required outcome** — Organizer, coordinator and volunteer have different rights. Only organizers can read volunteer phone, email and age. Enforce this on the server. Use the following event-specific access matrix as the starting design.

| Action for one event | Organizer | Assigned coordinator | Linked volunteer | Anonymous |
|---|---|---|---|---|
| Import, review conflicts, see contact details and age | Yes | No | No | No |
| Manage shifts, assignments, access and publication | Yes | No | No | No |
| Read operational roster and mark or correct attendance | Yes | Assigned scope only | No | No |
| Read personal schedule and worked hours | All participants | Roster scope only | Own only | No |
| Read published schedule and aggregate hours | Yes | Yes | Yes | Yes |

### Backend

- [ ] **B01** Use `Event.createdBy` for the initial organizer. Add an event membership linking an existing account to coordinator access. Allow the owner to grant and revoke it. Keep global NGO, moderator and admin rights separate from planner membership. Seed a way to demonstrate all three planner roles.
- [ ] **B02** Give each imported person an event-specific ID and an optional verified account link. Allow an organizer to link a demo volunteer explicitly. Do not create login accounts or grant access merely because a CSV email matches. Resolve “my shifts” from the authenticated [principal](backend/src/main/kotlin/com/project/volunteer/config/jwt/CustomJwtConverter.kt), which uses `external_id`.
- [ ] **B03** Apply `@PreAuthorize` and check the actual event owner or membership for every read and write. Resolve the event from the requested resource. Reject mismatched event, shift, person and assignment IDs, including in bulk operations.
- [ ] **B04** Return separate organizer, roster, personal and public GraphQL types. Only the organizer type can contain imported contacts, age, original rows or merge details. Keep those fields out of nested objects, validation messages to other roles, logs, public files and exports.
- [ ] **B05** Close the existing profile shortcut. [UserService.getById](backend/src/main/kotlin/com/project/volunteer/users/service/UserService.kt) permits all four logged-in roles and [getUserById](backend/src/main/kotlin/com/project/volunteer/users/controller/UserGraphQlController.kt) accepts a caller-supplied ID. Restrict arbitrary profile lookup while preserving legitimate self-service. Review `getAllUsers`, `getCurrentUser` and public event contact fields separately. Keep personal account data and published organization contact information isolated from signup data.

### Frontend

- [ ] **F01** Add a **Plan shifts** action on the organizer's event card. Show event-specific actions from server permissions. Provide an organizer screen to assign a coordinator and link a volunteer account without exposing a global user directory.
- [ ] **F02** Give coordinators a direct way to open assigned events and rosters. Give volunteers **My shifts** with date, time, location, assignment and own hours. Include clear states for no linked signup, no shifts and revoked access.
- [ ] **F03** Use minimal queries per role. Keep private imports out of [session storage](frontend/src/app/service/user-session.service.ts) and shared Apollo objects. Clear sensitive state on logout, account switch and lost access. Direct links must handle a denied response safely.

**Pass when** a coordinator can record attendance for event A, cannot change event B and never receives volunteer contacts or age. A volunteer cannot request another person's private schedule. Verify the returned JSON and errors as well as the visible screen.

## 3. Import and availability

**Required outcome** — Read the mentors' CSV, merge records sharing an email **or** phone and convert free text such as “Saturday morning” to usable hours.

### Backend

- [ ] **B06** Accept an organizer-only CSV for the selected event. Parse with a CSV library. Handle a UTF-8 BOM, quoted commas, escaped quotes, different line endings, blank lines, empty cells and inconsistent rows. Validate headers and size before writing. Keep the file out of public event attachments.
- [ ] **B07** Start with `name,email,phone,age,availability`. Preserve source row numbers. Report missing columns, invalid values and skipped rows with actionable reasons. Keep valid rows usable when an optional age or contact is missing. Hold rows without a usable identity for review.
- [ ] **B08** Trim and case-normalize emails. Normalize phones using a documented country prefix rule. Ignore empty and invalid keys. Group by matching either key across all rows and existing event participants, including chains where A matches B by email and B matches C by phone. Names alone never merge people.
- [ ] **B09** Keep aliases and conflicting values for organizer review. Combine compatible availability windows and flag contradictory ones. Preview changes before committing. Make repeat imports safe and preserve existing assignments, account links and manual corrections.
- [ ] **B10** Resolve weekday names, day parts, explicit time ranges and multiple windows against event dates in one named time zone. Normalize adjacent or overlapping intervals. Preserve the original text. Flag ambiguous dates, unknown phrases, invalid ranges and out-of-event times. Never interpret an unknown entry as fully available.

### Frontend

- [ ] **F04** Show the selected event, date range, time zone, expected columns, file picker, upload progress and file-level errors. Allow header mapping if the mentor file differs from the fixture.
- [ ] **F05** Show rows read, unique participants, duplicate rows merged, schedulable participants and items requiring review. Let the organizer expand a merged group to see which keys connected its rows and choose conflicting values.
- [ ] **F06** Show original text beside parsed dates and times. Let the organizer edit intervals, resolve or skip flagged records, confirm the preview and see saved counts. Keep unresolved people out of automatic assignment. Offer a searchable participant list after import.

**Pass when** the rehearsal produces three schedulable people and two review cases. A second import adds no people. A malformed file produces a readable error without overwriting the last good roster.

## 4. Shifts and assignment

**Required outcome** — Assign people only when available, respect both staffing limits and flag every shift below its minimum.

### Backend

- [ ] **B11** Create, list, edit and remove event shifts with a label, start, end, minimum and maximum. Support a location or station. Require start before end and integer limits with `0 ≤ min ≤ max` and `max > 0`. Validate against known event bounds. Recheck affected assignments after edits and protect recorded attendance.
- [ ] **B12** A person is eligible only if available for the entire shift, in the same event, unassigned to that shift and free of overlapping work. Use half-open intervals so one shift may start when another ends. Apply identical checks to automatic and manual changes.
- [ ] **B13** Generate a plan across shifts. Give minimum seats priority over optional capacity. Start with the fewest eligible choices and try reassignments when a choice blocks another shift. Use a stable tie-breaker for repeatable results. Leave impossible seats empty and explain the shortage.
- [ ] **B14** Save each person–shift pair once. Revalidate on save. Protect the last seat and simultaneous edits to the same person's schedule, for example with a versioned, conditional write of the event plan. Avoid assuming multi-document transactions on the current standalone MongoDB service.
- [ ] **B15** Return assigned count, minimum, maximum, missing seats and eligible alternatives. Compute `missing = max(0, minimum − assigned)`. A shift at minimum with open optional places is covered. Recompute after every change.

### Frontend

- [ ] **F07** Add a shift editor with local date/time inputs, min/max, field errors and a clear warning when an edit invalidates assignments. List shifts by day and start time.
- [ ] **F08** Offer **Generate assignments**, preview and save. Display names, required and optional places, and a filter for uncovered shifts. Show an explicit message such as “Hall needs 1 more person” even when the shift is empty.
- [ ] **F09** Support manual assign, remove and move. Explain unavailable, conflicting or full choices. Preserve confirmed edits when regenerating or ask before replacing them. If a concurrent edit wins, refresh the plan and explain what changed.

**Pass when** the planner reserves Sam for the short shift in the rehearsal, allows adjacent work and rejects partial availability, overlap and overflow. Adding an impossible third concurrent shift shows one missing seat overall.

## 5. Phone check-in and hours

**Required outcome** — A coordinator marks present, late or absent in a phone browser. The server calculates each volunteer's worked time automatically.

### Backend

- [ ] **B16** Store one current attendance record per assignment with status, actual arrival where relevant, who changed it and when. Unmarked means pending. Validate permissions, status and times. A second tap or retry must never add a second contribution.
- [ ] **B17** Calculate worked minutes from the saved record and shift times. Use a server clock for active shifts. Recalculate on correction, then sum minutes across shifts per volunteer and across volunteers per event. Round only for display.
- [ ] **B18** Return updated status, individual minutes and permitted totals after edits. Reject stale conflicting updates or require a refresh. Keep pending, absent and present counts distinct from scheduled coverage.

| Proposed time rule | Contribution for a completed 09:00–12:00 shift |
|---|---|
| Pending | No credit yet, still awaiting a decision |
| Present, default arrival at start | 180 minutes |
| Late, arrival required at 09:15 | 165 minutes |
| Absent | 0 minutes |
| Present, optional early departure at 11:00 | 120 minutes |

For present or late, use the later of arrival and shift start, and the earliest of shift end, now and departure if recorded. Count the positive difference in minutes, with a floor of zero. Reject impossible inputs such as departure before arrival. A future shift earns no time. Confirm these conventions with mentors.

### Frontend

- [ ] **F10** Open the assigned shift on a phone. Show event, time, searchable names, saved status, pending count and large **Present**, **Late**, **Absent** buttons. Manual check-in must work without camera access.
- [ ] **F11** Ask for arrival time on **Late** with the event time zone visible. Show saving, saved and retry states per row. Prevent double submissions, retain search and scroll position, and allow corrections or undo.
- [ ] **F12** Show the organizer a per-person breakdown and event total. Show volunteers their own total. Refresh after edits and reload, with hours and minutes formatted consistently. Label live totals as provisional.

**Pass when** the full rehearsal yields 3 h 45 min, then 6 h 45 min after one correction. A repeated save and a page reload leave the corrected total unchanged.

## 6. Public schedule

**Required outcome** — Anyone can open a public page listing shifts and their volunteers, coverage per shift and total volunteer hours.

### Backend

- [ ] **B19** Give the organizer a publish action and a stable public link. Keep draft plans private. A practical design is to publish a version of the schedule, allow republish and withdrawal, and keep this separate from existing event approval.
- [ ] **B20** Expose a dedicated read-only query on `/graphql/public`. Return event title, time zone, shift labels, times, location, safe volunteer display names, assigned/min/max, missing seats and aggregate worked minutes. Never return private profile IDs, contact details, age, raw CSV fields, attendance statuses or individual arrival times.
- [ ] **B21** Keep the published roster fixed until republished. Refresh aggregate worked time from attendance for that published plan, including corrections. Keep draft changes private and prevent deletion of records needed by a published version. A no-show affects hours and turnout while the scheduled count remains unchanged.

### Frontend

- [ ] **F13** Add an organizer preview with publish, copy link, republish and withdraw actions. Clearly show unpublished changes and the published version.
- [ ] **F14** Add a standalone public route before the wildcard redirect, accessible signed in or out. Avoid both `authGuard` and [guestGuard](frontend/src/app/core/guards/guest.guard.ts), which redirects signed-in users. Use the public Apollo client. Make direct entry and refresh work.
- [ ] **F15** Group shifts by day. Include empty shifts, readable volunteer names, coverage such as “2 assigned · 2 required · 3 maximum”, shortage text and a prominent actual-hours total. Handle loading, no published schedule and unavailable links.

**Pass when** a signed-out browser shows assignments and coverage, reflects corrected hours after refresh and cannot read draft changes. A withdrawn link stops returning schedule data.

## 7. Mobile, startup and stability

### Backend and delivery

- [ ] **B22** Keep [the README command](README.md) working from a clean checkout with Docker Compose. Include all required dependencies, indexes and synthetic role access without manual database edits or external credentials.
- [ ] **B23** Handle malformed inputs, missing optional values, partial uploads, stale plans and duplicate requests with safe errors. Keep CSV parsing, matching, scheduling, attendance math and authorization independently testable. Cover invalid inputs and race conditions in automated tests.

### Frontend

- [ ] **F16** Test the complete flow at 360–390 CSS pixels and on a phone browser. Stack wide rows into cards, use readable labels and generous tap targets, keep actions reachable with the keyboard open and pair color with text. Check long and duplicate names.
- [ ] **F17** Provide loading, empty, permission denied, validation, connection failure and retry states. Preserve unsaved input where safe. Use existing [translations](frontend/public/i18n) for new interface strings. CSV language support needs separate testing.
- [ ] **F18** Verify that direct links, browser refresh, slow responses and repeated taps leave the visible state consistent with the server. Show explicit failures when an update was not saved.

**Pass when** a fresh environment boots with one documented command, a coordinator can check someone in within seconds, and imperfect input never crashes the demo or silently changes a valid plan.

## 8. Backend and frontend handoff

Agree on identifiers, response fields and errors first. These names are proposals for new operations. Keep the planner in the existing Spring and Angular apps.

| Suggested Angular entry | Suggested backend operations | Response the screen needs |
|---|---|---|
| Event administration → Access | `plannerAccess`, `setCoordinator`, `linkParticipant` | Allowed actions, event memberships, link status |
| Event administration → Import | `previewSignups`, `commitSignups`, `eventParticipants`, `updateAvailability` | Preview ID, row issues, merge groups, normalized windows, saved counts |
| Event administration → Shifts | `saveShift`, `removeShift`, `shiftPlan`, `proposeAssignments`, `saveAssignments` | Plan version, shifts, eligible people, assignments, shortages and conflicts |
| Coordinator → Check-in | `coordinatedEvents`, `shiftRoster`, `setAttendance` | Shift, assignment IDs, safe names, statuses, arrival times and save result |
| Volunteer → My shifts | `myShifts` | Linked user's assignments, location, times and worked minutes |
| Organizer → Hours and publication | `eventHours`, `publishSchedule`, `withdrawSchedule` | Per-person totals, event total, publication state and share URL |
| Public → `/program/:publicId` | `publishedSchedule` | Public fields from B20 only |

- **Spring** — Add planner services and repositories alongside [event](backend/src/main/kotlin/com/project/volunteer/event) and [enrollment](backend/src/main/kotlin/com/project/volunteer/enrollment). Define shared types in [types.graphqls](backend/src/main/resources/graphql/types.graphqls), authenticated operations in [private](backend/src/main/resources/graphql/private) and the schedule read in [public](backend/src/main/resources/graphql/public). A bounded CSV text input works for small files. If using an upload endpoint, apply the same organizer checks.
- **Angular** — Add routes to [route constants](frontend/src/app/config/routes.config.ts) and [router](frontend/src/app/app.routes.ts). Put queries and mutations in the [private](frontend/src/main/resources/graphql/private/operations.graphqls) and [public](frontend/src/main/resources/graphql/public/operations.graphqls) operation files. Run `pnpm codegen` in `frontend` after schema changes. Never hand-edit generated clients.
- **Shared conventions** — Exchange timestamps with an offset and display them in the event zone. Return durations as integer minutes. Provide stable error codes with the affected row or shift and a safe explanation. Never use a phone number or email as a public identifier.

### Confirm with mentors before fixing defaults

| Open question | Rehearsal assumption |
|---|---|
| CSV headers, delimiter, language, phone country and missing values | Use the fixture headings and commas. Preserve international prefixes. Flag local numbers if the country is unknown. |
| Event date, time zone and meaning of day parts | Choose a Saturday in the event zone. Morning means 09:00–12:00 for this fixture only. |
| Conflicting signups and ambiguous text | Show conflicts for organizer review. Only confirmed intervals qualify. |
| Hours for late arrivals, live shifts, rounding and early departures | Use section 5 and demonstrate a finished shift. Departure entry is optional. |
| Public names, own-account fields and coverage after absences | Use recognizable first names with safe disambiguation. Restrict signup contacts and age to organizers. Show scheduled coverage and actual hours separately. |

## 9. Acceptance rehearsal

Use [fixtures/signup.csv](fixtures/signup.csv) with an event covering a **completed Saturday morning** in its local zone. Use synthetic accounts for organizer, coordinator and volunteer, plus a second event for access checks. These are expected results for the future planner.

| Step | Action | Expected result |
|---|---|---|
| 1 | Import all seven rows. | Alex's first two rows match by normalized email. The third matches the second by phone. Sam and Rae stay separate despite blank phones. Kim's “when free” and the quoted “No contact, Pat” need review. Three people are schedulable. |
| 2 | Import the same file again. Try another copy with a BOM, blanks and a broken row. | No new duplicates. Valid rows remain usable. Errors identify the problem row or file. |
| 3 | Create Registration 09:00–10:00 min 1 max 1 and Hall 09:00–12:00 min 2 max 2. Generate a plan. | Sam takes Registration. Alex and Rae take Hall. Both shifts are covered. Sam cannot cover the full Hall shift. |
| 4 | Add a third concurrent shift 09:00–10:00 min 1 max 1. Then remove it and restore step 3. | Four minimum seats compete for three people. Show one missing seat, with no double booking. |
| 5 | Publish and open the link signed out. | Two shifts, three display names, coverage 1/1 and 2/2 against minima, zero actual hours while pending. |
| 6 | On a phone, mark Sam present, Alex late at 09:15 and Rae absent. | Sam earns 60 minutes, Alex 165, Rae 0. Total **225 minutes = 3 h 45 min**. Hall still has two scheduled people. |
| 7 | Correct Rae to present, retry the save and refresh the public link. | Rae earns 180 minutes once. Total **405 minutes = 6 h 45 min**. No attendance details are public. |
| 8 | Check organizer, coordinator, volunteer and anonymous responses, including forbidden fields, related records and the other event. | Only the owner receives signup contacts and age. Other roles cannot perform unauthorized writes or read unpublished data. |
| 9 | Try a duplicate assignment, overlapping shifts and two concurrent saves for one remaining seat. | No duplicate, overlap or overbooking persists. The losing client can refresh and recover. |

### Verification commands for the implementation

Run from the repository root. The first command is the entire startup path. The remaining commands are checks. The Gradle and pnpm checks require their development toolchains.

```sh
docker compose up --build --wait
python3 local/smoke.py
(cd backend && ./gradlew test detekt)
(cd frontend && pnpm codegen && pnpm lint && pnpm test --watch=false)
```

The current smoke script covers the base app. Extend it or add a planner integration test for steps 1–9. Test a fresh environment separately from a running shared demo. Document how to repeat the rehearsal with a new event without erasing other events.

## 10. Submission and demo

- [ ] Supply the [repository link](https://github.com/LiviuTurcan/xmasfafaton2026) and a clear README with prerequisites, one start command, URL, demo access for each planner role, CSV assumptions, expected results and repeat instructions.
- [ ] Rehearse **five minutes live** and reserve **three minutes for questions**. Keep the organizer, coordinator and signed-out views ready. The jury score is the average of individual scores.
- [ ] Check the jury criteria separately. **Usefulness (12)** means an organizer can resolve a real staffing problem. **Ease (12)** means quick check-in and understandable errors. **Presentation (10)** rewards a complete live story. **Visual design (8)** covers legibility and phone controls. **Originality (8)** rewards useful extras.

| Time | Show |
|---|---|
| 0:00–1:00 | Import, explain the Alex merge and inspect unknown availability. |
| 1:00–2:00 | Generate assignments, show why Sam belongs at Registration, introduce and resolve a shortage. |
| 2:00–3:15 | Check in on a phone, record lateness, correct an absence and show the changed hours. |
| 3:15–4:15 | Open the public schedule, reconcile the total and show a coordinator response without contacts or age. |
| 4:15–5:00 | Show a useful extra if ready. Otherwise demonstrate the volunteer view and a safe retry. |

**Optional extras, after the scored workflow works** — Suggest an eligible replacement when someone is absent and allow a quick swap without losing the original attendance record. Other options are shift-specific QR check-in, change notifications and permission-aware exports. Keep manual check-in available in every case.
