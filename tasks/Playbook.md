# Team playbook

## Start from the working parts
Use the private LiviuTurcan/xmasfafaton2026 monorepo. This review covers main at 6dee51c and the supplied challenge deck, photos and CSVs. These are proposed tasks and checks. No feature passes until it runs.

### Keep the existing stack
- Denis integrated Compose, local users, Mailpit and local/smoke.py. Keep Spring Boot, Kotlin, MongoDB, Keycloak, Angular and Apollo. README pins Volunteer_BE 3ed53b1, Volunteer_FE 7beeb6a and Volunteer_KC 1a85861. Credit the original authors and confirm reuse rules with mentors.
- Liviu contributed heavily to the original UI and Mihai to the backend. Keep event selection, authentication and the mobile scanner shell. EnrollmentServiceImpl.confirmEnrollment only sets CONFIRMED for an event. It cannot record shift hours. Add a separate assignment and attendance flow.

### Clear the build risk first
- At 6dee51c the merge contains 74 identical pairs under backend/src across com/project and com/portocale. Both declare the old package. Denis verifies compilation and resolves duplicates in a separate reviewed PR. Others start with isolated logic and UI fixtures. Never edit both copies.

### Order of work • percentages of the time left
- 0–10% • Liviu confirms the brief and team access. Denis proves clean boot and shares interfaces. Ion, Mihai and Iustin agree on one synthetic event. Obtain the actual medium-track cutoff from mentors. The 08:30 slide labels the hard track.
- 10–45% • Merge the smallest real path first. One imported person, one shift, one assignment, one check-in, one published total. Run all five feature branches in parallel against the examples on the next pages.
- 45–75% • Connect real CSVs, enforce role boundaries, correct mistakes and test on a phone. Merge reviewed PRs in dependency order. Each teammate posts their own test result, commit and remaining risks.
- 75–100% • Freeze optional work. Test a fresh checkout, score the evidence, rehearse twice, then reserve the last 10% for fixes and the final submission. Never substitute a mocked result for the live demo.

### Proof before merge
- Each PR lists changed paths, commands, observed results and its reviewer. From backend run .\gradlew.bat test with JDK 21. From frontend run pnpm codegen, pnpm build and pnpm test --watch=false where configured. Denis verifies integrated Compose startup after merges.

## Agree on the interfaces
Proposed v1 for review. Use small Spring REST controllers next to existing GraphQL. Nginx already proxies /api and Angular already has an auth interceptor. Preserve the existing GraphQL schema and generated clients.

### Shared rules • Denis and Liviu
- B means backend/src/main/kotlin/com/portocale/volunteer/shifts. F means frontend/src/app/pages/shifts. Mirror server folders in tests. Only Denis edits shared Kotlin types and only Liviu edits common Angular types. Feature owners write their own route clients.
- Private base E = /api/v1/events/{eventId}/shifts. GET E/context returns eventId, title, saturday (ISO date), zone, role, revision and allowed actions. Denis seeds a completed weekend for demo and binds users to that event. Reject mismatched events and use the server clock.
- Store a versioned Mongo document per event for this scale. Denis exposes read(eventId) and update(eventId, expectedRevision, change) using an atomic version check. Recheck role and invariants before each write. Return revision on success. On 409 reload and explain the change. No partial writes.
- Changes carry expectedRevision. Errors return code, message and optional row/field with no contact data. Use 400 for invalid input, 401 for no login, 403 for denied access and 404 for hidden or missing resources. Never serialize the internal document.

### Import • Ion to Mihai
- POST E/preview accepts multipart volunteers and shifts. Return previewId, revision, counts, merged people, shifts and row issues. POST E/import takes previewId, expectedRevision and corrections. Bind previews to event, organizer and expiry. Discard stale previews.
- Use stable personId, displayName, preferredPost and windows[{day,start,end}]. Keep contacts, age, notes, original rows and review history organizer-only. Shift fields are shiftId, day, start, end, post, min, max. Use SAT or SUN and local HH:mm. Example T01, SAT, 08:00, 12:00, Înregistrare, 6, 10.
- Preserve IDs on retry. Reject destructive reimports with existing assignments or marks until explicitly reconciled. Retrying identical data must leave the same people and hours. A preview must never change the live schedule. Liviu wires F/intake/intake.ts, F/attendance/attendance.ts and F/mine/mine.ts.

## Connect the five features
Use these names in stubs until the first integrated run. Each owner supplies one success and one failure example in their PR. Use E = /api/v1/events/{eventId}/shifts. Keep shapes stable once another teammate starts using them.

### Scheduling • Mihai to Liviu
- GET E/plan returns revision, shifts, people with safe labels and windows, assignments and per-shift assigned, min, max and missing. Assignment fields are assignmentId, shiftId and personId. POST E/assign fills vacancies without moving locked or marked assignments.
- PATCH E/plan takes expectedRevision, action ADD, REMOVE or REPLACE, shiftId, personId and optional assignmentId. Use GET E/candidates?shiftId=T01 for eligible choices. Reject double booking, overflow and edits that erase attendance. Return the refreshed plan after a write.

