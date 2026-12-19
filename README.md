# xmasfafaton2026 · Volunteer · local development

Install Docker Desktop or Docker Engine with Compose v2 and BuildKit. Start Docker, open a terminal in this directory and run.

```sh
docker compose up --build --wait
```

Open **[Volunteer](http://localhost:4200)** and sign in. Use `localhost` consistently because Keycloak checks the redirect origin. The first build downloads JVM and Node dependencies and can take several minutes. Subsequent starts reuse Docker layers. No host JDK, Node, database, cloud account or .env file required.

| Local login | Existing application role |
|---|---|
| ngo@example.test | NGO, create and edit events |
| moderator@example.test | Moderator, review events |
| volunteer@example.test | Volunteer, browse and enroll |
| admin@example.test | Backend administrator |

All four synthetic users start with the development password `Volunteer123!`. Use **NGO** to try creating an event. New sign-ups and password resets send mail to [Mailpit](http://localhost:8025). This inbox is local and ephemeral. Use synthetic data only. This stack binds to loopback, uses HTTP and known demo credentials, and is unsuitable for public deployment.

## Verify and operate

```sh
docker compose ps
python3 local/smoke.py
docker compose logs --tail=100 backend keycloak
docker compose down
```

The optional smoke test uses Python 3's standard library. It checks the Angular shell, Mailpit, public GraphQL, anonymous rejection and the Keycloak authorization code flow with PKCE for all four accounts. It checks each identity through the private GraphQL API. If you change a demo password the corresponding test will fail.

MongoDB (including uploaded files, which live in GridFS) persists in a named volume after `down`. The local Spring profile seeds missing accounts only. Keycloak imports `local/volunteer-realm.json` on fresh container creation and delegates credentials to Spring. After editing the realm run `docker compose up -d --force-recreate --wait keycloak frontend`. Existing sessions will expire. To stop without removing containers use `docker compose stop`.

## How the services connect

- Nginx serves Angular on port 4200 and forwards /graphql, /graphql/public and /api to Spring on the Compose network. Only bearer credentials pass through the browser proxy.
- Keycloak on port 8080 uses the custom provider, login theme and flow. Spring validates the browser issuer and fetches signing keys over the internal network. No admin console account is required.
- Spring uses MongoDB 7.0, MongoDB GridFS for uploaded files and Mailpit SMTP. MongoDB 8 refused to start on the Docker Desktop Linux kernel used for development. MongoDB, SMTP and Spring ports stay internal.
- To override the internal provider password set VOLUNTEER_SERVICE_PASSWORD before startup. Compose supplies the same value to both services.
- For frontend live reload with the stack running, install Node 24 and pnpm 10, then run `pnpm install --frozen-lockfile`, `pnpm codegen` and `pnpm start` in frontend. Open http://localhost:4201. The dev server proxies requests to the Compose frontend. Production and test environment files still reference hosted systems.

## Source snapshots

| Directory | Upstream snapshot | Responsibility |
|---|---|---|
| backend | [Volunteer_BE](https://github.com/VolunteerPortocale/Volunteer_BE/tree/3ed53b12ea84e46ccbf90d3458713c62dacefa5a) | Spring Boot 4, Kotlin, GraphQL, MongoDB |
| frontend | [Volunteer_FE](https://github.com/VolunteerPortocale/Volunteer_FE/tree/7beeb6a6f843247596e36ddbd64fa104f5071838) | Angular 21, Apollo, QR scanner |
| keycloak | [Volunteer_KC](https://github.com/VolunteerPortocale/Volunteer_KC/tree/1a85861086389ad74d89aa5423d009d2b51c6978) | Keycloak 26.7.3, Kotlin provider and theme |

The monorepo began with fresh history. Google credential files and stored tokens were excluded. Rotate any exposed upstream credentials before release. Angular code generation reads the backend schemas directly and keeps operations in frontend. The Docker build regenerates the clients before compiling. The nested backend CI workflow still needs adapting for a repository-wide pipeline.

## Hackathon scope

The app handles events and enrollment plus the shift workflow: CSV import, assignment, attendance and check-in, a public schedule, replacements and volunteer shift swaps. Event drafts, pending and rejected events are visible only to their owner, moderators and admins. Everyone else sees published events, and public event queries leave out organizer contacts. Only the event's own NGO or an admin may upload or delete its files.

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

## Run the whole demo with one command

With the stack running (`docker compose up --build --wait`), this runs the judged story against the real backend with real Keycloak logins for all four roles. It uses only Python 3's standard library and creates new events every time, so it can be repeated and never erases other data.

```sh
python3 local/demo.py
```

| Option | Effect |
|---|---|
| `--only story` or `--only messy` | Run one half |
| `--pause` | Wait for Enter between steps, for a live presentation |
| `DEMO_APP`, `DEMO_KEYCLOAK` | Environment variables for a stack on other ports (defaults `http://localhost:4200`, `http://localhost:8080`) |

The output is a narrated list of ticks. It exits with 0 when every check passes. It covers:

1. The NGO creates an event and the moderator approves it.
2. Import of `fixtures/signup.csv` with `fixtures/intake/demo.csv`: seven rows, Alex's three rows merged on email and phone, Sam and Rae kept apart, availability parsed, Kim and Pat flagged for review, and a second import that adds nobody.
3. Plan generation: Sam on Registration, Alex and Rae on the Hall, nothing missing.
4. A third concurrent shift shows one uncovered shift with the reason. Removing it restores coverage.
5. The NGO makes `moderator@example.test` coordinator of this event and links `volunteer@example.test` to Sam.
6. The coordinator checks in: Sam present by scanning his QR code (60 min), Alex late at 09:15 (165 min), Rae absent (0 min). Total 3 h 45 min.
7. The organizer publishes. The signed-out public schedule shows coverage per shift and the total hours.
8. Rae is corrected to present, twice (a retry changes nothing). The public total becomes 6 h 45 min.
9. The hours CSV export.
10. Permissions: only the organizer sees email, phone and age. The coordinator and the volunteer receive no contact fields. Writes and reads outside their rights, other events and anonymous calls are refused with 401 or 403.

**Messy data.** The second half first saves a good roster, then sends a BOM file with CRLF and blank rows, Windows-1252 bytes, odd availability text, broken and unterminated rows, formula cells, an empty file, header-only and wrong-header files, binary noise, an oversized file, bad shift files and a non-upload request. Every answer must be below 500 with a readable `{code, message}`. The good roster must be unchanged afterwards. It ends with a deterministic synthetic sheet of 150 rows with duplicates, blanks and mixed availability. Importer messages are in Romanian and the planner's in English. Files that are not valid UTF-8 are refused with a clear message instead of being guessed.

Run it on a second stack without touching the one on port 4200 by giving Compose another project name and ports, then set `DEMO_APP` and `DEMO_KEYCLOAK`. The Keycloak address must also be set in `KC_HOSTNAME` and `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI`, and the app port must be 4200 or 4201 because of the realm's redirect list.

## Reset between rehearsals

`python3 local/demo.py` creates new events each run, so it never needs a reset. To go back to a clean stack with only the four demo accounts:

```sh
docker compose down -v
docker compose up --build --wait
python3 local/smoke.py
```

`down -v` also deletes the database and uploaded files, so use it only on the local stack. To keep your data and only restart the services use `docker compose restart backend`. Expected results for the rehearsal sheet are above (3 h 45 min, then 6 h 45 min after correcting Rae).

## Five-minute demo

- 0:00–1:00 Import and explain the three-row merge and flagged rows.
- 1:00–2:00 Assign shifts and show why a gap remains.
- 2:00–3:15 Check in on a phone and correct a mistake.
- 3:15–4:15 Open the public schedule and reconcile hours. Show a coordinator response without private fields.
- 4:15–5:00 Show one useful extra, ideally a conflict-free replacement after an absence. Leave three minutes for questions.

Usefulness and ease carry 24 jury points, presentation 10, mobile design 8 and extras 8. Rehearse manual check-in before adding QR. The existing scanner confirms event enrollment only.
