import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import ai_shift_agent as agent


class FakeLMClient:
    """Deterministic fake LM Studio client for unit tests."""

    model = "fake-qwen3"

    def chat(self, messages, tools=None, response_format=None, temperature=0.0, max_tokens=1200):
        items = json.loads(messages[-1]["content"])
        out = []
        for it in items:
            txt = it["text"].lower()
            if "morning" in txt or "dimineata" in txt:
                out.append({"id": it["id"], "status": "OK", "windows": [{"day": "SAT", "start": "09:00", "end": "12:00"}], "reason": "morning"})
            elif "09:00-10:00" in txt:
                out.append({"id": it["id"], "status": "OK", "windows": [{"day": "SAT", "start": "09:00", "end": "10:00"}], "reason": "explicit"})
            elif "09:00-12:00" in txt:
                out.append({"id": it["id"], "status": "OK", "windows": [{"day": "SAT", "start": "09:00", "end": "12:00"}], "reason": "explicit"})
            else:
                out.append({"id": it["id"], "status": "AMBIGUOUS_REVIEW", "windows": [], "reason": "unclear"})
        return {"choices": [{"message": {"content": json.dumps(out)}}]}


class AiShiftAgentTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(__file__).resolve().parent.parent

    def test_phone_and_email_normalization_and_signup_merge(self):
        self.assertEqual(agent.phone_key("+373 69 502 816"), "+37369502816")
        self.assertEqual(agent.phone_key("069 502 816"), "+37369502816")
        self.assertEqual(agent.phone_key("69502816"), "+37369502816")
        self.assertEqual(agent.phone_key("0037369502816"), "+37369502816")

        shifts = agent.parse_shifts_csv(self.root / "fixtures/intake/demo.csv")
        people = agent.resolve_identities(self.root / "fixtures/signup.csv", shifts)
        self.assertEqual(len(people), 5)
        alex = next(p for p in people if p.display_name == "Alex")
        self.assertEqual(alex.source_rows, [2, 3, 4])
        self.assertEqual(sorted(alex.merged_by), ["email", "telefon"])

    @unittest.skipUnless(
        (Path(__file__).resolve().parent.parent / "fixtures/intake/hackathon-volunteers.csv").exists(),
        "organizers' sign-up sheet is not committed",
    )
    def test_hackathon_csv_identity_merge_count(self):
        shifts = agent.parse_shifts_csv(self.root / "fixtures/intake/hackathon-shifts.csv")
        people = agent.resolve_identities(self.root / "fixtures/intake/hackathon-volunteers.csv", shifts)
        self.assertEqual(len(shifts), 14)
        self.assertEqual(len(people), 120)

    def test_rehearsal_schedule_assigns_sam_to_registration_and_alex_rae_to_hall(self):
        shifts = agent.parse_shifts_csv(self.root / "fixtures/intake/demo.csv")
        people = agent.resolve_identities(self.root / "fixtures/signup.csv", shifts)
        stats = agent.analyze_and_assign_availability(FakeLMClient(), people, shifts, verbose=False)
        self.assertEqual(stats["schedulable_people"], 3)

        sched = agent.schedule_shifts(shifts, people, fill_optional=True)
        self.assertEqual(sched["shortages"], [])
        by_shift = {s["shiftId"]: [a["displayName"] for a in s["assigned"]] for s in sched["shifts"]}
        self.assertEqual(by_shift["S1"], ["Sam"])
        self.assertEqual(sorted(by_shift["S2"]), ["Alex", "Rae"])

    def test_backtracking_displacement_and_preferred_post_swap(self):
        shifts = [
            agent.Shift("A", "SAT", "08:00", "12:00", "Info-point", 1, 1),
            agent.Shift("B", "SAT", "08:00", "12:00", "Logistica", 1, 1),
        ]
        p1 = agent.PersonRecord("p1", "One", "a@b.cd", "", 20, "Logistica", "", "", "sat", [1],
                                windows=[agent.TimeWindow("SAT", "08:00", "12:00")], ai_status="OK")
        p2 = agent.PersonRecord("p2", "Two", "c@d.ef", "", 21, "Info-point", "", "", "sat", [2],
                                windows=[agent.TimeWindow("SAT", "08:00", "12:00")], ai_status="OK")
        sched = agent.schedule_shifts(shifts, [p1, p2], fill_optional=True)
        by_shift = {s["shiftId"]: [a["personId"] for a in s["assigned"]] for s in sched["shifts"]}
        self.assertEqual(by_shift["A"], ["p2"])
        self.assertEqual(by_shift["B"], ["p1"])
        self.assertEqual(sched["summary"]["preferredPostMatched"], 2)

    def test_guardrails_fail_closed_on_dayless_and_fix_negation(self):
        bounds = {"SAT": ("08:00", "20:00"), "SUN": ("08:00", "23:00")}
        st, win, _ = agent.apply_safety_guardrails(
            "dimineața", "OK", [agent.TimeWindow("SAT", "08:00", "12:00")], "guessed", bounds
        )
        self.assertEqual(st, "AMBIGUOUS_REVIEW")
        self.assertEqual(win, [])

        st2, win2, _ = agent.apply_safety_guardrails(
            "nu pot duminică", "INFERRED_REVIEW", [agent.TimeWindow("SUN", "08:00", "23:00")], "bad", bounds
        )
        self.assertEqual(st2, "INFERRED_REVIEW")
        self.assertEqual(win2, [agent.TimeWindow("SAT", "08:00", "20:00")])


if __name__ == "__main__":
    unittest.main()
