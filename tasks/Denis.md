# Denis • Platform and permissions

## Make one clean startup possible
Branch feat/platform-access • Reviewer Mihai. Own the shared server interfaces, event access, build and final README. Your first handoff unlocks every integration.

### D1 • Verify the merged backend first
- Start a separate fix/platform-sources PR. At 6dee51c compare backend/src/main/kotlin/com/project/volunteer with com/portocale/volunteer and both test roots. The 74 matching pairs include Application.kt and ApplicationTests.kt. Check again after fetching. Preserve any newer differences.
- Run cd backend then .\gradlew.bat test bootJar on Windows with JDK 21. Capture any first error. Agree with Mihai on one source tree, preferably com/portocale to match package declarations. Fix the duplication once and re-run. Avoid unrelated renames.
- From the root run docker compose up --build --wait, docker compose ps and python local/smoke.py. Verify the four existing logins, Keycloak redirects and anonymous GraphQL behavior. Report commit, results and any blocker before others integrate.

### D2 • Give everyone the same event
- Own compose.yaml, local/, keycloak/, backend Gradle, existing server config, security, shared models and shifts/core plus shifts/access. Keep feature subfolders with their owners. Agree on Ion’s CSV library early and add the dependency yourself if needed.
- Provide the playbook's event document, versioned update and role checks. Define typed person, window, shift, assignment, mark and publication records. Keep private fields out of wire models. Supply a fake store for isolated tests. Do not require a Mongo replica set.
- Seed a completed weekend and a second isolated event under the local profile. Use stable IDs and explicit event membership. Map the owning NGO to organizer, a designated demo account to coordinator for named shifts, and a linked volunteer to their own personId. Never grant access to every moderator by default.
- Hand Liviu GET E/context and the demo event ID. Provide an explicit local mapping from the synthetic volunteer account to the Sam fixture after import. Never link a real identity by display name alone. Give Ion, Mihai and Iustin one sample state and the stale-write response. Let each feature implement its own business rules.

## Prove access boundaries
Target 8 role and privacy points, the 2 startup points and shared stability points. Show the raw server responses and a fresh launch. Existing authentication alone does not demonstrate event authorization.

### D3 • Enforce the roles on the server
- Review config/SecurityConfig.kt, config/jwt/Principal.kt and users/controller/UserGraphQlController.kt. Allow only GET on the exact published schedule path anonymously for the new API. Keep /api/v1/events protected. Check subject, event and assignment on every read and write.
- Organizer can import, assign, see contacts and publish their event. Coordinator can read assigned rosters and record attendance there. Volunteer can only read their linked shifts. Provide authorized organizer attendance recovery. Default to denial for unlinked users, other events and unknown roles.
- Exercise getAllUsers, getUserById, getCurrentUser, event contacts and nested enrollment responses. Verify serializers, error details, files and exported data never expose imported private fields. Keep the Keycloak internal service flow working. Coordinate any schema changes with Liviu before editing.

### D4 • Leave evidence the judges can repeat
- Add role tests for anonymous, organizer, assigned coordinator, another coordinator and volunteer. Try a different event and assignment. Assert 401/403 or safe 404, unchanged data and absence of phone, email, age and notes in restricted payloads. Verify authorized reads still work.
- Test two writers with the same revision. Only one mutation should commit. Reload on conflict and ensure the second user can retry safely. Verify local/smoke.py and an end-to-end synthetic run after all merges.
- The stack binds 4200 and 8080 to loopback. For a physical Android demo, use USB reverse forwarding for both ports with an authorized test device using localhost. Test login, refresh and logout. Keep database, Mailpit and demo credentials off public networks.

### D5 • Release handoff
- Update README with verified startup, prerequisites, demo accounts, role mapping, import rules, reset via a fresh event, phone instructions, tests, credits and limitations. Preserve the short opening. No destructive reset. Give Liviu a clean-checkout result and a redacted API example for minute three.
- Cut infrastructure extras first. Keep one-command startup, event scoping and private-data checks mandatory.