### Attendance • Iustin to Mihai
- GET E/roster without a filter lists allowed shifts. GET E/roster?shiftId=T01 returns only allowed shifts, assignmentId, safe name, status, arrival, minutes and revision. GET E/mine resolves the logged-in volunteer and returns only their shifts and minutes. Never accept a volunteer ID as proof of identity.
- PUT E/attendance/{assignmentId} accepts expectedRevision, status and optional arrival. Example LATE at 09:15 for 09:00–12:00 yields 165 minutes after finish. Return the row, revision and total within the caller’s scope. Allow PENDING to undo a mark. Iustin owns the single workedMinutes function used for all totals.
- PENDING has no credit. PRESENT starts at shift start. LATE requires a valid local arrival. ABSENT earns zero. Clamp elapsed time to the shift and now. Confirm scoring expectations for future shifts, partial hours and late arrivals with mentors.

### Publication • Mihai to Liviu
- POST E/publish snapshots the plan and returns slug, publishedAt and revision. GET /api/v1/public/schedules/{slug} returns title, days, shifts with times, post, safe labels, assigned, min, max, missing and one aggregate workedMinutes. No personal status or contact fields.
- Show scheduled coverage separately from worked time. Recompute the aggregate using published assignment IDs on refresh after check-in. Preserve marked rows. Show unpublished edits to organizers and require republish for plan changes. Test anonymous access in a fresh browser.

## Technical scorecard • 50 points
Mentors test the running product with their CSV. Record pass, fail or untested for each item against a commit. Never count planned work. The technical score breaks ties.

### Import and assignment • 20
- Ion • 2 CSV, 4 duplicate merge, 4 availability. Show both uploads, an OR match, a three-row chain, intervals and manual review. Supplied volunteer data has 150 rows, 90 singletons and 30 pairs after contact normalization. Expect 120 identities, not 120 guaranteed assignments.
- Mihai • 4 availability, 3 minimum and maximum, 3 warnings. Show all 14 shifts, 83 minimum seats and 132 maximum seats. This is 326–518 scheduled person-hours at the two bounds. T14 lasts three hours. Prove an impossible minimum stays visible and overflow is rejected.

### Attendance, privacy and publication • 22
- Iustin • 4 phone check-in, 4 correct hours. Use three statuses, correct one mark and repeat the request. Check individual totals and the same aggregate on the public page.
- Denis • 3 roles, 5 server privacy. Demonstrate a scoped coordinator, organizer and volunteer. Inspect raw API responses, including another event, nested GraphQL and error payloads. No phone, email or age for non-organizers.
- Mihai and Liviu • 2 named shift rosters, 2 coverage, 2 total hours. Open the anonymous URL, verify zero-coverage shifts and compare the total with actual attendance.

### Reliability • 8
- Denis and Liviu • 2 startup, 2 mobile. Fresh checkout, Docker running, docker compose up --build --wait. Verify http://localhost:4200 and python local/smoke.py. Test a real phone and a 360 px viewport. Loopback alone is unreachable from another device.
- All five • 2 messy data, 2 code and README. Repeat with missing contacts, quoted separators, invalid hours and a stale edit. Include exact commands, data assumptions, role instructions and safe recovery. Attach sanitized evidence from the final commit.
- Before submission, verify private visibility, accepted mentor and jury access, genuine commits from every member on the submitted branch, repository link and the complete README beginning with a two or three sentence description.

## Jury rehearsal • 50 points
Use a separate synthetic event for the live story. Lead with an organizer facing a last-minute gap. Rehearse the track-specific five-minute demo and three minutes of questions within the approximate ten-minute slot.

### Set up one reproducible story
- Use fixtures/signup.csv. Set Saturday morning to 09:00–12:00 for this rehearsal only. Ion supplies a synthetic CSV using the ture.csv header. Prepare registration 09:00–10:00 min/max 1 and hall 09:00–12:00 min/max 2. Alex spans three rows. Sam can only do the short shift. Rae and Alex cover hall. Kim and Pat need review.
- Use a separate prepared copy with a third overlapping post min/max 1. Show the shortage there, then return to the two-shift event before recording attendance. Use completed dates. Keep a second clean synthetic event, warm containers and a backup device available.

### Live sequence • presentation 10
- 0:00–0:55 • Ion imports both files, explains one merge and corrects a flagged row in preview. Leave the rehearsal cohort unchanged.
- 0:55–1:55 • Mihai runs assignment, shows why the third post is short and demonstrates that a conflicting edit fails. Liviu publishes the two-shift schedule.
- 1:55–3:05 • Iustin uses the phone. Sam present, Alex late at 09:15, Rae absent gives 225 minutes. Correct Rae to present. The total becomes 405 minutes, even after a retry.
- 3:05–4:05 • Denis shows a sanitized coordinator response and a denied action. Liviu opens the anonymous schedule, verifies 1/1 and 2/2 coverage and reconciles 6 h 45 min.
- 4:05–5:00 • Liviu shows a valid replacement on an unmarked example and closes with the organizer's outcome. If swaps are unfinished, show the working review queue. Use one narrator and prepared tabs.

### What earns the other 40
- Usefulness 12 • Show a real staffing decision and recovery. Ease 12 • Time an unfamiliar user finding and marking a volunteer. Visuals 8 • Read labels from the back of the room and check phone contrast. Extras 8 • Prefer a working replacement with conflict checks and a useful export over multiple unfinished features.
- Q&A owners answer on identity merging, impossible coverage, data privacy, attendance math and mobile recovery. Disclose unresolved assumptions and pre-existing work.
