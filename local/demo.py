"""Judged-story demo for the shift planner. Run with python3 local/demo.py after the stack is up.

It drives the real backend through Nginx with real Keycloak logins for all four demo roles and prints a
narrated summary. Every run creates its own events, so it can be repeated without erasing anything.

  python3 local/demo.py                 full story, privacy checks and the messy-data run
  python3 local/demo.py --only story    only the judged story
  python3 local/demo.py --only messy    only the messy-data run
  python3 local/demo.py --pause         wait for Enter between steps (live presentation)

DEMO_APP and DEMO_KEYCLOAK point it at a stack on other ports. The files are fixtures/signup.csv and
fixtures/intake/demo.csv, so the expected numbers are the ones in fixtures/planner/README.md.
"""
import argparse
import base64
import hashlib
import html
import json
import os
import random
import re
import secrets
import sys
import time
import uuid
from http.cookiejar import CookieJar, DefaultCookiePolicy
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import HTTPCookieProcessor, Request, build_opener

APP = os.environ.get("DEMO_APP", "http://localhost:4200").rstrip("/")
KEYCLOAK = os.environ.get("DEMO_KEYCLOAK", "http://localhost:8080").rstrip("/")
OIDC = KEYCLOAK + "/realms/volunteer/protocol/openid-connect"
FIXTURES = Path(__file__).resolve().parent.parent / "fixtures"
PASSWORD = "Volunteer123!"

SECRETS = ("example.invalid", "+1202", "+1 202", "202-555", "2025550")  # contact values from signup.csv
PAUSE = False
FAILED = []


# ---------------------------------------------------------------- output

def say(text=""):
    print(text, flush=True)


def step(number, title):
    if PAUSE:
        input("\n[Enter] to continue ")
    say(f"\n\033[1m{number}. {title}\033[0m")


def check(ok, text, detail=""):
    say(f"   {'✔' if ok else '✘'} {text}" + (f"  ({detail})" if detail and not ok else ""))
    if not ok:
        FAILED.append(text)
    return ok


def note(text):
    say(f"   · {text}")


# ---------------------------------------------------------------- HTTP

def login(role):
    jar = CookieJar(DefaultCookiePolicy(secure_protocols=("https", "http")))
    browser = build_opener(HTTPCookieProcessor(jar))
    verifier = secrets.token_urlsafe(48)
    digest = hashlib.sha256(verifier.encode()).digest()
    state = secrets.token_urlsafe()
    client = {"client_id": "volunteer-fe", "redirect_uri": APP + "/"}
    challenge = base64.urlsafe_b64encode(digest).decode().rstrip("=")
    query = urlencode(dict(client, response_type="code", scope="openid profile email", state=state,
                           code_challenge_method="S256", code_challenge=challenge))
    page = browser.open(OIDC + "/auth?" + query, timeout=20).read().decode()
    form = re.search(r'<form[^>]+action="([^"]+)"', page, re.S)
    assert form, "Keycloak login form missing"
    action = html.unescape(form[1])
    assert action.startswith(KEYCLOAK + "/realms/volunteer/"), "Unexpected Keycloak address: " + action
    fields = urlencode({"username": role + "@example.test", "password": PASSWORD})
    callback = browser.open(action, fields.encode(), timeout=30)
    params = parse_qs(urlsplit(callback.url).query)
    assert callback.url.startswith(APP + "/") and params.get("state") == [state], "Login failed for " + role
    body = urlencode(dict(client, grant_type="authorization_code", code=params["code"][0], code_verifier=verifier))
    return json.load(browser.open(OIDC + "/token", body.encode(), timeout=20))["access_token"]


def call(method, path, token=None, body=None, raw=None, content_type=None):
    """Returns (status, parsed JSON or text). Never raises on an HTTP error status."""
    headers = {"Accept-Language": "en"}
    data = raw
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        data = json.dumps(body).encode()
        content_type = "application/json"
    if content_type:
        headers["Content-Type"] = content_type
    try:
        response = build_opener().open(Request(APP + path, data, headers, method=method), timeout=60)
        status, payload = response.status, response.read()
    except HTTPError as error:
        status, payload = error.code, error.read()
    text = payload.decode("utf-8", "replace")
    try:
        return status, json.loads(text)
    except ValueError:
        return status, text


