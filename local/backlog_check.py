"""Live checks for the backlog fixes: double-booking, cover, access scope, publication changes,
strategy comparison and the signup-sheet upload guard. Run after the stack is up:

  DEMO_APP=http://localhost:4201 DEMO_KEYCLOAK=http://localhost:8082 python3 local/backlog_check.py

It reuses the logins and helpers of local/demo.py and creates its own events each run.
"""
import sys
import time
import uuid

import demo
from demo import FIXTURES, call, check, commit, create_event, login, preview, say, step

SIGNUP = (FIXTURES / "signup.csv").read_bytes()
DEMO_SHIFTS = (FIXTURES / "intake" / "demo.csv").read_bytes()
SHORTAGE = (FIXTURES / "intake" / "shortage.csv").read_bytes()
SPARE = SIGNUP + b"Dee,dee@example.invalid,+1 202-555-0199,25,Saturday 09:00-12:00\n"


def seats(plan):
    return {v["shift"]["shiftId"]: sorted(s["personId"] for s in v["volunteers"]) for v in plan["shifts"]}


def double_booked(plan):
    held = {}
    for view in plan["shifts"]:
        for seat in view["volunteers"]:
            held.setdefault(seat["personId"], []).append(view["shift"])
    for shifts in held.values():
        for a in shifts:
            for b in shifts:
                if a is not b and a["day"] == b["day"] and a["start"] < b["end"] and b["start"] < a["end"]:
                    return True
    return False


def imported(ngo, moderator, title, signup, shifts):
    event = create_event(ngo, moderator, f"{title} {time.strftime('%H:%M:%S')}")
    status, shown = preview(event, ngo, signup, shifts)
    commit(event, ngo, shown)
    return event, f"/api/v1/events/{event}/shifts"


