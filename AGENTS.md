# AGENTS.md — Shared rules for every AI agent on this project

This file is the single source of truth for **all** coding agents (Claude Code, Codex, Gemini / Antigravity, others).
`CLAUDE.md` and `GEMINI.md` only point here. If you change a rule, change it **here**, nowhere else.

The team has 5 people. Each person may use a different agent/model. These rules keep everyone compatible.

## 1. Project

Hackathon product: **a web app for organizing event volunteers** — from the sign-up list to work shifts,
phone check-in and a public shift schedule. Deliverables: repository link, README with the start command, 5-minute live demo (+3 min Q&A).

Requirements (the mentors test these with the same CSV for every team, only what *works* scores):
1. **Import & duplicates (10p):** import CSV (`voluntari.csv`), merge duplicates (same email OR phone, normalise `+373 69 502 816` / `069502816` / `+37369502816`), parse free-text availability ("sâmbătă dimineața", "ambele zile", "sâmbătă 12:00 - 20:00", "duminică toată ziua") into concrete hours.
2. **Shift assignment (10p):** place volunteers on shifts (`ture.csv`) using availability, respect each shift's min/max, flag uncovered shifts.
3. **Check-in & hours (8p):** present / late / absent from a phone; hours worked computed automatically.
4. **Roles & personal data (8p):** organizer, coordinator, volunteer. Phone, email, age visible to organizers only — **enforced on the server (API), not just hidden in the UI**.
5. **Published schedule (6p):** public page: shifts with volunteers, coverage per shift, total volunteer hours.
6. **Mobile & startup (4p):** comfortable on a phone; starts with **one command** documented in README.
7. **Stability & code (4p):** never crash on incomplete/messy data; readable code, clear README.

Jury (50p): real-world usefulness 12, ease of use 12, demo 10, visual design 8, originality/extras 8 (QR check-in, notifications, export, quick swaps).
Tie-break: more technical points. We are judged on the product, not on individuals.

Competition rules that affect how we work: private GitHub repo with mentors/jury as collaborators, **commits from ALL 5 members**, README starting with a 2–3 sentence description, code quality and GitHub activity are evaluated.

Read [TEAM.md](TEAM.md) and [the playbook](tasks/Playbook.md) before starting. Use the brief for the named human teammate. Model choice does not determine ownership.

The supplied CSVs are local inputs. Keep them out of commits, logs, screenshots and agent reports. Use the tracked synthetic `fixtures/signup.csv` and synthetic cases for CI. The real test CSV may be messier.

## 2. Understand the project first: use graphify

Everyone uses **graphify** so all agents share the same map of the code.

- Install once per machine: `uv tool install graphifyy` (or `pipx install graphifyy`), then register it for your agent:
  - Claude Code: `graphify install`
  - Codex: `graphify install --platform codex` (invoke as `$graphify`)
  - Gemini CLI: `graphify install --platform gemini`
  - Antigravity: `graphify antigravity install`
- Before searching or editing broadly, **read `graphify-out/GRAPH_REPORT.md`** and query the graph (`graphify query "..."`, `graphify explain "X"`, `graphify path "A" "B"`) instead of grepping the whole repo.
- After you finish a change (or after `git pull`), refresh it: `graphify update .`. Optionally `graphify hook install` to rebuild on commit.
- `graphify-out/` is shared context: do not hand-edit it. Commit `GRAPH_REPORT.md` only if the team agrees; otherwise leave it out of commits (see `.gitignore`).
- If graphify is not available, say so and fall back to reading `README.md` and this file; do not invent project structure.

## 3. Stay in your lane (very important)

- You work **for one teammate**, inside **that teammate's area** (listed in `TEAM.md`). Do not edit files owned by another teammate or their agent.
- Need a change in someone else's area? **Do not make it.** Send Liviu a short request for `COORDINATION.md` (who, what, why, which file) and tell your user.
- Shared/contract files (API schema, DB models, shared types, CSV formats, this file, README, CI) change only after the team agrees; announce the change in `COORDINATION.md` first.
- Never rewrite, reformat or "clean up" code you were not asked to touch. No drive-by refactors, no mass renames, no dependency upgrades without agreement.
- Never overwrite someone else's uncommitted work. If the working tree has changes you did not make, stop and ask your user.

## 4. Working together (git etiquette)

- One short-lived branch per task: `feat/<area>-<topic>`, `fix/<area>-<topic>`. **Never commit directly to `main`.** Open a PR; at least one teammate reviews.
- Pull/rebase before you start and before you push. Small, frequent commits with clear messages (imperative, English, e.g. `Add duplicate merge by phone`).
- **Never** force-push, rewrite history, delete branches or files that are not yours, or `git reset --hard` shared work.
- Commit under your user's own git identity so all 5 members have visible commits. Do not commit as someone else.
- Do not commit secrets, `.env`, tokens or credentials. Use `.env.example`.
- Do not run destructive commands (drop databases, delete data, `rm -rf`) outside your own scratch/test data without asking.

## 5. Coordination protocol between agents

- `TEAM.md` lists the owners. Read `COORDINATION.md` for decisions. Submit cross-owner requests as PR comments to Liviu, who appends them to the shared log before changes start. Keep each feature's progress and evidence in its own PR.
- API/data contract first: agree on shapes in `COORDINATION.md` (or the schema file) before two areas build against each other.
- Keep one source of truth per thing (one CSV parser, one availability parser, one phone normaliser). Reuse, don't duplicate.
- If instructions from your user conflict with this file, tell the user and ask; don't silently pick.
- If something is ambiguous, ask your user instead of guessing — and say which reading you chose if you proceed.

## 6. Engineering rules (they map to the score)

- **Server-side authorization:** every endpoint that returns phone/email/age checks the caller's role. Non-organizers get those fields omitted/null from the API itself. Add a test.
- **Robust input:** never crash on missing cells, odd encodings (BOM, `;` vs `,`), blank phones, unknown shift names, weird availability. Report problems in plain language ("row 12: could not read availability"), keep importing the rest.
- **Deterministic and testable logic:** duplicate merge, availability parsing, assignment and hours calculation are pure functions with unit tests using `voluntari.csv` / `ture.csv`.
- **One command start:** the app must start with a single documented command (e.g. `docker compose up` or `npm start`) with seed/demo data ready. Keep README start instructions always correct.
- **Mobile first:** big tap targets, readable text, check-in doable in seconds.
- Readable code over clever code. Small functions, clear names, comments only where intent is not obvious.
- Run the tests and the app before saying something works. Report failures honestly; do not claim untested things work.

## 7. Language

Code, commits, identifiers: English. UI text: Romanian (optionally switchable). Talk to your user in the language they use.
