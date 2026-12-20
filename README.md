# Cluster

Volunteering marketplace and end-to-end event-operations platform.

![Angular 21](https://img.shields.io/badge/Angular-21-dd0031?style=flat-square&logo=angular&logoColor=white)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.1.1-6db33f?style=flat-square&logo=springboot&logoColor=white)
![Kotlin 2.3](https://img.shields.io/badge/Kotlin-2.3.21-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![MongoDB 7](https://img.shields.io/badge/MongoDB-7.0-47a248?style=flat-square&logo=mongodb&logoColor=white)
![Keycloak 26](https://img.shields.io/badge/Keycloak-26.7.3-4d4d4d?style=flat-square&logo=keycloak&logoColor=white)
![i18n RO/EN/RU](https://img.shields.io/badge/i18n-RO%20%7C%20EN%20%7C%20RU-0067cc?style=flat-square)

Cluster connects volunteers with civic and NGO events while giving organizers a single operational pipeline from Portal and CSV volunteer intake to automated shift scheduling, published schedules, live QR check-in, and verified hours export. Built as the **xmasfafaton2026** monorepo.

---

## Key Capabilities

| Role | Capabilities |
|---|---|
| **Volunteers** | Browse events (`Proiecte`, `Calendar`), enroll in one click, view personal shift assignments (`/my-shifts`), present QR attendance passes, export shifts as `.ics`, and switch UI language (`RO` / `EN` / `RU`). |
| **Organizers (NGOs)** | Create and manage events, unify Portal enrollments with CSV imports (email/phone deduplication, weekday/weekend availability parsing for `MON`–`SUN` in RO/EN/RU), run automated or manual shift assignment (`Alocare ture`), publish read-only public schedules with change tracking, handle absences and replacements, and export verified hours CSV. |
| **Shift Coordinators** | Event-scoped live check-in (`/events/:id/check-in`), dual-format QR scanning (signed Shift HMAC QR and Portal `Base64(enrollmentId)` QR plus camera-free manual entry), attendance corrections with undo, and rapid replacement assignment. |
| **Moderators & Admins** | Review, approve, reject, or delete pending event submissions in `/moderare`. |

---

## System Architecture

```mermaid
flowchart LR
    Browser["Browser / Mobile PWA\n(Angular 21 SPA)"]
    Nginx["Nginx Reverse Proxy\n:4200 -> :80"]
    KC["Keycloak 26.7.3\n:8080 (OIDC PKCE)"]
    API["Spring Boot 4.1.1 / Kotlin\nREST /api/v1/** & GraphQL\n(/graphql, /graphql/public)"]
    Mongo[("MongoDB 7.0\n+ GridFS")]
    Mail["Mailpit SMTP\n:8025"]

    Browser -->|"HTTP / Bearer JWT"| Nginx
    Browser -.->|"OIDC Authorization Code + PKCE"| KC
    Nginx -->|"/api, /graphql"| API
    KC -->|"UserStorageProvider"| API
    API -->|"Validate JWT"| KC
    API --> Mongo
    API --> Mail
```

### Tech Stack

| Layer | Technology | Version |
|---|---|---|
| Frontend | Angular, Apollo Angular, Angular Material, Capacitor Android | Angular `21.2`, Apollo Client `4.2.12`, Capacitor `7.0` |
| Backend | Spring Boot, Kotlin, Spring Security OAuth2 Resource Server, Spring GraphQL, ZXing | Spring Boot `4.1.1`, Kotlin `2.3.21`, ZXing `3.5.3` |
| Auth | Keycloak with custom Kotlin UserStorageProvider and login theme | `26.7.3` |
| Database | MongoDB with GridFS for uploaded event files | `7.0` |
| Proxy & Dev | Nginx, Mailpit (ephemeral local SMTP), Docker Compose | Compose v2 |
| Tooling | pnpm, Node, Gradle, detekt, ESLint, Prettier, Vitest | Node `24`, pnpm `10`, JDK `21`, detekt `2.0.0-alpha.3` |

---

## Repository Structure

```text
.
├── backend/       Spring Boot 4 / Kotlin API (GraphQL public & private, REST shifts/intake, MongoDB)
├── frontend/      Angular 21 SPA, generated GraphQL clients, Capacitor Android, Cloudflare Wrangler config
├── keycloak/      Keycloak 26 Kotlin user storage provider, authenticators, and login theme
├── fixtures/      Synthetic CSV rehearsal data for intake, duplicate merging, and shift shortages
├── local/         Local Keycloak realm, Python verification scripts (smoke, demo, backlog check)
└── compose.yaml   Full local stack definition (MongoDB, Mailpit, backend, Keycloak, Nginx + frontend)
```

### Upstream Snapshots

| Directory | Upstream snapshot | Responsibility |
|---|---|---|
| `backend/` | [Volunteer_BE](https://github.com/VolunteerPortocale/Volunteer_BE/tree/3ed53b12ea84e46ccbf90d3458713c62dacefa5a) | Spring Boot 4, Kotlin, GraphQL, MongoDB |
| `frontend/` | [Volunteer_FE](https://github.com/VolunteerPortocale/Volunteer_FE/tree/7beeb6a6f843247596e36ddbd64fa104f5071838) | Angular 21, Apollo, QR scanner |
| `keycloak/` | [Volunteer_KC](https://github.com/VolunteerPortocale/Volunteer_KC/tree/1a85861086389ad74d89aa5423d009d2b51c6978) | Keycloak 26.7.3, Kotlin provider and theme |

---

## Local Development & Quick Start

### Prerequisites

- **Option A (recommended):** Docker Desktop or Docker Engine with Compose v2 and BuildKit. No host JDK, Node, database, or `.env` file is required.
- **Option B (host tooling):** JDK `21`, Node `24`, and pnpm `10`.

### Option A — Full Stack via Docker Compose

```sh
docker compose up --build --wait
```

Open **http://localhost:4200** (use `localhost`, not `127.0.0.1`, because Keycloak validates the redirect origin). The first build downloads JVM and Node dependencies; subsequent starts reuse cached layers.

#### Local Services & Ports

| Service | Host URL | Notes |
|---|---|---|
| Frontend (Nginx + Angular) | `http://localhost:4200` | Proxies `/api` and `/graphql` to `backend:8081` (bearer auth only) |
| Keycloak | `http://localhost:8080` | Imports `local/volunteer-realm.json` on fresh container creation |
| Mailpit UI | `http://localhost:8025` | Local ephemeral inbox for sign-ups and password resets |
| Backend API | Internal (`backend:8081`) | Reached via Nginx proxy; health check at `/actuator/health` |
| MongoDB 7.0 | Internal | Persists in the named Docker volume `database` |

#### Local Demo Accounts

All four synthetic accounts share the development password `Volunteer123!`:

| Email | Role | Purpose |
|---|---|---|
| `ngo@example.test` | `NGO` | Create and manage events, shifts, CSV imports, check-in |
| `moderator@example.test` | `MODERATOR` | Review and approve events in `/moderare` |
| `volunteer@example.test` | `VOLUNTEER` | Browse events, enroll, view personal shifts and QR pass |
| `admin@example.test` | `ADMIN` | Backend administrator |

> **Warning:** Local Compose binds to loopback over HTTP with known synthetic credentials and is intended strictly for local development.

#### Common Compose Commands

```sh
docker compose ps
docker compose logs --tail=100 backend keycloak
docker compose restart backend
docker compose up -d --force-recreate --wait keycloak frontend   # after editing local/volunteer-realm.json
docker compose stop                                              # stop without removing containers
docker compose down                                              # stop and remove containers (keeps DB volume)
docker compose down -v                                           # full reset (deletes DB and GridFS files)
```

### Option B — Running Frontend / Backend Locally

**Frontend (`frontend/`):**

```sh
cd frontend
pnpm install --frozen-lockfile
pnpm codegen          # regenerate GraphQL clients after backend schema changes
pnpm start            # Angular dev server on http://localhost:4201
pnpm lint             # ESLint
pnpm build            # production build (dist/volunteerio/browser)
pnpm test             # Vitest unit tests
```

**Backend (`backend/`):**

```sh
cd backend
./gradlew test detekt
./gradlew bootRun
./gradlew bootJar
```

**Keycloak (`keycloak/`):**

```sh
cd keycloak
./gradlew shadowJar
```

### Environment Variables

| Variable | Where used | Default / Description |
|---|---|---|
| `VOLUNTEER_SERVICE_PASSWORD` | `compose.yaml` | Optional override for internal Keycloak → backend service password (`compose-local-only` locally) |
| `DEMO_APP` | `local/demo.py` | Optional app base URL (default `http://localhost:4200`) |
| `DEMO_KEYCLOAK` | `local/demo.py` | Optional Keycloak base URL (default `http://localhost:8080`) |

---

## Demo Data, Fixtures & Verification Scripts

Synthetic CSV fixtures are stored under `fixtures/`:

| File | Description |
|---|---|
| `fixtures/signup.csv` | Rehearsal volunteer sheet (7 rows → 3 schedulable, transitive duplicate merge for Alex, flagged review rows) |
| `fixtures/intake/hackathon-volunteers.csv` | Full synthetic volunteer intake fixture for local testing |
| `fixtures/intake/hackathon-shifts.csv` | Matching synthetic shift schedule fixture |
| `fixtures/intake/demo.csv` | Demo shift definitions used by `local/demo.py` |
| `fixtures/intake/shortage.csv` | Overlapping shift fixture used to verify shortage detection |

All verification scripts use only Python 3's standard library against the running Compose stack:

```sh
python3 local/smoke.py             # checks Angular shell, Mailpit, GraphQL, PKCE login for all 4 demo roles
python3 local/demo.py              # runs the end-to-end event, import, assignment, QR check-in, publish, and permission suite
python3 local/demo.py --only story # runs only the happy-path workflow
python3 local/demo.py --only messy # runs malformed/BOM/UTF-8/oversized/150-row CSV stress tests
python3 local/demo.py --pause      # waits for Enter between steps for live presentations
python3 local/backlog_check.py     # verifies backlog endpoints and planner edge cases
```

### Rehearsal Story & Expected Results (`fixtures/signup.csv`)

1. Seven rows yield 3 schedulable people (`Alex`, `Sam`, `Rae`), 1 unknown availability, and 1 missing identity for review.
2. Shifts: Registration `09:00–10:00` (min 1, max 1) and Hall `09:00–12:00` (min 2, max 2). `Sam` takes Registration; `Alex` and `Rae` cover Hall.
3. Attendance: `Sam` present (`60 min`), `Alex` late at `09:15` (`165 min`), `Rae` absent (`0 min`) → total **3 h 45 min**.
4. Correcting `Rae` to present (including retries) yields **6 h 45 min**.

---

## Localization & Deployment

### Trilingual i18n (`RO` / `EN` / `RU`)

Dictionaries live in `frontend/public/i18n/{ro,en,ru}.json`. Verify 3-way key parity from `frontend/`:

```sh
node -e '
const fs = require("fs");
const flat = (o, p = "") => Object.entries(o).flatMap(([k, v]) => v && typeof v === "object" && !Array.isArray(v) ? flat(v, p ? `${p}.${k}` : k) : [[p ? `${p}.${k}` : k, v]]);
const langs = ["ro", "en", "ru"].map(l => [l, new Map(flat(JSON.parse(fs.readFileSync(`public/i18n/${l}.json`, "utf8"))))]);
const all = new Set(langs.flatMap(([, m]) => [...m.keys()]));
for (const [l, m] of langs) {
  const missing = [...all].filter(k => !m.has(k));
  const empty = [...m.entries()].filter(([, v]) => String(v).trim() === "").map(([k]) => k);
  console.log(l, { total: m.size, missing: missing.length, empty: empty.length });
}'
```

### Deployment

- **Frontend:** Static Angular SPA output (`frontend/dist/volunteerio/browser`) configured for Cloudflare Workers via `frontend/wrangler.toml` with SPA fallback routing (`not_found_handling = "single-page-application"`). Dynamic parameterized routes (`editeaza-eveniment/:id`, `administrare-eveniment/:id`, `events/:id/**`, `schedule/:publicId`, `program/:publicId`, `profil/:userId`, `eveniment/:id`) use `RenderMode.Client` in `frontend/src/app/app.routes.server.ts`.
- **Backend & Keycloak:** Containerized builds defined in `backend/` and `keycloak/`. In local Compose, `backend` uses `SPRING_PROFILES_ACTIVE=local` and `keycloak` runs `start-dev --import-realm`.
