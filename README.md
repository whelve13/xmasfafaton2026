# Cluster

Cluster is a volunteering platform that takes an event from a messy sign-up sheet to a staffed, published shift schedule. Organizers import volunteers from the portal or a CSV file, the planner assigns shifts within everyone's availability and flags the ones still short of people, and coordinators check volunteers in from a phone with QR codes. Anyone with the public link sees who is on shift and how many hours were really worked, without seeing anyone's contact details.

![Angular 21](https://img.shields.io/badge/Angular-21-dd0031?style=flat-square&logo=angular&logoColor=white)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.1-6db33f?style=flat-square&logo=springboot&logoColor=white)
![Kotlin 2.3](https://img.shields.io/badge/Kotlin-2.3-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![MongoDB 7](https://img.shields.io/badge/MongoDB-7.0-47a248?style=flat-square&logo=mongodb&logoColor=white)
![Keycloak 26](https://img.shields.io/badge/Keycloak-26.7-4d4d4d?style=flat-square&logo=keycloak&logoColor=white)
![i18n RO/EN/RU](https://img.shields.io/badge/i18n-RO%20%7C%20EN%20%7C%20RU-0067cc?style=flat-square)

## Quick start

The whole stack (frontend, backend, Keycloak, MongoDB and a local mail inbox) starts with one command.

**Prerequisites:** [Docker Desktop](https://www.docker.com/products/docker-desktop/) (or Docker Engine with Compose v2), about 4 GB of free RAM for Docker, and free ports 4200, 8080 and 8025. No JDK, Node, database or `.env` file is needed.

```sh
git clone https://github.com/whelve13/xmasfafaton2026.git
cd xmasfafaton2026
docker compose up --build --wait
```

`--build` builds the images from source, and `--wait` returns only when every service reports healthy. The first run downloads dependencies and takes a few minutes; later runs start in about a minute.

Then open **http://localhost:4200** and sign in with one of the demo accounts below. Use `localhost`, not `127.0.0.1`, because Keycloak only accepts the `localhost` redirect address. The app is built for phones too: to try the phone layout, open the browser's device toolbar (F12, then the phone icon).

To stop: `docker compose down` (keeps the data) or `docker compose down -v` (also deletes the database).

### Demo accounts

All accounts are synthetic and share the local development password `Volunteer123!`.

| Email | Role | What to try |
|---|---|---|
| `ngo@example.test` | Organizer (NGO) | Create an event, import a CSV, plan shifts, publish the schedule, export hours |
| `volunteer@example.test` | Volunteer | Browse and join events, see your shifts and QR pass, add shifts to your calendar |
| `moderator@example.test` | Moderator | Approve or reject new events in `/moderare` |
| `admin@example.test` | Administrator | Full access |

Sample CSV files for the import are in [`fixtures/`](fixtures): `fixtures/signup.csv` (volunteers) with `fixtures/intake/demo.csv` (shifts). See the [CSV import walkthrough](docs/csv-import.md).

### Local services

| Service | Address | Notes |
|---|---|---|
| Web app (Nginx + Angular) | http://localhost:4200 | Proxies `/api` and `/graphql` to the backend |
| Keycloak (sign-in) | http://localhost:8080 | Realm imported from `local/volunteer-realm.json` |
| Mailpit (local inbox) | http://localhost:8025 | Every email the app sends (sign-up codes, shift notifications) lands here |
| Backend API | internal only | Spring Boot on `backend:8081`, reached through Nginx |
| MongoDB | internal only | Data kept in the Docker volume `database` |

All ports are bound to `127.0.0.1`, so nothing is exposed to the network.

## Features

| Who | What they can do |
|---|---|
| **Organizers** | Create events; import volunteers from the portal and from CSV with duplicate merging by email and phone and free-text availability in Romanian, English and Russian; plan shifts automatically or by hand with minimum and maximum headcounts; see shortages; publish a read-only public schedule; handle absences with replacement suggestions; export verified hours as CSV |
| **Coordinators** | Check volunteers in from a phone (present, late, absent) by QR scan or manual code, correct attendance, and cover absences in seconds |
| **Volunteers** | Browse and join events, see their own shifts, show a QR pass at check-in, swap shifts, export shifts to a calendar (`.ics`), get email reminders |
| **Moderators** | Review and approve events before they go public |

Privacy is enforced in the backend: coordinators and the public schedule only ever see first names, never contact details, ages or source rows.

## Architecture

```mermaid
flowchart LR
    Browser["Browser / phone (PWA)\nAngular 21"]
    Nginx["Nginx\n:4200"]
    KC["Keycloak 26\n:8080 (OIDC + PKCE)"]
    API["Spring Boot 4 / Kotlin\nREST + GraphQL"]
    Mongo[("MongoDB 7\n+ GridFS")]
    Mail["Mailpit\n:8025"]

    Browser -->|"HTTP + bearer token"| Nginx
    Browser -.->|"sign-in"| KC
    Nginx -->|"/api, /graphql"| API
    KC -->|"user lookup"| API
    API -->|"validates tokens"| KC
    API --> Mongo
    API --> Mail
```

Keycloak issues the tokens, but users and passwords live in the backend: a custom Kotlin user-storage provider asks the backend on every sign-in. Authorization is checked in the backend for every request, per event and per role.

| Layer | Technology |
|---|---|
| Frontend | Angular 21, Apollo GraphQL, Angular Material, PWA, Capacitor (Android) |
| Backend | Spring Boot 4.1, Kotlin 2.3, Spring GraphQL, Spring Security (OAuth2 resource server), ZXing for QR codes |
| Sign-in | Keycloak 26.7 with a custom user-storage provider, authenticators and login theme |
| Data | MongoDB 7 with GridFS for uploaded files |
| Tooling | Docker Compose, Gradle, detekt, pnpm, ESLint, Prettier, Vitest, GitHub Actions |

## Repository structure

```text
.
├── backend/        Spring Boot / Kotlin API: events, enrollment, users, CSV import, shift planner, notifications
├── frontend/       Angular app, generated GraphQL clients, PWA and Android build
├── keycloak/       Keycloak provider (Kotlin) and the login theme
├── docs/           Feature and API documentation
├── fixtures/       Synthetic CSV and JSON test data
├── local/          Local Keycloak realm and Python end-to-end check scripts
└── compose.yaml    The full local stack
```

## Testing

Backend tests, detekt and the Keycloak build run in CI (`.github/workflows/backend-ci.yml`) on every pull request that touches them.

```sh
# Backend: unit and HTTP tests, static analysis, build (JDK 21)
cd backend && ./gradlew test detekt bootJar

# Frontend: lint, unit tests, build (Node 24, pnpm 10)
cd frontend && pnpm install --frozen-lockfile && pnpm lint && pnpm test && pnpm build
```

With the stack running, these scripts check the real app end to end. They need only Python 3 (on Windows use `python` instead of `python3`):

```sh
python3 local/smoke.py           # app shell, mail, GraphQL and sign-in for all four demo roles
python3 local/demo.py            # full story: event, CSV import, planning, QR check-in, hours, public schedule, permissions
python3 local/demo.py --only messy   # malformed, oversized and badly encoded CSV files
```

The rehearsal file `fixtures/signup.csv` has 7 rows that become 3 schedulable volunteers (one person appears three times and is merged) plus 2 rows flagged for review.

## Developing without Docker

Each part can also run on its own: see [`frontend/README.md`](frontend/README.md) and [`keycloak/README.md`](keycloak/README.md). The backend runs with `./gradlew bootRun` from `backend/` (JDK 21, MongoDB on `localhost:27017`). The frontend dev server (`pnpm start`, port 4201) proxies to the Compose stack.

GraphQL schemas in `backend/src/main/resources/graphql` are the source of truth for the API; after changing them run `pnpm codegen` in `frontend/`.

## Documentation

- [CSV import walkthrough](docs/csv-import.md): file format, availability parsing, duplicate merging, import issues report
- [Shift planner API](docs/shift-planner-api.md): roles, endpoints, assignment, attendance, hours and the public schedule
- [Smart replacement](docs/smart-replacement.md): live coverage and replacement suggestions for absences
- [Keycloak extensions](keycloak/README.md): provider, authenticators and login theme

## Troubleshooting

| Problem | Fix |
|---|---|
| Sign-in fails or loops back | Open `http://localhost:4200`, not `127.0.0.1`. |
| `port is already allocated` | Another program uses 4200, 8080 or 8025. Stop it, or stop an older copy of the stack with `docker compose down`. |
| `docker compose up --wait` times out | Give Docker more memory (4 GB or more), then check `docker compose logs --tail=100 backend keycloak`. |
| Demo accounts are missing after editing `local/volunteer-realm.json` | Run `docker compose up -d --force-recreate --wait keycloak frontend`. |
| You want a clean start | `docker compose down -v` deletes the database, then run the start command again. |
| Sign-up email not received | Look in Mailpit at http://localhost:8025; the local stack never sends real email. |

> The local stack uses plain HTTP and known demo passwords. It is meant for local development and demos only.

## Credits

The event and enrollment portal started from the Volunteer Portocale projects ([backend](https://github.com/VolunteerPortocale/Volunteer_BE), [frontend](https://github.com/VolunteerPortocale/Volunteer_FE), [Keycloak](https://github.com/VolunteerPortocale/Volunteer_KC)). The CSV import, shift planner, check-in, public schedule, replacements and notifications were built during xmasfafaton 2026.
