# DEMO.md — 5-minute live demo + 3-minute Q&A

What the jury scores: usefulness 12, ease of use 12 (they will time a check-in), demo 10 (works live, clear story from import to schedule, concrete answers), phone design 8, extras 8 (QR check-in, notifications, export, quick swaps). Mentors separately run the technical checklist with their own CSV (see [README](README.md#technical-acceptance-plan)).

**One-line story to open with:** "A messy sign-up sheet becomes a staffed schedule. A coordinator checks people in from a phone in seconds. Anyone with a link sees who is on shift and how many hours were really worked, and nobody sees contact details they should not."

## Status of the screens (read this first)

The backend is feature-complete and the whole story runs through the API today (`python3 local/demo.py`). The screens are the open risk. State of `main` as of 2026-12-19:

| Screen the script needs | State | Where |
|---|---|---|
| Import preview (`IntakePage`, Romanian UI) | Built and mounted at `events/:id/import` (NGO only) | `frontend/src/app/pages/shifts/intake/` |
| Shift plan / assignments / shortages | Built (generate plan, shortages, manual edits), NGO only | `pages/shift-planning/shifts`, route `events/:id/shifts` |
| Phone check-in (present / late / absent, QR scan) | Built, NGO only | `pages/shift-planning/check-in`, route `events/:id/check-in` |
| Public schedule | Built, signed-out access, plus a publish panel (`pages/shift-planning/publish-panel`) | `pages/public-schedule`, routes `schedule/:publicId` and `program/:publicId` |
| Role-based views, coordinator role in the UI | Routes and role guards exist in `app.routes.ts` (`authGuard` + `roleGuard`) | `frontend/src/app/app.routes.ts` |
| Volunteer "my shifts" + QR code, swaps | "My shifts" is built at `my-shifts`; the swaps screen is not started | `pages/shift-planning/my-shifts`; swaps still needs a screen on top of the `/swaps` API |

Every step below is tagged:

- **[API]** works now, shown through `local/demo.py` or `curl`.
- **[UI]** needs a screen that is not merged yet. If it is not merged by the time you rehearse, use the fallback written next to it.

Decide at the last rehearsal (T-60 min): any [UI] step whose screen is not merged and working on a phone is demoed with the fallback. Do not discover this on stage.

## Pre-demo checklist

### Accounts (local realm, from `local/volunteer-realm.json` and the README)

All four use the development password `Volunteer123!`.

| Role in the story | Login | Used for |
|---|---|---|
| Organizer (NGO) | `ngo@example.test` | create event, import, plan, grant coordinator, publish, export |
| Moderator (approves the event; also made **coordinator** of the demo event) | `moderator@example.test` | approve event, then check people in on the phone |
| Volunteer (linked to Sam) | `volunteer@example.test` | "my shifts", QR code, swap offer |
| Admin | `admin@example.test` | backup only |

Use `localhost`, never `127.0.0.1` (Keycloak checks the redirect origin).

### T-60 min

1. `git status` is clean on the branch you will demo, the stack is built from it: `docker compose up --build --wait`.
2. `python3 local/smoke.py` passes for all four roles.
3. `python3 local/demo.py` exits 0. It creates new events each time, so it never destroys data and can be repeated. Run `python3 local/demo.py --only messy` once more to confirm the importer does not fall over on bad files.
4. Open Mailpit at http://localhost:8025 and confirm assignment emails arrive (volunteers get mail only for their own shifts, at their own imported address).
5. Decide which events to use on stage. Create a **fresh** event for the live run (new event per rehearsal, so the "second import adds nobody" step and the plan start clean). To reset everything instead: `docker compose down -v` then `docker compose up --build --wait` (this also deletes MongoDB data and uploads).
6. Test files ready on the presenting laptop's desktop: `fixtures/signup.csv` and `fixtures/intake/demo.csv`. Keep `fixtures/intake/shortage.csv` for the shortage variant. Do not drag files from a nested folder on stage.
7. Hosted app (Render): open the production frontend and log in with one demo role. Confirm the backend and Keycloak are awake (first request after idle can take a minute or more on a free instance). Frontend config points at `https://cluster-backend-4fpm.onrender.com` and `https://keycloak-z129.onrender.com`. **Check that the hosted backend is running the planner build** (`GET /api/v1/public/schedule/<publicId>` or any `/api/v1/events/{id}/shifts/plan` returns JSON, not 404) and that mail is configured there (there is a Brevo SMTP branch, `feature/brevo-smtp-config`). If either is not true, demo on the local stack and say so.

### Phone

- Phone and laptop on the same network (phone hotspot or venue Wi-Fi with no client isolation).
- The phone cannot reach `localhost` on the laptop and Keycloak needs a matching origin. Preferred: demo the phone part against the hosted URLs (HTTPS, works from anywhere). Alternative: the earlier LAN HTTPS proxy on port 4443 (see `COORDINATION.md`, 14:58 and 17:10). It was removed and requires a LAN Keycloak issuer in both Keycloak and Spring, so only attempt it if there is rehearsal time. Fallback: mirror the phone in the browser's device emulation (narrow viewport, 390×844) on the laptop and say so.
- Pre-log-in as `moderator@example.test` on the phone, with the camera permission already granted (QR scanner). Screen lock off, brightness up.
- A second device or tab with `volunteer@example.test` open on "my shifts" showing Sam's QR code, for the scan.
- Put the phone's screen on the projector via cable or mirror, or hold it up and describe. Practice once.

### Browser tabs, in order

1. Organizer (`ngo@example.test`) — events list.
2. Public schedule in a **private window**, signed out.
3. Coordinator on the phone (or emulated narrow window).
4. Volunteer view with Sam's QR.
5. Mailpit (http://localhost:8025).
6. Terminal with `python3 local/demo.py --only story --pause` ready, as the backup.

### Backup plan, in order of preference

1. **Hosted fails** (Render asleep, 502, cold Keycloak): switch to the local stack. Say: "Same code, running locally."
2. **A screen is broken or missing**: do that step through the API. `python3 local/demo.py --only story --pause` prints a narrated tick list and waits for Enter between steps, so you present it step by step. The check marks are real assertions against the real backend and real Keycloak logins.
3. **Local stack fails**: `docker compose logs --tail=100 backend keycloak`, then `docker compose up -d --force-recreate --wait`. If it still fails, show the recorded run: record a clean `demo.py` run and a phone screen recording the night before and keep both on the desktop.
4. **Phone camera / QR fails**: use manual check-in buttons (present / late / absent). The QR scan is an extra, not the core.

## Minute-by-minute script

Cast: **Organizer** (NGO) = Denis or teammate A, **Coordinator** (phone) = teammate B, **Volunteer** = whoever has Sam's QR. Say who is who once at the start. The sample sheet has the three jury-friendly traps: **Alex** appears three times, **Saturday morning** is free text, and one shift has too few people.

Data (`fixtures/signup.csv`, synthetic):

| Row | Name | Email | Phone | Availability |
|---|---|---|---|---|
| 1 | Alex | alex@example.invalid | +1 202-555-0100 | Saturday morning |
| 2 | Alex | Alex@EXAMPLE.invalid | +1 202-555-0101 | Saturday morning |
| 3 | Alex | (blank) | +12025550101 | Saturday morning |
| 4 | Sam | sam@example.invalid | (blank) | Saturday 09:00-10:00 |
| 5 | Rae | rae@example.invalid | (blank) | Saturday 09:00-12:00 |
| 6 | Kim | kim@example.invalid | | when free |
| 7 | "No contact, Pat" | | | Saturday morning |

Shifts (`fixtures/intake/demo.csv`): Registration 09:00–10:00 min 1 max 1, Hall 09:00–12:00 min 2 max 2.

### 0:00–0:30 Hook and roles

- Say the one-line story above. Name the three roles: organizer, coordinator, volunteer, plus the public. Say what each can see, in one sentence: "Only the organizer ever sees emails, phones and ages."
- Screen: organizer home. **[UI]** (existing event pages work today). Moderator approval of the event is already done before you start (it is step 1 of `demo.py`, not worth stage time).

### 0:30–1:30 Import (10 technical points; maps to "Import" in the plan)

- **[UI]** Organizer opens the event → Import, picks `signup.csv` and `demo.csv`, clicks **Verificați fișierele**. Nothing is saved yet: say "this is a preview, I can still change my mind." *Fallback if the screen misbehaves: `python3 local/demo.py --only story --pause` shows step 2, or `curl` the `POST /api/v1/events/{id}/shifts/preview` endpoint.*
- Filter **Duplicate unite**: "Alex signed up three times, once with a different email case and once without an email. We matched on email **and** phone, transitively, so rows 1, 2 and 3 are one person. Sam and Rae both have blank phones, and we deliberately do **not** merge on blank values."
- Open **De verificat**: "Kim wrote *when free*, and Pat left no contact. We do not guess. They are flagged for the organizer." Add one interval for Kim live, then remove it so the rehearsal roster stays as documented (optional, only if you have 10 seconds).
- Confirm: "Seven rows became three people we can schedule and two flagged." Click confirm (commit).
- "Saturday morning" parsing, say it out loud: "*Morning* starts at the first shift and ends at noon, *afternoon* is noon to four, explicit times are kept. Anything we do not fully understand stays empty and goes to review instead of being invented."
- Repeat the same upload: **adds nobody** ("importing the same sheet again is safe").
- If the Excel/encoding question comes up: see Q&A.

### 1:30–2:15 Plan and the uncovered shift (10 technical points: assignment)

- **[UI]** Organizer opens Shifts, clicks **Generate plan**. *Fallback if the screen misbehaves: demo.py step 3, or `POST /api/v1/events/{id}/shifts/plan/generate`.*
- Result to point at: **Sam → Registration, Alex and Rae → Hall, nothing missing.** Explain why: "Sam is only available 9 to 10, so he must take Registration. The planner fills minimums first, scarcest shift first, and moves people out of a blocking shift if someone else can cover it."
- Add a third overlapping shift (min 1, max 1) live ("shift edit works even after people are assigned"). It shows **one uncovered shift with the reason**: "no eligible person is free for the whole time without clashing". Show the shortage count and the eligible-replacement list. Then delete the shift to restore full coverage.
- Mention hard rules: availability must cover the whole shift, no overlapping shifts per person, capacity enforced on manual edits too.

### 2:15–3:30 Phone check-in (8 points + the "within seconds" jury test)

- Organizer: grant the moderator coordinator rights on this event and link `volunteer@example.test` to Sam (**[UI]** access screen if you have one; **[API]** `PUT /coordinators`, `PUT /people/{id}/account`). Do this *before* the demo if there is no screen, and just say "I already granted my teammate coordinator access for this event only."
- **[UI]** Coordinator picks up the phone → opens the event's check-in. Big buttons, one list of names.
- **Sam**: scan the QR code on the volunteer's phone → marked **present**, 60 minutes. Say: "The QR code is signed for this volunteer and this shift only. Scanning twice changes nothing."
- **Alex**: tap **Late**, enter 09:15 → 165 minutes (arrival to end of shift).
- **Rae**: tap **Absent** → 0 minutes.
- Say the total: "60 + 165 + 0 = 3 h 45 min." Keep it fast. This is the part where the jury watches the clock: aim for under 10 seconds per person.
- Fallback if scanning breaks: tap **Present** manually. Fallback if the screen misbehaves: `demo.py` step 6.

### 3:30–4:15 Public schedule and hours (6 points: publication)

- Organizer clicks **Publish**. *Fallback if the screen misbehaves: `POST /publication`, then open the printed link.*
- Open the link in the **signed-out private window**: shifts with first names, `assigned/min/max` per shift, coverage, and **total hours 3 h 45 min**. Duplicate first names appear as `Alex K.`; a name that looks like a contact is replaced by `Volunteer`.
- Go back, **correct Rae to present** (press it twice to show a retry changes nothing), republish: public total becomes **6 h 45 min**. "Corrections replace the earlier contribution. The published roster is frozen until the organizer republishes, so the public never sees half-edited data."
- Export: download the **hours CSV** (name, shift, status, minutes; no contact details; spreadsheet formula characters are neutralized).

### 4:15–5:00 Privacy contrast and one extra

- **Privacy contrast** (8 points: permissions). Show the same roster two ways: organizer view with email, phone, age; coordinator view (phone) with first names only. If there is no screen, run `demo.py` step 10 (or show two curl responses side by side: the coordinator's JSON simply has no `email`, `phone` or `age` fields). Say: "This is enforced in the backend, not hidden by the UI. The coordinator's API response does not contain those fields, other events and anonymous calls get 401 or 403, and `getUserById` is self-or-admin only."
- **One extra, pick ONE** (choose the one whose screen works):
  - *Quick swap / absence cover*: Rae was absent, show the **conflict-free replacement list** and cover her in one tap, or a volunteer offers a seat and an eligible volunteer takes it, optionally needing coordinator approval. Head count stays the same, so minimum and maximum always hold.
  - *Email notification*: show Mailpit with "you were assigned to Hall" for the volunteer. Emails only go to the person's own address and only list their own shifts. There is also an hourly reminder.
- Close: "That is import to schedule to hours, with privacy enforced on the server. Questions?"

## Likely jury questions (short answers)

**How do you protect personal data?**
Server-side, per event. Contacts and age exist only in organizer responses. Coordinators get first-name rosters scoped to the shifts they were granted. Volunteers see only their own shifts. Membership is checked on every resolver/endpoint, other events and anonymous callers get 401/403. `getUserById` is restricted to self or admin, health details are hidden from anonymous callers, and the hours CSV has no contacts. `local/demo.py` asserts all of this, including nested queries and other events.

**How do you decide two sign-ups are the same person?**
Same normalized email **or** same normalized phone, applied transitively (Alex rows 1+2 share nothing but row 3 shares a phone with row 2, so all three merge). Phone numbers are normalized (`+373 69 123 456`, `069123456`, `0037369123456` are one phone). Blank values never match, so Sam and Rae stay separate. Conflicting fields (two different phones for Alex) are kept for review, not silently dropped. A re-import adds zero people.

**What if two real people share an email?**
They would be merged and the organizer can see the conflict in the review list. We chose a visible merge over silent duplicates, and the organizer can skip or correct a record. Say honestly that it is a trade-off.

**What does "Saturday morning" mean, and what can't you parse?**
Morning = first shift start to 12:00, afternoon = 12:00–16:00, evening = until closing, all day = the day's shift bounds, explicit ranges (`09:00-10:00`, `8.00-12.00`, `ora 9`) are kept exactly. Romanian phrasing such as "după prânz" and the Russian connector "и" are accepted too. Dayless answers, negatives and vague ones (`when free`) are never guessed: they are flagged for review, and the organizer types an interval. The conventions (noon, 16:00) are assumptions that we state openly; we would confirm them with the event owner.

**What if the file is saved from Excel (Windows-1252, UTF-16, semicolons)?**
The importer detects the encoding: UTF-8 with or without BOM, UTF-16 with BOM, and ANSI windows-1250/1252/1251 are all auto-detected, and tab, comma or semicolon delimiters work (so a European Excel "CSV" opens fine). Quoted fields, CRLF and blank rows are handled. What it still refuses, with a clean 400 and a readable message, is a real `.xlsx` or binary file, or bytes it cannot decode. Say "export as CSV, not Excel workbook" if asked. *(This fix lives in the `../volunteer-encoding` worktree and is not on `main` yet. Confirm it is merged and in the build you demo, and rerun `python3 local/demo.py --only messy` (its Windows-1252 check may still expect a refusal and need updating). If it is not merged, fall back to: non-UTF-8 files are refused with a clear message.)*

**What if hours differ from reality? How are hours computed?**
Present counts from the later of arrival and shift start to the earlier of departure and shift end. Late needs an arrival after the start. Absent and unmarked count 0. Corrections replace the earlier contribution and are idempotent. Minutes are summed before rounding. Caveat to say out loud: the imported shifts carry weekdays, not dates, so a marked shift counts as completed. With real dates we would cap live shifts at "now".

**What if two coordinators tap the same person or the last seat at the same time?**
Every change is revalidated at save; two clients competing for the last seat cannot both win. A stale plan is refused with `STALE_PLAN`, attendance accepts an expected revision, and repeated taps are no-ops.

**Does it scale?**
For a hackathon-sized event (hundreds of sign-ups) yes: `demo.py` ends with a 150-row messy sheet that imports and plans fine (time it on your laptop before quoting a number). Import limit is 1 MiB and 2,500 records per file. Planning is a deterministic greedy with repair, so results repeat. Beyond thousands of volunteers per event we would move plan state out of one MongoDB document per event and queue the notification emails. Say it as a known limit, not a surprise.

**Why is it deterministic?**
Ties break on ids, so the same input always yields the same plan. That makes it explainable ("Sam must take Registration") and testable.

**How does QR check-in work, and can it be faked?**
Each volunteer's code is an HMAC over event, shift and person under a per-event secret, so it works only for its own shift and cannot be forged without the secret. Scanning marks present once and never overwrites an earlier mark.

**How do you test it?**
136+ backend tests (planner, import, permissions, concurrency), detekt, a Compose smoke test for all four roles, and `local/demo.py` running the whole judged story plus a messy-data run against the real stack.

**What is not done / what's next?**
Be direct: the screens for planning and check-in are the last mile (fill in what is true on the day), CSV decoding for Excel, one language for messages (importer is Romanian, planner is English), real calendar dates per shift, push or SMS reminders, volunteer self-signup for shifts, multi-day events, and a hardened production setup (rotate the credentials that were exposed upstream before release).

**Why Keycloak / is it secure?**
Keycloak handles login (authorization code with PKCE), Spring validates the tokens, and `@PreAuthorize` plus per-event checks enforce permissions in the backend. The frontend never decides who may see data.

## Known gaps to avoid on stage

- Do not click through a screen you have not rehearsed this hour.
- Importer messages are in Romanian, planner messages in English: say it if asked, do not hide it.
- The local stack uses HTTP and known demo credentials: it is not a public deployment.
- Hosted free-tier instances sleep: warm them 10 minutes before.

## Commands for Denis (nothing has been committed)

This thread only created `DEMO.md`. To keep it:

```sh
git add DEMO.md
git commit -m "Add demo script, checklist and jury Q&A"
```