def graphql(query, token, variables=None):
    status, reply = call("POST", "/graphql", token, {"query": query, "variables": variables or {}})
    assert status == 200 and not reply.get("errors"), (status, reply)
    return reply["data"]


def multipart(volunteers, shifts):
    boundary = uuid.uuid4().hex
    out = b""
    for name, filename, data in (("volunteers", "signup.csv", volunteers), ("shifts", "shifts.csv", shifts)):
        out += (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                f"Content-Type: text/csv\r\n\r\n").encode() + data + b"\r\n"
    return out + f"--{boundary}--\r\n".encode(), "multipart/form-data; boundary=" + boundary


def preview(event, token, volunteers, shifts):
    body, content_type = multipart(volunteers, shifts)
    return call("POST", f"/api/v1/events/{event}/shifts/preview", token, raw=body, content_type=content_type)


def commit(event, token, shown):
    return call("POST", f"/api/v1/events/{event}/shifts/import", token,
                {"previewId": shown["previewId"], "expectedRevision": shown["revision"], "corrections": []})


def create_event(ngo, moderator, title):
    event = graphql("mutation($i: CreateEventInput!) { createEvent(input: $i) { id } }", ngo, {"i": {
        "details": {"title": {"ro": title, "en": title}, "description": {"ro": "Demo", "en": "Demo"},
                    "startTime": "2026-12-26T09:00:00Z", "endTime": "2026-12-26T12:00:00Z",
                    "location": "Chisinau", "nrVolunteers": 3, "dressCode": "CASUAL"},
        "category": "SOCIAL", "status": "PENDING_APPROVAL"}})["createEvent"]["id"]
    graphql("mutation($e: String!) { approveEvent(eventId: $e) { id } }", moderator, {"e": event})
    return event


def leaks(value):
    text = value if isinstance(value, str) else json.dumps(value)
    found = [s for s in SECRETS if s in text]
    found += [f'"{key}"' for key in ('"email"', '"phone"', '"age"') if key in text]
    return found


# ---------------------------------------------------------------- the judged story

