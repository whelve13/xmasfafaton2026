# Agent instructions

Shared by Codex (reads this file) and Claude Code (`CLAUDE.md` imports it). Put rules here, not in `CLAUDE.md`, so both agents follow the same ones.

## Project

Volunteer is a hackathon monorepo (xmasfafaton2026) for an event and volunteer-enrollment portal. NGOs create events, moderators review them, volunteers browse and enroll. The planned next feature is shift planning with CSV import, assignment, attendance and a public schedule; `README.md` has the scoring plan and the rehearsal data in `fixtures/signup.csv`.

| Directory | What it is |
|---|---|
| `backend/` | Spring Boot 4, Kotlin 2.3, GraphQL (public and private schemas), MongoDB. Code is under `src/main/kotlin/com/project/volunteer/`, one package per feature: `event`, `enrollment`, `users`, `twoFactor`, `notification`, `storage`, `qr`, `config`. |
| `frontend/` | Angular 21 with Apollo, built with pnpm 10 and Node 24. Source in `src/app` (`pages`, `service`, `core`, `common`, `config`). GraphQL clients are generated, never hand-edited. |
| `keycloak/` | Keycloak 26 Kotlin provider (user storage that asks the backend, custom authenticators) and the `volunteer` login theme in `themes/`. |
| `local/` | `volunteer-realm.json` (local Keycloak realm) and `smoke.py` (end-to-end check). |
| `compose.yaml` | Local stack: Nginx + Angular on 4200, Spring, Keycloak on 8080, MongoDB 7, Mailpit on 8025. |

## Build, run and test

Everything runs through Docker; no host JDK or Node is needed.

```sh
docker compose up --build --wait      # start the whole stack, open http://localhost:4200
python3 local/smoke.py                # end-to-end check for all four demo roles
docker compose logs --tail=100 backend keycloak
docker compose down
```

Use `localhost`, not `127.0.0.1`, because Keycloak checks the redirect origin. Demo logins and the full local setup are in `README.md`. After editing `local/volunteer-realm.json`, run `docker compose up -d --force-recreate --wait keycloak frontend`.

Per part, when working outside Docker:

- Backend (`cd backend`): `./gradlew test`, `./gradlew detekt`, `./gradlew bootJar`. Backend GraphQL schemas in `src/main/resources/graphql` are the source of truth for the API.
- Frontend (`cd frontend`): `pnpm install --frozen-lockfile`, `pnpm codegen` (run it after any schema change), `pnpm start` (port 4201, proxies to the Compose stack), `pnpm lint`, `pnpm test`.
- Keycloak (`cd keycloak`): `./gradlew shadowJar`.

Run the relevant test and lint commands before calling a change done, and say plainly if you could not run them.

## Conventions

- Match the style of the surrounding code. Backend follows detekt; frontend follows `frontend/eslint.config.mjs` and `frontend/.prettierrc`.
- Keep GraphQL operations in `frontend` and regenerate clients with `pnpm codegen` rather than editing generated files.
- Authorization lives in the backend resolvers (`@PreAuthorize`); never rely on the frontend to hide data.
- Use synthetic data only. Never commit secrets, `.env` files, Google credential files or tokens; the local demo password is the only credential that belongs in the repo.
- Upstream git rules are in `backend/CONTRIBUTING.md` (branches `type/VOL-XXXX-short-description`, commits `[VOL-XXXX] Message`, pull requests with squash merge). Follow them when the user asks for a branch or PR.

## Working together

- Every agent on the team (Codex, Claude, Gemini or Antigravity) follows this file; `GEMINI.md` and `CLAUDE.md` only point here. Do not duplicate rules in them.
- `COORDINATION.md` is the shared, append-only log between teammates and their agents. Read it before starting. Append a line (`YYYY-MM-DD HH:MM | from | to | REQUEST/CONTRACT/BLOCKER/DECISION/DONE | message`) when your work touches another teammate's area, and never rewrite earlier lines. It is the source of truth for cross-area requests and contracts.
- `GEMINI.md` mentions a `TEAM.md` listing each teammate's area. It does not exist yet; if you find it, stay inside your teammate's area.
- Codex and Claude both work in this checkout. Run `git status` before editing and never overwrite or revert uncommitted changes you did not make.
- Do not run `git add`, `git commit` or `git push` unless the user asks. Prepare the change and give the user the exact commands.
- Never add AI attribution to commits or pull requests: no `Co-Authored-By` trailers and no "Generated with" lines for Claude, Codex or any other assistant.
- Git hooks rebuild the graph after each commit and checkout, and `.gitattributes` merges `graphify-out/graph.json` with the graphify merge driver.

## graphify

This project has a knowledge graph at `graphify-out/` with god nodes, community structure, and cross-file relationships.

When the user types `/graphify`, use the installed graphify skill or instructions before doing anything else.

Rules:
- For codebase questions, first run `graphify query "<question>"` when `graphify-out/graph.json` exists. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. These return a scoped subgraph, usually much smaller than `GRAPH_REPORT.md` or raw grep output.
- Dirty `graphify-out/` files are expected after hooks or incremental updates; dirty graph files are not a reason to skip graphify. Only skip graphify if the task is about stale or incorrect graph output, or the user explicitly says not to use it.
- If `graphify-out/wiki/index.md` exists, use it for broad navigation instead of raw source browsing.
- Read `graphify-out/GRAPH_REPORT.md` only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