def main():
    tokens = {role: login(role) for role in ("ngo", "moderator", "volunteer")}
    ngo, moderator = tokens["ngo"], tokens["moderator"]

    step(1, "Shortage fixture: one seat open, nobody booked twice")
    event, base = imported(ngo, moderator, "Backlog shortage", SIGNUP, SHORTAGE)
    _, plan = call("POST", base + "/plan/generate", ngo, {})
    check(plan["summary"]["missingSeats"] == 1 and not double_booked(plan), "exactly one missing seat, zero overlaps")
    _, again = call("POST", base + "/plan/generate", ngo, {"preview": True})
    check(again["saved"] is False and again["summary"] == plan["summary"], "a preview leaves the saved plan alone")

    step(2, "Strategy comparison from one plan version")
    event, base = imported(ngo, moderator, "Backlog compare", SPARE, DEMO_SHIFTS)
    status, versus = call("POST", base + "/plan/compare", ngo, {})
    names = [s["strategy"] for s in versus.get("strategies", [])]
    check(status == 200 and names == ["MINIMUM", "OPTIONAL_FILLED"], "two strategies returned", str(versus))
    check(versus["strategies"][1]["assignedSeats"] >= versus["strategies"][0]["assignedSeats"], "optional fills never reduce seats")
    check(call("GET", base + "/plan", ngo)[1]["summary"]["assignedSeats"] == 0, "comparing saved nothing")
    check(call("POST", base + "/plan/compare", tokens["volunteer"], {})[0] == 403, "volunteers cannot compare")

    step(3, "Coordinator scope must be explicit")
    status, reply = call("PUT", base + "/coordinators", ngo, {"email": "moderator@example.test"})
    check(status == 400 and reply["code"] == "SCOPE_REQUIRED", "no scope is refused", str(reply))
    status, reply = call("PUT", base + "/coordinators", ngo, {"email": "moderator@example.test", "shiftIds": []})
    check(status == 400 and reply["code"] == "SCOPE_REQUIRED", "empty shiftIds is refused", str(reply))
    status, reply = call("PUT", base + "/coordinators", ngo, {"email": "moderator@example.test", "shiftIds": ["S1"]})
    check(status == 200 and reply["allShifts"] is False, "one shift granted", str(reply))
    check(call("GET", base + "/roster/S2", moderator)[0] == 403, "S2 stays closed to that coordinator")
    check(call("GET", base + "/roster/S1", moderator)[0] in (200, 404), "S1 is reachable")
    _, mine = call("GET", "/api/v1/shifts/coordinated", moderator)
    check(any(e["eventId"] == event and e["shiftIds"] == ["S1"] and e["allShifts"] is False for e in mine), "coordinated lists the scope")
    status, reply = call("PUT", base + "/coordinators", ngo, {"email": "moderator@example.test", "allShifts": True})
    check(status == 200 and reply["allShifts"] is True, "whole event only with allShifts", str(reply))

    step(4, "Covering an absence keeps the headcount within the maximum")
    _, people = call("GET", base + "/people", ngo)
    ids = {p["displayName"]: p["personId"] for p in people}
    _, plan = call("POST", base + "/plan/generate", ngo, {"fillOptional": False})
    hall_ids = seats(plan)["S2"]
    spare = next(name for name in ("Alex", "Rae", "Dee") if ids[name] not in hall_ids)
    absent = next(name for name in ("Alex", "Rae", "Dee") if ids[name] in hall_ids)
    call("POST", base + "/attendance", moderator, {"shiftId": "S2", "personId": ids[absent], "status": "ABSENT"})
    _, who = call("GET", base + "/roster/S2/replacements", moderator)
    check([p["label"] for p in who] == [spare], f"{spare} is the only candidate", str(who))
    status, roster = call("POST", base + "/roster/S2/cover", moderator, {"personId": ids[spare]})
    check(status == 200 and len(roster["rows"]) == 3, f"{spare} covers {absent}'s seat", str(roster))
    status, retry = call("POST", base + "/roster/S2/cover", moderator, {"personId": ids[spare]})
    check(status == 200 and len(retry["rows"]) == 3, "a retry changes nothing", str(retry))
    _, published = call("POST", base + "/publication", ngo)
    _, page = call("GET", f"/api/v1/public/schedule/{published['publicId']}")
    hall = next(s for s in page["shifts"] if s["shiftId"] == "S2")
    check(hall["assigned"] <= hall["max"], f"public headcount {hall['assigned']}/{hall['max']}", str(hall))
    status, reply = call("POST", base + "/attendance", moderator, {"shiftId": "S2", "personId": ids[absent], "status": "PRESENT"})
    check(status == 409 and reply["code"] == "CAPACITY_EXCEEDED_WITH_REPLACEMENT", f"{absent} cannot return into a covered seat", str(reply))

    step(5, "Publication reports what changed, even a post rename")
    _, state = call("GET", base + "/publication", ngo)
    check(state["unpublishedChanges"] is False, "published copy matches the draft")
    call("PUT", base + "/shift/S1", ngo, {"day": "SAT", "start": "09:00", "end": "10:00", "post": "Welcome desk", "min": 1, "max": 1})
    _, state = call("GET", base + "/publication", ngo)
    check(state["unpublishedChanges"] is True and [c["kind"] for c in state["changes"]] == ["POST"], "rename flagged", str(state))
    check(call("GET", f"/api/v1/public/schedule/{published['publicId']}")[1]["shifts"][0]["post"] != "Welcome desk", "public copy unchanged until republished")

    step(6, "Signup sheets cannot be attached to an event")
    boundary = uuid.uuid4().hex
    def upload(name, ctype, data):
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                f"Content-Type: {ctype}\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
        return call("POST", f"/api/v1/events/{event}/files?type=ATTACHMENT&index=0", ngo, raw=body,
                    content_type="multipart/form-data; boundary=" + boundary)
    status, reply = upload("volunteers.csv", "text/csv", SIGNUP)
    check(status == 422 and "signup sheet" in str(reply), "signup.csv is refused", f"{status} {reply}")
    status, reply = upload("rules.txt", "text/plain", b"Bring water. Arrive at 09:00.")
    check(status != 422, "an ordinary attachment is not blocked", f"{status}")

    say("\n" + ("All backlog checks passed." if not demo.FAILED else f"{len(demo.FAILED)} failed:\n  - " + "\n  - ".join(demo.FAILED)))
    return 1 if demo.FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
