# Volunteer shift planner · hackathon preparation

Local source baseline. The original app handles events and enrollment. The shift workflow below is a development plan. The stack has no working one-command launcher yet. The local Angular environment still targets hosted services. Use synthetic data only after isolating a local stack.

| Directory | Upstream snapshot | Responsibility |
|---|---|---|
| backend | [Volunteer_BE](https://github.com/VolunteerPortocale/Volunteer_BE/tree/3ed53b12ea84e46ccbf90d3458713c62dacefa5a) | Spring Boot 4, Kotlin, GraphQL, MongoDB |
| frontend | [Volunteer_FE](https://github.com/VolunteerPortocale/Volunteer_FE/tree/7beeb6a6f843247596e36ddbd64fa104f5071838) | Angular 21, Apollo, QR scanner |
| keycloak | [Volunteer_KC](https://github.com/VolunteerPortocale/Volunteer_KC/tree/1a85861086389ad74d89aa5423d009d2b51c6978) | Keycloak 26.7.3, Kotlin provider and theme |

This import starts fresh history. Keep upstream attribution and confirm redistribution rights before publishing. Google client credentials and stored tokens were excluded. Revoke and replace any exposed credentials upstream. Passwords in application.yml now require environment variables, including LOCAL_ACCOUNT_1_PASSWORD through LOCAL_ACCOUNT_4_PASSWORD. Remove unused demo accounts before deployment. Drive still expects mounted files at runtime. The nested backend workflow needs moving and adapting before GitHub Actions will run it.

## First integration milestone

1. Make a local Spring profile with local MongoDB, a file storage stub and outbound mail and reminders disabled. GoogleDriveConfiguration currently opens credentials at bean creation. Replace the dependent storage service too. Seed an event and three event memberships. Keep imported signups separate from login accounts.
2. Use a reverse proxy for the Angular app, /api, /graphql and /graphql/public. Give the phone and server a consistent reachable Keycloak issuer. Import a local realm, client, redirects, role mappings and provider. Keycloak calls the backend for password checks via KC_BACKEND_URL and service credentials. Avoid circular readiness waits. If time is short, use isolated local demo accounts with server sessions and the same permission checks. Never accept a role from a request header.
3. Target `docker compose up --build` from a clean clone. Verify readiness, login and refresh on a second device. Keep manual check-in available if camera access fails. Document demo credentials for synthetic accounts only.
4. Run `pnpm install --frozen-lockfile` and `pnpm codegen` from frontend with pnpm installed. The three codegen configs now read the backend schema directly. Operations stay in frontend. Regenerate and build before merging. The original frontend private schema repeated getFilteredEvents. Generated clients came from upstream and have not been rebuilt.

## Technical acceptance plan

The supplied deck gives 50 technical points and uses these points to break ties. Mentors bring their own CSV. Confirm headers, time windows, language, time zone and hour rules with them.

| Points | What to implement and demonstrate |
|---|---|
| 10 import | Preview quoted CSV, BOM, blanks and row errors. Normalize nonempty email and phone keys with a stated country rule. Union rows sharing either key transitively. Retain conflicting fields for review. Parse day names and explicit ranges into event-local intervals. Preview ambiguous phrases and support corrections. Reimport without adding people. |
| 10 assignment | Give each shift start, end, minimum and maximum. Require full availability and no overlap. Fill minima across shifts before optional places. Try scarce candidates first and backtrack to repair dead ends. Enforce capacity on manual edits too. Show missing seats and eligible replacements. |
| 8 check-in | Store one record per assignment with status and actual arrival. Present defaults to start, late requires a time, absent earns zero. For finished shifts clamp worked minutes to the shift bounds, use actual departure if collected and sum before rounding. For live shifts cap at now. Unmarked stays pending. Corrections replace the previous contribution. |
| 8 permissions | Organizer manages event and private data. Assigned coordinator reads a minimal roster and edits attendance. Volunteer sees own assignments. Check membership per event on every resolver. Restrict getUserById and review getCurrentUser and public event contacts. Test forbidden fields directly in responses, including nested queries, errors and other events. |
| 6 publication | Publish an explicit snapshot of shifts and safe display names. Show assigned/min/max, shortage and actual hours. Keep attendance statuses private. Track scheduled coverage separately from turnout. |
| 4 mobile and startup | Test clean boot and a narrow phone viewport. Use searchable rows, large labeled buttons, undo and pending/error states. |
| 4 stability and code | Test malformed imports, duplicate retries, overlapping assignments, simultaneous last-seat edits and repeated taps. Put expected results and reset instructions in the final README. |

## Rehearsal with fixtures/signup.csv

This is synthetic. Assume Saturday morning means 09:00–12:00. Seven rows should yield three schedulable people, one unknown availability and one missing identity for review. Alex spans three rows via two different keys. Sam and Rae have blank phones and must remain separate.

Create registration 09:00–10:00 min 1 max 1 and hall 09:00–12:00 min 2 max 2. Sam must take registration so Alex and Rae can cover hall. Add a third overlapping shift min 1 max 1 to show a real shortage, then remove it. For completed shifts mark Sam present, Alex late at 09:15 and Rae absent. Expect 60 + 165 + 0 = 225 minutes (3 h 45 min). Correct Rae to present and expect 6 h 45 min even after a retry.

## Five-minute demo

- 0:00–1:00 Import and explain the three-row merge and flagged rows.
- 1:00–2:00 Assign shifts and show why a gap remains.
- 2:00–3:15 Check in on a phone and correct a mistake.
- 3:15–4:15 Open the public schedule and reconcile hours. Show a coordinator response without private fields.
- 4:15–5:00 Show one useful extra, ideally a conflict-free replacement after an absence. Leave three minutes for questions.

Usefulness and ease carry 24 jury points, presentation 10, mobile design 8 and extras 8. Rehearse manual check-in before adding QR. The existing scanner confirms event enrollment only.