def story(tokens):
    ngo, moderator = tokens["ngo"], tokens["moderator"]
    vol_a, vol_b = tokens["volunteer"], tokens["volunteer2"]
    signup = (FIXTURES / "signup.csv").read_bytes()
    shifts = (FIXTURES / "intake" / "demo.csv").read_bytes()
    stamp = time.strftime("%H:%M:%S")

    step(1, "The organizer (NGO) creates an event, a moderator approves it")
    event = create_event(ngo, moderator, f"Demo food drive {stamp}")
    base = f"/api/v1/events/{event}/shifts"
    note(f"event {event} is published; the NGO account is its organizer")

    step(2, "Import fixtures/signup.csv: duplicates merged, availability parsed")
    status, shown = preview(event, ngo, signup, shifts)
    counts = shown.get("counts", {})
    note(f"preview, nothing saved yet: {counts}")
    check(status == 200 and counts.get("rows") == 7, "7 sign-up rows read")
    alex = next(p for p in shown["people"] if p["displayName"] == "Alex")
    check(len(alex["sources"]) == 3 and set(alex["matches"]) == {"email", "telefon"},
          "Alex's three rows merge on email and phone", str(alex["matches"]))
    same_phone_blank = [p for p in shown["people"] if p["displayName"] in ("Sam", "Rae")]
    check(len(same_phone_blank) == 2, "Sam and Rae stay separate despite blank phones")
    windows = {p["displayName"]: p["windows"] for p in shown["people"]}
    check(windows["Alex"] == [{"day": "SAT", "start": "09:00", "end": "12:00"}],
          "'Saturday morning' becomes SAT 09:00-12:00")
    check(windows["Sam"] == [{"day": "SAT", "start": "09:00", "end": "10:00"}], "'Saturday 09:00-10:00' is kept")
    check(counts.get("review") == 2, "2 sign-ups need review (Kim 'when free', Pat has no contact)",
          str(shown.get("issues")))
    status, saved = commit(event, ngo, shown)
    check(status == 200 and saved["imported"] == 3 and saved["added"] == 3, "3 volunteers saved", str(saved))
    status, again = preview(event, ngo, signup, shifts)
    status, saved_again = commit(event, ngo, again)
    check(status == 200 and saved_again["added"] == 0, "importing the same file again adds nobody", str(saved_again))

    step(3, "Generate the plan: availability, minimum and maximum respected")
    status, plan = call("POST", base + "/plan/generate", ngo, {})
    seats = {v["shift"]["post"]: [s["name"] for s in v["volunteers"]] for v in plan["shifts"]}
    note(f"seats: {seats}")
    check(sorted(seats["Înregistrare"]) == ["Sam"], "Sam takes Registration (only he is free just 09:00-10:00)")
    check(sorted(seats["Hală"]) == ["Alex", "Rae"], "Alex and Rae take the Hall")
    check(plan["summary"]["missingSeats"] == 0 and not plan["summary"]["uncovered"], "every shift meets its minimum")

    step(4, "Adjust shifts: add a third concurrent shift, see the uncovered one, then remove it")
    status, edited = call("PUT", base + "/shift/S3", ngo,
                          {"day": "SAT", "start": "09:00", "end": "12:00", "post": "Info", "min": 1, "max": 1})
    status, plan = call("POST", base + "/plan/generate", ngo, {"keepManual": True})
    summary = plan["summary"]
    short = next((v for v in plan["shifts"] if not v["covered"]), None)
    note(f"summary: {summary}")
    check(summary["missingSeats"] == 1 and short is not None, "exactly one seat is missing across the event")
    if short:
        note(f"flagged: {short['note']}")
    status, _ = call("DELETE", base + "/shift/S3", ngo)
    status, plan = call("GET", base + "/plan", ngo)
    check(status == 200 and plan["summary"]["missingSeats"] == 0, "removing S3 restores full coverage")
    note("a shift can also be edited in place with PUT /shift/{id}; assignments are re-checked")

    step(5, "Roles: an ordinary enrolled volunteer becomes coordinator, a second volunteer is checked in")
    status, initial_denied = call("GET", base + "/roster", vol_a)
    check(status == 403, "volunteer@example.test cannot access coordinator operations before promotion")
    graphql("mutation($e: String!) { enroll(input: {eventId: $e}) { id userId } }", moderator, {"e": event})
    status, mod_refused = call("PUT", base + "/coordinators", ngo, {"email": "moderator@example.test", "allShifts": True})
    check(status == 409 and mod_refused.get("code") == "NOT_VOLUNTEER",
          "moderator@example.test cannot be promoted to volunteer coordinator", str(mod_refused))
    status, refused = call("PUT", base + "/coordinators", ngo, {"email": "volunteer@example.test", "allShifts": True})
    check(status == 409 and refused.get("code") == "NOT_ENROLLED",
          "a volunteer who is not enrolled in this event cannot be made coordinator", str(refused))
    enrolled = graphql("mutation($e: String!) { enroll(input: {eventId: $e}) { id userId } }", vol_a, {"e": event})
    coordinator_id = enrolled["enroll"]["userId"]
    _, people = call("GET", base + "/people", ngo)
    ids = {p["displayName"]: p["personId"] for p in people}
    status, link_b = call("PUT", base + f"/people/{ids['Sam']}/account", ngo, {"email": "volunteer2@example.test"})
    check(status == 200, "volunteer2@example.test (Volunteer B) is linked to Sam on S1", str(link_b))
    status, link_a = call("PUT", base + f"/people/{ids['Alex']}/account", ngo, {"email": "volunteer@example.test"})
    check(status == 200, "volunteer@example.test (Volunteer A) is linked to Alex on S2", str(link_a))
    status, grant = call("PUT", base + "/coordinators", ngo, {"userId": coordinator_id, "shiftIds": ["S1"]})
    check(status == 200 and grant.get("state") == "ACTIVE",
          "volunteer@example.test enrolls and is promoted to coordinator for S1 only", str(grant))
    status, s2_denied = call("GET", base + "/roster/S2", vol_a)
    check(status == 403, "Volunteer A cannot access S2 while scoped to S1")
    status, caps = call("GET", base + "/access/me", vol_a)
    check(status == 200 and caps["role"] == "COORDINATOR" and caps["recordAttendance"]
          and not caps["exportHours"] and not caps["manageAccess"] and caps["shiftIds"] == ["S1"],
          "the coordinator may record attendance on S1 only, not export hours or manage access", str(caps))

    step(6, "Coordinator (Volunteer A) checks Volunteer B in by QR, keeps personal shift + QR, then covers S2")
    status, mine_a = call("GET", "/api/v1/shifts/mine", vol_a)
    here_a = next((e for e in mine_a if e["eventId"] == event), {"shifts": []})
    check(status == 200 and len(here_a["shifts"]) == 1 and here_a["shifts"][0]["shift"]["shiftId"] == "S2"
          and bool(here_a["shifts"][0].get("checkInCode")),
          "Volunteer A retains personal shift S2 and personal QR code after becoming coordinator")
    status, mine_b = call("GET", "/api/v1/shifts/mine", vol_b)
    here_b = next((e for e in mine_b if e["eventId"] == event), {"shifts": [{"shift": {}}]})
    own = here_b["shifts"][0]
    check(status == 200 and len(here_b["shifts"]) == 1 and own["shift"].get("shiftId") == "S1",
          "Volunteer B (Sam) sees only his own shift, with a QR check-in code")
    status, row = call("POST", base + "/roster/S1/scan", vol_a, {"code": own["checkInCode"]})
    check(status == 200 and row["status"] == "PRESENT" and row["minutes"] == 60,
          "Volunteer A scanning Volunteer B's code marks Sam present: 60 min", str(row))
    status, row = call("POST", base + "/roster/S1/scan", vol_a, {"code": own["checkInCode"]})
    check(status == 200 and row["minutes"] == 60 and row["rev"] == 1, "scanning again changes nothing")
    status, _ = call("PUT", base + "/coordinators", ngo, {"userId": coordinator_id, "allShifts": True})
    check(status == 200, "organizer expands Volunteer A scope to all shifts")
    status, row = call("POST", base + "/attendance", vol_a,
                       {"shiftId": "S2", "personId": ids["Alex"], "status": "LATE", "arrival": "09:15"})
    check(status == 200 and row["minutes"] == 165, "Alex late at 09:15: 165 min", str(row))
    status, row = call("POST", base + "/attendance", vol_a,
                       {"shiftId": "S2", "personId": ids["Rae"], "status": "ABSENT"})
    check(status == 200 and row["minutes"] == 0, "Rae absent: 0 min", str(row))
    status, hours = call("GET", base + "/hours", ngo)
    check(hours["totalMinutes"] == 225, f"hours worked so far: {hours['totalLabel']} (225 min)", str(hours))

    step(7, "Publish the public schedule and read it signed out")
    status, published = call("POST", base + "/publication", ngo)
    public = f"/api/v1/public/schedule/{published['publicId']}"
    status, page = call("GET", public)
    covered = {s["post"]: f"{s['assigned']}/{s['min']}" for s in page["shifts"]}
    note(f"{APP}{published['path']}  ->  coverage {covered}, hours {page['totals']['workedLabel']}")
    check(status == 200 and page["totals"]["workedMinutes"] == 225, "public total is 3 h 45 min")
    check(all(s["covered"] for s in page["shifts"]) and not leaks(page), "every shift covered, no personal data")

    step(8, "Correct Rae to present: totals follow, a retry changes nothing")
    for attempt in ("first save", "retry"):
        status, row = call("POST", base + "/attendance", ngo,
                           {"shiftId": "S2", "personId": ids["Rae"], "status": "PRESENT"})
        check(status == 200 and row["minutes"] == 180, f"Rae present ({attempt}): 180 min")
    _, page = call("GET", public)
    check(page["totals"]["workedMinutes"] == 405, f"public total is now {page['totals']['workedLabel']} (405 min)")

    step(9, "Export hours as CSV (organizer only)")
    status, csv = call("GET", base + "/hours.csv", ngo)
    for line in csv.strip().splitlines():
        note(line)
    check(status == 200 and csv.count("\n") == 4 and not leaks(csv), "one row per assignment, no contact data")

    step(10, "Who can see what")
    status, organizer_view = call("GET", base + "/people", ngo)
    check(status == 200 and "alex@example.invalid" in json.dumps(organizer_view)
          and any(p.get("age") for p in organizer_view), "organizer sees email, phone and age")
    other = create_event(ngo, moderator, f"Second event {stamp}")
    probes = {
        "coordinator": [("GET", base + "/people"), ("GET", base + "/roster"), ("GET", base + "/roster/S2"),
                        ("GET", base + "/roster/S2/replacements"), ("GET", "/api/v1/shifts/coordinated")],
        "volunteer": [("GET", "/api/v1/shifts/mine")],
        "anonymous": [("GET", public)],
    }
    for who, calls in probes.items():
        token = None if who == "anonymous" else tokens["volunteer" if who == "coordinator" else "volunteer2"]
        texts = [call(m, p, token) for m, p in calls]
        ok = all(s == 200 for s, _ in texts) and not any(leaks(t) for _, t in texts)
        check(ok, f"{who} gets {len(calls)} permitted response(s) with no email, phone or age")
    denied = [("coordinator", "GET", base + "/plan", "volunteer"), ("coordinator", "GET", base + "/access", "volunteer"),
              ("coordinator", "GET", base + "/hours.csv", "volunteer"),
              ("coordinator", "POST", base + "/publication", "volunteer"),
              ("coordinator", "PUT", base + "/shift/S9", "volunteer"),
              ("coordinator on another event", "GET", f"/api/v1/events/{other}/shifts/roster", "volunteer"),
              ("volunteer", "GET", base + "/people", "volunteer2"), ("volunteer", "GET", base + "/roster", "volunteer2"),
              ("volunteer", "POST", base + "/attendance", "volunteer2"), ("volunteer", "GET", base + "/hours", "volunteer2"),
              ("anonymous", "GET", base + "/people", None), ("anonymous", "GET", base + "/plan", None)]
    for who, method, path, role in denied:
        status, reply = call(method, path, tokens.get(role), {} if method != "GET" else None)
        check(status in (401, 403), f"{who} {method} {path.split('/shifts')[-1] or path} is refused ({status})")
    status, _ = call("DELETE", base + f"/coordinators/{coordinator_id}", ngo)
    check(status == 200, "organizer revokes Volunteer A coordinator access")
    status, _ = call("GET", base + "/roster", vol_a)
    check(status == 403, "revoked Volunteer A immediately loses coordinator roster access (403)")
    status, mine_after = call("GET", "/api/v1/shifts/mine", vol_a)
    here_after = next((e for e in mine_after if e["eventId"] == event), {"shifts": []})
    check(status == 200 and len(here_after["shifts"]) == 1 and bool(here_after["shifts"][0].get("checkInCode")),
          "revoked Volunteer A retains personal shift and QR code")
    other_ngo_story = call("GET", base + "/plan", tokens["admin"])[0]
    check(other_ngo_story in (401, 403), f"an unrelated account (admin) cannot read the plan ({other_ngo_story})")


