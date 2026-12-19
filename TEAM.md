# Volunteer • Team assignments

Read [AGENTS.md](AGENTS.md), [the decision log](COORDINATION.md) and [the shared playbook](tasks/Playbook.md), then open your name. The split is proposed for review. Claim your branch and confirm your interfaces before integrating.

| Member | Branch | Exclusive feature paths | Review by |
|---|---|---|---|
| [Liviu](tasks/Liviu.md) · LiviuTurcan | feat/ui-schedule | F/board, F/public, F/shared, Angular shell, routes, navigation, shared client, styles, translations and frontend dependencies | Iustin |
| [Denis](tasks/Denis.md) · denis2224-dev | feat/platform-access | B/core, B/access, existing backend and security, Gradle, Compose, local, keycloak, smoke tests, README | Mihai |
| [Ion](tasks/Ion.md) · itsjohnyoff | feat/import-preview | B/intake, F/intake, fixtures/intake | Mihai |
| [Mihai](tasks/Mihai.md) · mihu19 | feat/planning-coverage | B/planning, B/publication, fixtures/planning | Ion |
| [Iustin](tasks/Iustin.md) · confirm GitHub login | feat/attendance-phone | B/attendance, F/attendance, F/mine, fixtures/attendance | Denis |

- B = `backend/src/main/kotlin/com/portocale/volunteer/shifts`. Use the matching subfolder under `src/test/kotlin` for tests. Keep the Kotlin package under `com.portocale.volunteer`. Denis verifies the duplicate source tree first.
- F = `frontend/src/app/pages/shifts`. Put component tests, templates and styles next to their feature. Each feature owns its DTO mapping. Liviu owns shared client types and all files outside feature directories in frontend.
- Denis alone maintains shared server types, role checks, build files and infrastructure. Liviu alone maintains TEAM, COORDINATION and shared planning docs after review. Each person owns their own task sheet. Keep generated Apollo files untouched.
- Request shared changes in the PR with owner, file, reason and example payload. Liviu records the agreement before the named owner edits. Do not commit to another person's branch.
- If the root agent Markdown files already exist locally as ignored files, back up personal edits outside the repo before pulling. The team version now tracks those five files.

Start from updated main after the planning PR merges. For early access use `git fetch origin feat/team-hackathon-briefs` then `git show FETCH_HEAD:tasks/Playbook.md`. Each teammate creates their own branch and commits their own work.
