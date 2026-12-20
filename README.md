# Cluster

Cluster is a web app for planning volunteers at events. An organizer uploads the sign-up sheet (a CSV file), and the app puts each volunteer on shifts that fit the hours they said they are free, and shows which shifts still need people. On the day of the event, a coordinator checks people in from a phone with a QR code, and anyone with the public link can see who is on shift and how many hours each person worked, but not their phone or email.

![Angular 21](https://img.shields.io/badge/Angular-21-dd0031?style=flat-square&logo=angular&logoColor=white)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.1-6db33f?style=flat-square&logo=springboot&logoColor=white)
![Kotlin 2.3](https://img.shields.io/badge/Kotlin-2.3-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![MongoDB 7](https://img.shields.io/badge/MongoDB-7.0-47a248?style=flat-square&logo=mongodb&logoColor=white)
![Keycloak 26](https://img.shields.io/badge/Keycloak-26.7-4d4d4d?style=flat-square&logo=keycloak&logoColor=white)
![i18n RO/EN/RU](https://img.shields.io/badge/i18n-RO%20%7C%20EN%20%7C%20RU-0067cc?style=flat-square)

**Live demo:** https://cluster.iustinr3.workers.dev/

## How to run it

You only need one command. It starts everything: the website, the backend, the login server (Keycloak), the database (MongoDB) and a fake mail inbox (Mailpit).

**You need:**

- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (or Docker Engine with Compose v2)
- About 4 GB of free memory for Docker
- Ports 4200, 8080 and 8025 not used by other programs

You don't need Java, Node, a database or a `.env` file.

```sh
git clone https://github.com/whelve13/xmasfafaton2026.git
cd xmasfafaton2026
docker compose up --build --wait
```

`--build` builds the app from the source code. `--wait` makes the command finish only when all services are up and healthy. The first start takes a few minutes because it downloads everything. After that it starts in about a minute.

When it's done, open **http://localhost:4200** and log in with one of the demo accounts below. Use `localhost`, not `127.0.0.1`, because the login server only accepts `localhost`.

The app also works on phones. To see the phone version on a computer, press F12 and click the phone icon.

To stop it, run `docker compose down`. Your data stays. To also delete the database, run `docker compose down -v`.

### Demo accounts

These accounts are fake and made only for testing. They all use the password `Volunteer123!`.

| Email | Role | What you can try |
|---|---|---|
| `ngo@example.test` | Organizer (NGO) | Create an event, upload a CSV, plan shifts, publish the schedule, export hours |
| `volunteer@example.test` | Volunteer | Find and join events, see your shifts and your QR code, add shifts to your calendar |
| `moderator@example.test` | Moderator | Approve or reject new events at `/moderare` |
| `admin@example.test` | Admin | Everything |

There are sample CSV files in [`fixtures/`](fixtures). Use `fixtures/signup.csv` for volunteers and `fixtures/intake/demo.csv` for shifts. The [CSV import guide](docs/csv-import.md) shows the steps.

### What runs where

| Service | Address | What it does |
|---|---|---|
| Website (Nginx + Angular) | http://localhost:4200 | The app. It also passes `/api` and `/graphql` requests to the backend |
| Keycloak | http://localhost:8080 | Login server. Its settings come from `local/volunteer-realm.json` |
| Mailpit | http://localhost:8025 | Fake inbox. Every email the app sends (sign-up codes, shift emails) shows up here |
| Backend | not open outside Docker | Spring Boot on `backend:8081`. The website talks to it through Nginx |
| MongoDB | not open outside Docker | The database. Data is saved in the Docker volume `database` |

All ports are open only on your own computer (`127.0.0.1`), not on the network.

## Features

| Who | What they can do |
|---|---|
| **Organizers** | Create events. Add volunteers from the site or from a CSV file. The app finds duplicates by email and phone, and understands free-time answers written in Romanian, English or Russian. Plan shifts automatically or by hand, with a minimum and maximum number of people per shift. See which shifts are missing people. Publish a public schedule. Get suggestions for who can replace someone who didn't come. Export the real hours as CSV |
| **Coordinators** | Check people in from a phone (present, late or absent) by scanning a QR code or typing a code. Fix a wrong check-in. Find a replacement fast |
| **Volunteers** | Find and join events. See their own shifts. Show a QR code at check-in. Swap shifts. Add shifts to their calendar (`.ics`). Get email reminders |
| **Moderators** | Check new events and approve them before they go public |

Privacy is checked on the backend, not only hidden in the page. Coordinators and the public schedule only see first names. They never see phone numbers, emails, ages or the original CSV rows.

## How it works

```mermaid
flowchart LR
    Browser["Browser / phone (PWA)\nAngular 21"]
    Nginx["Nginx\n:4200"]
    KC["Keycloak 26\n:8080 (OIDC + PKCE)"]
    API["Spring Boot 4 / Kotlin\nREST + GraphQL"]
    Mongo[("MongoDB 7\n+ GridFS")]
    Mail["Mailpit\n:8025"]

    Browser -->|"HTTP + bearer token"| Nginx
    Browser -.->|"login"| KC
    Nginx -->|"/api, /graphql"| API
    KC -->|"user lookup"| API
    API -->|"checks tokens"| KC
    API --> Mongo
    API --> Mail
```

Keycloak handles the login and gives out tokens, but the users and passwords are stored by our backend. When someone logs in, our Keycloak plugin (written in Kotlin) asks the backend if the user exists and if the password is right. The backend checks permissions on every request, for each event and each role.

| Part | What we used |
|---|---|
| Frontend | Angular 21, Apollo GraphQL, Angular Material, PWA, Capacitor (Android app) |
| Backend | Spring Boot 4.1, Kotlin 2.3, Spring GraphQL, Spring Security, ZXing for QR codes |
| Login | Keycloak 26.7 with our own user plugin, login steps and login page design |
| Database | MongoDB 7, with GridFS for uploaded files |
| Tools | Docker Compose, Gradle, detekt, pnpm, ESLint, Prettier, Vitest, GitHub Actions |

## Folders

```text
.
├── backend/        Spring Boot / Kotlin API: events, sign-ups, users, CSV import, shift planner, emails
├── frontend/       Angular app, generated GraphQL code, PWA and Android build
├── keycloak/       Keycloak plugin (Kotlin) and the login page design
├── docs/           Docs for the main features and the API
├── fixtures/       Fake CSV and JSON data for testing
├── local/          Local Keycloak settings and Python test scripts
└── compose.yaml    Starts the whole app locally
```

## Tests

GitHub Actions runs the backend tests, detekt and the Keycloak build on every pull request that changes them (`.github/workflows/backend-ci.yml`).

```sh
# Backend: tests, code checks and build (needs JDK 21)
cd backend && ./gradlew test detekt bootJar

# Frontend: lint, tests and build (needs Node 24 and pnpm 10)
cd frontend && pnpm install --frozen-lockfile && pnpm lint && pnpm test && pnpm build
```

When the app is running, these scripts test it from start to end. They only need Python 3 (on Windows, type `python` instead of `python3`):

```sh
python3 local/smoke.py           # website, mail, GraphQL and login for all four demo accounts
python3 local/demo.py            # the full flow: event, CSV import, planning, QR check-in, hours, public schedule, permissions
python3 local/demo.py --only messy   # broken, too big and wrongly encoded CSV files
```

The test file `fixtures/signup.csv` has 7 rows. They turn into 3 volunteers who can be planned (one person is in the file three times, so those rows are merged into one), plus 2 rows that the organizer has to check by hand.

## Working without Docker

You can also run each part on its own. See [`frontend/README.md`](frontend/README.md) and [`keycloak/README.md`](keycloak/README.md). To start the backend, run `./gradlew bootRun` in `backend/` (you need JDK 21 and MongoDB on `localhost:27017`). The frontend dev server (`pnpm start`, port 4201) sends its API calls to the Docker stack.

The GraphQL schemas in `backend/src/main/resources/graphql` describe the API. If you change them, run `pnpm codegen` in `frontend/`.

## Docs

- [CSV import guide](docs/csv-import.md): file format, how free time is read, how duplicates are merged, the import problems report
- [Shift planner API](docs/shift-planner-api.md): roles, endpoints, planning, check-in, hours and the public schedule
- [Replacements](docs/smart-replacement.md): live shift coverage and who can replace someone who is absent
- [Keycloak plugin](keycloak/README.md): user plugin, login steps and login page design

## Common problems

| Problem | What to do |
|---|---|
| Login fails or keeps sending you back | Open `http://localhost:4200`, not `127.0.0.1`. |
| `port is already allocated` | Another program uses port 4200, 8080 or 8025. Close it, or stop an older copy of the app with `docker compose down`. |
| `docker compose up --wait` takes too long and fails | Give Docker more memory (4 GB or more), then look at `docker compose logs --tail=100 backend keycloak`. |
| Demo accounts are gone after you edited `local/volunteer-realm.json` | Run `docker compose up -d --force-recreate --wait keycloak frontend`. |
| You want to start from zero | `docker compose down -v` deletes the database. Then run the start command again. |
| The sign-up email didn't arrive | Open Mailpit at http://localhost:8025. The local app never sends real emails. |

> The local setup uses plain HTTP and public demo passwords. Use it only on your own computer, for development and demos.