# ---------------------------------------------------------------- messy data

SHIFTS_OK = b"ID,Zi,Inceput,Sfarsit,Post,Minim,Maxim\r\nS1,Sambata,09:00,10:00,Registration,1,1\r\n"

MESSY = {
    "UTF-8 BOM, CRLF, blank rows, quoted commas": (
        b"\xef\xbb\xbfname,email,phone,age,availability\r\n\r\n"
        b'"Doe, Jane",jane@example.invalid,+373 69 123 456,29,"Saturday 09:00-10:00, Sunday morning"\r\n,,,,\r\n   \r\n'
        b'Jane,JANE@example.invalid,069123456,29,Saturday morning\r\n'),
    "Windows-1252 and Latin-1 bytes (not UTF-8)": (
        b"name,email,phone,age,availability\n"
        b"Jos\xe9,jose@example.invalid,+373 79 000 001,31,S\xe2mb\xe3t\xe3 diminea\xfe\xe3\n"
        b"\x93Smart\x94 Quote,quote@example.invalid,,40,Saturday 9-10\n"),
    "weird availability text": (
        b"name,email,phone,age,availability\n"
        b"A1,a1@example.invalid,,20,whenever\nA2,a2@example.invalid,,20,Sat 25:00-99:00\n"
        b"A3,a3@example.invalid,,20,10-8 sat\nA4,a4@example.invalid,,20,\xf0\x9f\x99\x82 sometime maybe?\n"
        b"A5,a5@example.invalid,,20,ora 9 sambata\nA6,a6@example.invalid,,20,8.00-12.00 Saturday\n"
        b"A7,a7@example.invalid,,20,not Saturday, only Sunday evening\n" + b"A8,a8@example.invalid,,20," + b"x" * 5000 + b"\n"),
    "broken rows: missing and extra fields, unterminated quote": (
        b'name,email,phone,age,availability\nShort,short@example.invalid\n'
        b'Long,long@example.invalid,,30,Saturday morning,extra,more,cells\n'
        b'"Open quote,oops@example.invalid,,30,Saturday morning\nAfter,after@example.invalid,,30,Saturday morning\n'),
    "formulas, huge and negative ages, odd contacts": (
        b"name,email,phone,age,availability\n"
        b"=HYPERLINK(\"http://x\"),f@example.invalid,,999999999999,Saturday morning\n"
        b"-Neg,n@example.invalid,,-5,Saturday morning\n@Cmd,not-an-email,12,abc,Saturday morning\n"),
    "header only": b"name,email,phone,age,availability\n",
    "empty file": b"",
    "wrong headers, semicolon delimiter": b"nume;adresa;tel\nIon;ion@example.invalid;069111222\n",
    "binary garbage": bytes(random.Random(7).getrandbits(8) for _ in range(4000)),
}


def synthetic_signups(rows=150):
    """Deterministic fake sign-ups with duplicates, missing contacts and odd availability."""
    rng = random.Random(2026)
    answers = ["Saturday morning", "Saturday afternoon", "Saturday 09:00-12:00", "Sat all day", "Sunday morning",
               "when free", "", "Saturday 14.00-18.00", "sâmbătă dimineața", "Saturday and Sunday evening"]
    out = ["name,email,phone,age,availability"]
    for i in range(rows):
        n = rng.randrange(rows * 3 // 4)  # collisions create duplicates
        email = f"person{n}@example.invalid" if rng.random() > 0.15 else ""
        phone = f"+373 69 {100000 + n:06d}" if rng.random() > 0.3 else ""
        out.append(f"Person {n},{email},{phone},{rng.randrange(16, 70)},{rng.choice(answers)}")
        if rng.random() < 0.05:
            out.append("")
    return "\r\n".join(out).encode()


def messy(tokens):
    ngo, moderator = tokens["ngo"], tokens["moderator"]
    signup = (FIXTURES / "signup.csv").read_bytes()
    shifts = (FIXTURES / "intake" / "demo.csv").read_bytes()
    event = create_event(ngo, moderator, f"Messy data {time.strftime('%H:%M:%S')}")
    base = f"/api/v1/events/{event}/shifts"

    step("M1", "Save a good roster first, so we can prove bad files never damage it")
    status, shown = preview(event, ngo, signup, shifts)
    status, saved = commit(event, ngo, shown)
    check(status == 200 and saved["imported"] == 3, "3 volunteers saved")
    _, before = call("GET", base + "/plan", ngo)

    step("M2", "Throw broken files at the importer (nothing may crash, errors must be readable)")
    for label, data in MESSY.items():
        status, reply = preview(event, ngo, data, SHIFTS_OK)
        if status == 200:
            counts = reply["counts"]
            note(f"{label}: read {counts['rows']} rows, {counts['identities']} people, "
                 f"{counts['review']} flagged for review, {len(reply['issues'])} issue(s)")
            check(True, f"{label}: handled")
        else:
            message = reply.get("message") if isinstance(reply, dict) else None
            note(f"{label}: refused with {status} - {message}")
            check(status < 500 and message and reply.get("code"), f"{label}: clear {status} error")
    for label, volunteers, shift_file in (
        ("inverted times, min above max, duplicate ids",
         signup, b"ID,Zi,Inceput,Sfarsit,Post,Minim,Maxim\nS1,Sat,12:00,09:00,Bad,3,1\nS1,Sat,09:00,10:00,Dup,1,1\n,,,,,,\n"),
        ("empty shifts file", signup, b""),
        ("shifts file with unknown weekday", signup, b"ID,Zi,Inceput,Sfarsit,Post,Minim,Maxim\nS9,Blursday,09:00,10:00,X,1,1\n"),
        ("file over the 1 MiB limit", b"name,email,phone,age,availability\n" + b"x," * 600000, SHIFTS_OK),
    ):
        status, reply = preview(event, ngo, volunteers, shift_file)
        message = reply.get("message") if isinstance(reply, dict) else None
        check(status < 500, f"{label}: answered {status}" + (f" - {message}" if message else ""))
    status, _ = call("POST", base + "/preview", ngo, raw=b"not multipart", content_type="text/plain")
    check(status < 500, f"a request that is not a file upload: answered {status}")
    status, reply = call("POST", base + "/import", ngo, {"previewId": "does-not-exist", "expectedRevision": 0})
    check(status in (400, 404, 409), f"committing an unknown preview is refused ({status})")

    step("M3", "The good roster is untouched")
    _, after = call("GET", base + "/plan", ngo)
    check(after["revision"] == before["revision"] == 1, "revision still 1")
    check(after == before, "the saved people and plan did not change")
    status, plan = call("POST", base + "/plan/generate", ngo, {})
    check(status == 200 and plan["summary"]["missingSeats"] == 0, "planning still works")

    step("M4", "A larger messy sign-up sheet: 150 rows, duplicates, blanks, odd availability")
    sheet = synthetic_signups()
    other = create_event(ngo, moderator, f"Large messy {time.strftime('%H:%M:%S')}")
    started = time.time()
    status, shown = preview(other, ngo, sheet, shifts)
    counts = shown.get("counts", {}) if status == 200 else {}
    note(f"{counts} in {time.time() - started:.1f}s")
    check(status == 200 and counts["rows"] > 140 and counts["merged"] > 0, "duplicates merged, blank lines skipped")
    status, saved = commit(other, ngo, shown)
    check(status == 200, f"saved {saved.get('imported')} volunteers, {saved.get('skipped')} left out for review")
    status, plan = call("POST", f"/api/v1/events/{other}/shifts/plan/generate", ngo, {})
    check(status == 200 and plan["summary"]["missingSeats"] == 0, "the plan covers both shifts from the messy sheet")
    _, people = call("GET", f"/api/v1/events/{other}/shifts/people", ngo)
    unsafe = [p["displayName"] for p in people if str(p["displayName"]).startswith(("=", "+", "-", "@"))]
    note(f"names that look like formulas are exported safely: {unsafe or 'none present'}")
    status, csv = call("GET", f"/api/v1/events/{other}/shifts/hours.csv", ngo)
    check(status == 200 and not any(line.startswith(("=", "+", "@")) for line in csv.splitlines()),
          "exported CSV has no formula cells")


# ---------------------------------------------------------------- main

def main():
    global PAUSE
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--only", choices=("story", "messy"))
    parser.add_argument("--pause", action="store_true")
    options = parser.parse_args()
    PAUSE = options.pause
    say("\033[1mVolunteer shift planner demo\033[0m  " + APP)
    try:
        status = call("GET", "/")[0]
        tokens = {role: login(role) for role in ("ngo", "moderator", "volunteer", "volunteer2", "admin")}
    except (URLError, OSError, AssertionError) as error:
        say(f"Cannot reach or log in to the stack at {APP} ({error}).\n"
            "Start it with: docker compose up --build --wait")
        return 2
    note("logged in with Keycloak as ngo (organizer), moderator (approver), volunteer (A->coordinator), volunteer2 (B) and admin")
    if options.only != "messy":
        story(tokens)
    if options.only != "story":
        say("\n\033[1mMessy data\033[0m")
        messy(tokens)
    say("\n" + ("All checks passed." if not FAILED else f"{len(FAILED)} check(s) failed:\n  - " + "\n  - ".join(FAILED)))
    return 1 if FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
