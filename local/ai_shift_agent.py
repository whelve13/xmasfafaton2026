#!/usr/bin/env python3
"""Local LM Studio AI agent for volunteer CSV availability analysis and shift scheduling.

Workflow:
1. Read volunteers CSV and shifts CSV (UTF-8 / BOM / Windows-1250/1251/1252, RO or EN headers).
2. Resolve volunteer identities ("se uita a cui ii") via transitive email/phone union-find,
   keeping newest timestamp values and source row references per personId.
3. Run a local LM Studio agent (tool-calling loop + structured JSON extraction) to analyze
   free-text availability and notes, assigning SAT/SUN free time windows to each personId.
4. Run a deterministic constraint-satisfaction & backtracking shift scheduling algorithm
   (scarce-first minimums with displacement backtracking, balanced optional fill, and
   preferred-post swaps) to produce a recommended shift schedule.

Uses Python 3 standard library only. Talks to LM Studio's OpenAI-compatible API
(default: http://localhost:1234/v1).
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.request
import uuid
from collections import defaultdict
from dataclasses import asdict, dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any


if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass


DEFAULT_LM_URL = os.environ.get("LM_STUDIO_URL", "http://localhost:1234/v1")
DEFAULT_MODEL = os.environ.get("LM_STUDIO_MODEL", "qwen/qwen3-1.7b")
VALID_SHIRT_SIZES = {"XS", "S", "M", "L", "XL", "XXL"}
EMAIL_RE = re.compile(r"^[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+$")
TIME_RE = re.compile(r"^([01]?\d|2[0-3]):([0-5]\d)$")

DAY_SYNONYMS = {
    "sambata": "SAT",
    "samb": "SAT",
    "saturday": "SAT",
    "sat": "SAT",
    "суббота": "SAT",
    "субботу": "SAT",
    "duminica": "SUN",
    "dum": "SUN",
    "sunday": "SUN",
    "sun": "SUN",
    "воскресенье": "SUN",
}

VOLUNTEER_ALIASES = {
    "timestamp": {"timestamp", "marca temporala", "data", "submitted at"},
    "name": {"name", "nume", "nume complet", "full name", "voluntar"},
    "email": {"email", "e-mail", "mail"},
    "phone": {"phone", "telefon", "tel", "numar telefon"},
    "age": {"age", "varsta"},
    "availability": {"availability", "disponibilitate", "zile disponibile", "orar"},
    "preferred_post": {"preferred post", "preferredpost", "post preferat", "post"},
    "shirt": {"shirt", "t-shirt", "marime tricou", "tricou"},
    "notes": {"notes", "observatii", "comentarii", "mentions"},
}

SHIFT_ALIASES = {
    "shift_id": {"id", "shiftid", "shift_id", "cod"},
    "day": {"day", "zi", "ziua"},
    "start": {"start", "inceput", "ora inceput", "from"},
    "end": {"end", "sfarsit", "ora sfarsit", "to"},
    "post": {"post", "role", "rol", "locatie"},
    "min": {"min", "minim", "minimum"},
    "max": {"max", "maxim", "maximum"},
}


@dataclass(frozen=True)
class TimeWindow:
    day: str  # "SAT" or "SUN"
    start: str  # "HH:MM"
    end: str  # "HH:MM"

    def covers(self, shift: Shift) -> bool:
        return self.day == shift.day and self.start <= shift.start and self.end >= shift.end


@dataclass(frozen=True)
class Shift:
    shift_id: str
    day: str  # "SAT" or "SUN"
    start: str  # "HH:MM"
    end: str  # "HH:MM"
    post: str
    min_count: int
    max_count: int

    def collides(self, other: Shift) -> bool:
        return self.day == other.day and self.start < other.end and other.start < self.end


@dataclass
class SignupRow:
    row: int
    timestamp: str
    name: str
    email: str
    phone: str
    age: str
    availability: str
    preferred_post: str
    shirt: str
    notes: str


@dataclass
class PersonRecord:
    person_id: str
    display_name: str
    email: str
    phone: str
    age: int | None
    preferred_post: str
    shirt: str
    notes: str
    raw_availability: str
    source_rows: list[int]
    merged_by: list[str] = field(default_factory=list)
    windows: list[TimeWindow] = field(default_factory=list)
    ai_status: str = "PENDING"  # OK | INFERRED_REVIEW | AMBIGUOUS_REVIEW | NO_CONTACT_REVIEW | NO_NAME_REVIEW
    ai_reason: str = ""
    warnings: list[str] = field(default_factory=list)

    @property
    def schedulable(self) -> bool:
        has_contact = bool(self.email or self.phone)
        return bool(self.display_name and has_contact and self.windows)

    def available_for(self, shift: Shift) -> bool:
        return any(w.covers(shift) for w in self.windows)


def fold_text(value: str) -> str:
    """Lowercase, strip accents (diacritics), and collapse whitespace."""
    nfd = unicodedata.normalize("NFD", value.strip().lower())
    without_accents = "".join(ch for ch in nfd if unicodedata.category(ch) != "Mn")
    without_accents = without_accents.replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
    return re.sub(r"\s+", " ", without_accents).strip()


def decode_csv_bytes(raw: bytes) -> str:
    """Decode CSV bytes trying UTF-16 BOM, UTF-8/BOM, then cp1250/cp1251/cp1252."""
    if raw.startswith((b"\xff\xfe", b"\xfe\xff")):
        return raw.decode("utf-16")
    if raw.startswith(b"\xef\xbb\xbf"):
        return raw[3:].decode("utf-8")
    try:
        return raw.decode("utf-8")
    except UnicodeDecodeError:
        pass
    cyrillic_bytes = sum(1 for b in raw if 0xC0 <= b <= 0xFF)
    ro_bytes = sum(1 for b in raw if b in (0xE3, 0xC3, 0xBA, 0xAA, 0xFE, 0xDE, 0xEE, 0xCE, 0xE2, 0xC2))
    order = ["cp1251", "cp1250", "cp1252"] if cyrillic_bytes > ro_bytes * 2 else ["cp1250", "cp1252", "cp1251"]
    for enc in order:
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", errors="replace")


def read_csv_rows(path: Path, aliases: dict[str, set[str]]) -> list[dict[str, str]]:
    """Read a CSV file with auto-detected delimiter and header mapping."""
    text = decode_csv_bytes(path.read_bytes())
    lines = [ln for ln in text.splitlines() if ln.strip()]
    if not lines:
        return []
    sample = "\n".join(lines[:5])
    try:
        dialect = csv.Sniffer().sniff(sample, delimiters=",;\t")
    except csv.Error:
        dialect = csv.excel
    reader = csv.reader(io.StringIO("\n".join(lines)), dialect=dialect)
    raw_rows = list(reader)
    if not raw_rows:
        return []

    headers = [fold_text(h) for h in raw_rows[0]]
    col_map: dict[str, int] = {}
    for canonical, options in aliases.items():
        for idx, h in enumerate(headers):
            if h in options and canonical not in col_map:
                col_map[canonical] = idx
                break

    mapped: list[dict[str, str]] = []
    for line_no, cells in enumerate(raw_rows[1:], start=2):
        if not any(c.strip() for c in cells):
            continue
        item = {"_line": str(line_no)}
        for canonical, idx in col_map.items():
            item[canonical] = cells[idx].strip() if idx < len(cells) else ""
        for canonical in aliases:
            item.setdefault(canonical, "")
        mapped.append(item)
    return mapped


def normalize_clock(value: str) -> str | None:
    m = re.match(r"^([01]?\d|2[0-3])(?::([0-5]\d))?$", value.strip())
    if not m:
        return None
    hh = m.group(1).zfill(2)
    mm = m.group(2) or "00"
    return f"{hh}:{mm}"


def normalize_day(value: str) -> str | None:
    return DAY_SYNONYMS.get(fold_text(value).rstrip("."))


def parse_shifts_csv(path: Path) -> list[Shift]:
    rows = read_csv_rows(path, SHIFT_ALIASES)
    shifts: list[Shift] = []
    seen_ids: set[str] = set()
    for r in rows:
        sid = r["shift_id"].strip()
        day = normalize_day(r["day"])
        start = normalize_clock(r["start"])
        end = normalize_clock(r["end"])
        post = r["post"].strip()
        try:
            mn = int(r["min"])
            mx = int(r["max"])
        except ValueError:
            continue
        if not sid or not post or not day or not start or not end or start >= end or mn < 0 or mx < mn:
            continue
        if sid.lower() in seen_ids:
            continue
        seen_ids.add(sid.lower())
        shifts.append(Shift(sid, day, start, end, post, mn, mx))
    shifts.sort(key=lambda s: (s.day, s.start, s.shift_id))
    return shifts


def email_key(value: str) -> str | None:
    v = value.strip().lower()
    return v if EMAIL_RE.match(v) else None


def phone_key(value: str) -> str | None:
    num = re.sub(r"[\s\u00a0().-]", "", value)
    num = re.sub(r"^00(?=[1-9])", "+", num)
    if re.match(r"^0[1-9]\d{7}$", num):
        return "+373" + num[1:]
    if re.match(r"^[1-9]\d{7}$", num):
        return "+373" + num
    if re.match(r"^\+?373[1-9]\d{7}$", num):
        return "+" + num.lstrip("+")
    if num.startswith("+373"):
        return None
    if re.match(r"^\+[1-9]\d{7,14}$", num):
        return num
    return None


def row_keys(row: SignupRow) -> list[str]:
    return [k for k in (email_key(row.email), phone_key(row.phone)) if k is not None]


def parse_timestamp(value: str, month_first: bool) -> datetime | None:
    s = value.strip()
    if not s:
        return None
    # ISO first
    for fmt in ("%Y-%m-%d %H:%M:%S", "%Y-%m-%d %H:%M", "%Y-%m-%dT%H:%M:%S", "%Y-%m-%dT%H:%M"):
        try:
            return datetime.strptime(s, fmt)
        except ValueError:
            pass
    fmts = (
        ["%m/%d/%Y %H:%M:%S", "%m/%d/%Y %H:%M", "%m/%d/%Y"]
        if month_first
        else ["%d/%m/%Y %H:%M:%S", "%d/%m/%Y %H:%M", "%d/%m/%Y", "%d.%m.%Y %H:%M:%S", "%d.%m.%Y %H:%M", "%d.%m.%Y"]
    )
    for fmt in fmts:
        try:
            return datetime.strptime(s, fmt)
        except ValueError:
            continue
    return None


def detect_month_first(rows: list[SignupRow]) -> bool:
    for r in rows:
        m = re.match(r"^(\d{1,2})/(\d{1,2})/(\d{4})", r.timestamp.strip())
        if m:
            first, second = int(m.group(1)), int(m.group(2))
            if second > 12 and first <= 12:
                return True
            if first > 12 and second <= 12:
                return False
    return False


def best_display_name(names_newest_first: list[str]) -> str:
    cleaned = [re.sub(r"\s+", " ", n.strip()) for n in names_newest_first if n.strip()]
    if not cleaned:
        return ""
    for n in cleaned:
        if n != n.upper() and n != n.lower():
            return n
    words = cleaned[0].lower().split(" ")
    return " ".join("-".join(p[:1].upper() + p[1:] for p in w.split("-")) for w in words)


def resolve_identities(volunteers_csv: Path, shifts: list[Shift]) -> list[PersonRecord]:
    """Read volunteer CSV, merge duplicates transitively by email/phone, newest wins."""
    raw_dicts = read_csv_rows(volunteers_csv, VOLUNTEER_ALIASES)
    signups = [
        SignupRow(
            row=int(d["_line"]),
            timestamp=d["timestamp"],
            name=d["name"],
            email=d["email"],
            phone=d["phone"],
            age=d["age"],
            availability=d["availability"],
            preferred_post=d["preferred_post"],
            shirt=d["shirt"],
            notes=d["notes"],
        )
        for d in raw_dicts
    ]
    if not signups:
        return []

    month_first = detect_month_first(signups)
    parent = list(range(len(signups)))

    def find(i: int) -> int:
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    owner: dict[str, int] = {}
    for idx, row in enumerate(signups):
        for k in row_keys(row):
            if k in owner:
                parent[find(idx)] = find(owner[k])
            else:
                owner[k] = idx

    groups: dict[int, list[SignupRow]] = defaultdict(list)
    for idx, row in enumerate(signups):
        groups[find(idx)].append(row)

    known_posts = {fold_text(s.post): s.post for s in shifts}
    people: list[PersonRecord] = []

    for group in groups.values():
        scored = [(parse_timestamp(r.timestamp, month_first) or datetime.min, r.row, r) for r in group]
        scored.sort(key=lambda t: (t[0], t[1]), reverse=True)
        newest_rows = [t[2] for t in scored]

        def pick_newest(getter) -> str:
            for r in newest_rows:
                val = getter(r).strip()
                if val:
                    return val
            return ""

        keys_all = [k for r in newest_rows for k in row_keys(r)]
        unique_keys = sorted(set(keys_all))
        seed = "|".join(unique_keys) if unique_keys else f"row:{newest_rows[0].row}"
        pid = "p_" + str(uuid.uuid5(uuid.NAMESPACE_URL, f"volunteer:{seed}"))[:12]

        key_counts: dict[str, int] = defaultdict(int)
        for k in keys_all:
            key_counts[k] += 1
        merged_by = sorted({("telefon" if k.startswith("+") else "email") for k, c in key_counts.items() if c > 1})

        email_val = pick_newest(lambda r: email_key(r.email) or "")
        phone_val = pick_newest(lambda r: phone_key(r.phone) or "")
        age_raw = pick_newest(lambda r: r.age if r.age.strip().isdigit() and 1 <= int(r.age.strip()) <= 120 else "")
        age_val = int(age_raw) if age_raw else None
        raw_post = pick_newest(lambda r: r.preferred_post)
        post_val = known_posts.get(fold_text(raw_post), "")
        shirt_val = pick_newest(lambda r: r.shirt.upper() if r.shirt.strip().upper() in VALID_SHIRT_SIZES else "")
        notes_val = " | ".join(dict.fromkeys(r.notes.strip() for r in newest_rows if r.notes.strip()))
        avail_val = pick_newest(lambda r: r.availability)
        disp_name = best_display_name([r.name for r in newest_rows])

        warnings: list[str] = []
        if not disp_name:
            warnings.append("Lipsește numele.")
        if not (email_val or phone_val):
            warnings.append("Lipsește un email sau telefon valid.")
        if raw_post and not post_val:
            warnings.append(f"Post preferat necunoscut: {raw_post}")
        if age_val is not None and age_val < 18:
            warnings.append("Minor (<18 ani): verificați acordul părinților.")

        people.append(
            PersonRecord(
                person_id=pid,
                display_name=disp_name,
                email=email_val,
                phone=phone_val,
                age=age_val,
                preferred_post=post_val,
                shirt=shirt_val,
                notes=notes_val,
                raw_availability=avail_val,
                source_rows=sorted(r.row for r in newest_rows),
                merged_by=merged_by,
                warnings=warnings,
            )
        )

    people.sort(key=lambda p: (p.source_rows[0], p.person_id))
    return people


def shift_bounds(shifts: list[Shift]) -> dict[str, tuple[str, str]]:
    by_day: dict[str, list[Shift]] = defaultdict(list)
    for s in shifts:
        by_day[s.day].append(s)
    return {day: (min(s.start for s in items), max(s.end for s in items)) for day, items in sorted(by_day.items())}


def merge_windows(windows: list[TimeWindow]) -> list[TimeWindow]:
    if not windows:
        return []
    ordered = sorted(windows, key=lambda w: (w.day, w.start, w.end))
    merged = [ordered[0]]
    for w in ordered[1:]:
        last = merged[-1]
        if w.day == last.day and w.start <= last.end:
            merged[-1] = TimeWindow(last.day, last.start, max(last.end, w.end))
        else:
            merged.append(w)
    return merged


# --- LM Studio Client & Local Agent ---

class LMStudioClient:
    def __init__(self, base_url: str = DEFAULT_LM_URL, model: str = DEFAULT_MODEL, timeout: int = 120):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout

    def list_models(self) -> list[str]:
        req = urllib.request.Request(f"{self.base_url}/models", method="GET")
        with urllib.request.urlopen(req, timeout=15) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return [item["id"] for item in data.get("data", [])]

    def chat(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        response_format: dict[str, Any] | None = None,
        temperature: float = 0.0,
        max_tokens: int = 1200,
    ) -> dict[str, Any]:
        payload: dict[str, Any] = {
            "model": self.model,
            "messages": messages,
            "temperature": temperature,
            "max_tokens": max_tokens,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"
        if response_format:
            payload["response_format"] = response_format
        req = urllib.request.Request(
            f"{self.base_url}/chat/completions",
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            body = exc.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"LM Studio HTTP {exc.code}: {body}") from exc


def strip_json_fences(text: str) -> str:
    text = re.sub(r"<think>.*?</think>", "", text, flags=re.DOTALL).strip()
    m = re.search(r"```(?:json)?\s*(.*?)```", text, flags=re.DOTALL)
    if m:
        return m.group(1).strip()
    return text


def build_availability_prompt(bounds: dict[str, tuple[str, str]]) -> str:
    sat_b = bounds.get("SAT")
    sun_b = bounds.get("SUN")
    sat_str = f"{sat_b[0]}-{sat_b[1]}" if sat_b else "NONE (no shifts on SAT)"
    sun_str = f"{sun_b[0]}-{sun_b[1]}" if sun_b else "NONE (no shifts on SUN)"
    sat_start, sat_end = sat_b or ("08:00", "20:00")
    sun_start, sun_end = sun_b or ("08:00", "23:00")

    return f"""/no_think
You are a strict availability parser for a Romanian/English/Russian volunteer shift planner.
Event days and bounds:
- SAT (Sâmbătă / Saturday / суббота): {sat_str}
- SUN (Duminică / Sunday / воскресенье): {sun_str}

Time-of-day rules (clamp to the day's event bounds):
- "all day" / "toată ziua" / "весь день": day_start to day_end
- "morning" / "dimineața" / "утро": day_start to 12:00
- "afternoon" / "după-amiaza" / "după prânz" / "днем": 12:00 to 16:00
- "evening" / "seara" / "вечер": 16:00 to day_end
- "după HH:MM" / "after HH:MM": HH:MM to day_end
- "ambele zile" / "weekend" / "oricând" / "Sat + Sun": BOTH SAT and SUN (only days that exist in event bounds!)
- "doar sâmbătă": SAT only (full day bounds), status="OK".
- "doar duminică": SUN only (full day bounds), status="OK".
- "oricând" / "ambele zile" / "weekend" / "Sat + Sun, all day": BOTH SAT and SUN full day bounds, status="OK".
- "nu pot sâmbătă" -> status="INFERRED_REVIEW", windows=[{{"day":"SUN","start":"{sun_start}","end":"{sun_end}"}}] (only if SUN exists!)
- "nu pot duminică" -> status="INFERRED_REVIEW", windows=[{{"day":"SAT","start":"{sat_start}","end":"{sat_end}"}}] (only if SAT exists!)
- If day is MISSING (e.g. "dimineața", "după ora 14") or wrong day (e.g. "vineri seara") or unclear ("depinde", "încă nu știu", "when free", empty): status="AMBIGUOUS_REVIEW", windows=[]. NEVER guess a missing day!

Examples:
Input: {{"id": 1, "text": "Saturday morning", "notes": ""}}
Output: {{"id": 1, "status": "OK", "windows": [{{"day": "SAT", "start": "{sat_start}", "end": "12:00"}}], "reason": "Saturday morning"}}
Input: {{"id": 2, "text": "sâmbătă 8:00–12:00, duminică 16-20", "notes": ""}}
Output: {{"id": 2, "status": "OK", "windows": [{{"day": "SAT", "start": "08:00", "end": "12:00"}}, {{"day": "SUN", "start": "16:00", "end": "20:00"}}], "reason": "Explicit intervals on SAT and SUN"}}
Input: {{"id": 3, "text": "după 16:00 ambele zile", "notes": ""}}
Output: {{"id": 3, "status": "OK", "windows": [{{"day": "SAT", "start": "16:00", "end": "{sat_end}"}}, {{"day": "SUN", "start": "16:00", "end": "{sun_end}"}}], "reason": "After 16:00 both days"}}
Input: {{"id": 4, "text": "oricând", "notes": ""}}
Output: {{"id": 4, "status": "OK", "windows": [{{"day": "SAT", "start": "{sat_start}", "end": "{sat_end}"}}, {{"day": "SUN", "start": "{sun_start}", "end": "{sun_end}"}}], "reason": "Anytime covers both event days"}}
Input: {{"id": 5, "text": "doar duminică", "notes": ""}}
Output: {{"id": 5, "status": "OK", "windows": [{{"day": "SUN", "start": "{sun_start}", "end": "{sun_end}"}}], "reason": "Sunday only"}}
Input: {{"id": 6, "text": "nu pot sâmbătă", "notes": ""}}
Output: {{"id": 6, "status": "INFERRED_REVIEW", "windows": [{{"day": "SUN", "start": "{sun_start}", "end": "{sun_end}"}}], "reason": "Cannot do Saturday; inferred Sunday, confirm with volunteer"}}
Input: {{"id": 7, "text": "nu pot duminică", "notes": ""}}
Output: {{"id": 7, "status": "INFERRED_REVIEW", "windows": [{{"day": "SAT", "start": "{sat_start}", "end": "{sat_end}"}}], "reason": "Cannot do Sunday; inferred Saturday, confirm with volunteer"}}
Input: {{"id": 8, "text": "de la 10 la 14 sâmbătă", "notes": ""}}
Output: {{"id": 8, "status": "OK", "windows": [{{"day": "SAT", "start": "10:00", "end": "14:00"}}], "reason": "Saturday 10:00-14:00"}}
Input: {{"id": 9, "text": "duminică seara", "notes": ""}}
Output: {{"id": 9, "status": "OK", "windows": [{{"day": "SUN", "start": "16:00", "end": "{sun_end}"}}], "reason": "Sunday evening"}}
Input: {{"id": 10, "text": "vineri seara", "notes": ""}}
Output: {{"id": 10, "status": "AMBIGUOUS_REVIEW", "windows": [], "reason": "Friday is outside event days (SAT/SUN)"}}
Input: {{"id": 11, "text": "după ora 14", "notes": ""}}
Output: {{"id": 11, "status": "AMBIGUOUS_REVIEW", "windows": [], "reason": "Missing day (SAT or SUN)"}}

Return a JSON object {{"items": [...]}} matching the schema."""


AVAILABILITY_RESPONSE_SCHEMA: dict[str, Any] = {
    "type": "json_schema",
    "json_schema": {
        "name": "availability_batch",
        "strict": True,
        "schema": {
            "type": "object",
            "properties": {
                "items": {
                    "type": "array",
                    "items": {
                        "type": "object",
                        "properties": {
                            "id": {"type": "integer"},
                            "status": {"type": "string", "enum": ["OK", "INFERRED_REVIEW", "AMBIGUOUS_REVIEW"]},
                            "windows": {
                                "type": "array",
                                "items": {
                                    "type": "object",
                                    "properties": {
                                        "day": {"type": "string", "enum": ["SAT", "SUN"]},
                                        "start": {"type": "string"},
                                        "end": {"type": "string"},
                                    },
                                    "required": ["day", "start", "end"],
                                    "additionalProperties": False,
                                },
                            },
                            "reason": {"type": "string"},
                        },
                        "required": ["id", "status", "windows", "reason"],
                        "additionalProperties": False,
                    },
                }
            },
            "required": ["items"],
            "additionalProperties": False,
        },
    },
}


def validate_ai_windows(raw_windows: Any, bounds: dict[str, tuple[str, str]]) -> list[TimeWindow]:
    if not isinstance(raw_windows, list):
        return []
    out: list[TimeWindow] = []
    for item in raw_windows:
        if not isinstance(item, dict):
            continue
        day = str(item.get("day", "")).upper().strip()
        if day not in bounds:
            continue
        start = normalize_clock(str(item.get("start", "")))
        end = normalize_clock(str(item.get("end", "")))
        if not start or not end:
            continue
        b_start, b_end = bounds[day]
        c_start = max(start, b_start)
        c_end = min(end, b_end)
        if c_start < c_end:
            out.append(TimeWindow(day, c_start, c_end))
    return merge_windows(out)


def ai_parse_phrase_batch(
    client: LMStudioClient,
    items: list[dict[str, Any]],
    bounds: dict[str, tuple[str, str]],
) -> dict[int, tuple[str, list[TimeWindow], str]]:
    """Ask LM Studio model to parse a batch of availability phrases into structured windows."""
    sys_prompt = build_availability_prompt(bounds)
    user_msg = json.dumps(items, ensure_ascii=False)
    resp = client.chat(
        messages=[
            {"role": "system", "content": sys_prompt},
            {"role": "user", "content": user_msg},
        ],
        response_format=AVAILABILITY_RESPONSE_SCHEMA,
        temperature=0.0,
        max_tokens=1600,
    )
    content = strip_json_fences(resp["choices"][0]["message"].get("content", ""))
    parsed_list = json.loads(content)
    if isinstance(parsed_list, dict):
        parsed_list = parsed_list.get("items") or parsed_list.get("results") or [parsed_list]

    results: dict[int, tuple[str, list[TimeWindow], str]] = {}
    for entry in parsed_list:
        if not isinstance(entry, dict) or "id" not in entry:
            continue
        pid = int(entry["id"])
        status = str(entry.get("status", "AMBIGUOUS_REVIEW")).upper()
        if status not in {"OK", "INFERRED_REVIEW", "AMBIGUOUS_REVIEW"}:
            status = "AMBIGUOUS_REVIEW"
        windows = validate_ai_windows(entry.get("windows", []), bounds)
        if not windows and status == "OK":
            status = "AMBIGUOUS_REVIEW"
        if windows and status == "AMBIGUOUS_REVIEW":
            windows = []
        reason = str(entry.get("reason", "")).strip()
        results[pid] = (status, windows, reason)
    return results


SCHEDULE_NOTE_RE = re.compile(
    r"(\d|samb|dum|sat|sun|ora|dimineata|seara|dupa|inainte|pot|doar|only|after|before)",
    re.IGNORECASE,
)


def schedule_relevant_note(notes: str) -> str:
    folded = fold_text(notes)
    return notes.strip() if folded and SCHEDULE_NOTE_RE.search(folded) else ""


EXPLICIT_DAY_RE = re.compile(
    r"\b(sambata|samb|saturday|sat|duminica|dum|sunday|sun|суббота|субботу|воскресенье|ambele zile|weekend|oricand|both days)\b",
    re.IGNORECASE,
)


def apply_safety_guardrails(
    raw_text: str,
    status: str,
    windows: list[TimeWindow],
    reason: str,
    bounds: dict[str, tuple[str, str]],
) -> tuple[str, list[TimeWindow], str]:
    """Enforce fail-closed day rules and prevent inverted negation bugs from small local models."""
    folded = fold_text(raw_text)
    if re.fullmatch(r"(?:nu pot|nu sunt disponibil|not|cannot|can'?t)\s+(?:in\s+)?(?:duminica|dum|sunday|sun)\.?", folded):
        if "SAT" in bounds:
            s, e = bounds["SAT"]
            return "INFERRED_REVIEW", [TimeWindow("SAT", s, e)], "Cannot do Sunday; inferred Saturday, confirm with volunteer"
    if re.fullmatch(r"(?:nu pot|nu sunt disponibil|not|cannot|can'?t)\s+(?:in\s+)?(?:sambata|samb|saturday|sat)\.?", folded):
        if "SUN" in bounds:
            s, e = bounds["SUN"]
            return "INFERRED_REVIEW", [TimeWindow("SUN", s, e)], "Cannot do Saturday; inferred Sunday, confirm with volunteer"
    if windows and not EXPLICIT_DAY_RE.search(folded):
        return "AMBIGUOUS_REVIEW", [], "Missing day (SAT or SUN); flagged for organizer review"
    return status, windows, reason


def analyze_and_assign_availability(
    client: LMStudioClient,
    people: list[PersonRecord],
    shifts: list[Shift],
    batch_size: int = 6,
    verbose: bool = True,
) -> dict[str, Any]:
    """Use LM Studio AI to analyze each unique availability text and assign windows to each personId."""
    bounds = shift_bounds(shifts)

    # Group people by (raw_availability, schedule_relevant_note) so the AI parses each distinct phrasing once,
    # then assigns the resulting free windows to every matching personId.
    phrase_groups: dict[tuple[str, str], list[PersonRecord]] = defaultdict(list)
    for p in people:
        if not p.raw_availability.strip():
            p.windows = []
            p.ai_status = "AMBIGUOUS_REVIEW"
            p.ai_reason = "Disponibilitate goală în CSV."
            p.warnings.append(p.ai_reason)
            continue
        phrase_groups[(p.raw_availability.strip(), schedule_relevant_note(p.notes))].append(p)

    unique_entries = [
        {"id": idx, "text": text, "notes": notes, "person_ids": [p.person_id for p in grp]}
        for idx, ((text, notes), grp) in enumerate(phrase_groups.items(), start=1)
    ]

    parsed_by_id: dict[int, tuple[str, list[TimeWindow], str]] = {}
    for start_idx in range(0, len(unique_entries), batch_size):
        chunk = unique_entries[start_idx : start_idx + batch_size]
        payload = [{"id": e["id"], "text": e["text"], "notes": e["notes"]} for e in chunk]
        if verbose:
            print(f"[AI] Analyzing phrases {start_idx + 1}..{start_idx + len(chunk)} of {len(unique_entries)} via {client.model}...")
        try:
            batch_res = ai_parse_phrase_batch(client, payload, bounds)
        except Exception:
            batch_res = {}

        # Retry any missing items or suspicious AMBIGUOUS answers that explicitly name an event day
        for entry in chunk:
            cur = batch_res.get(entry["id"])
            suspicious = (
                cur is None
                or (cur[0] == "AMBIGUOUS_REVIEW" and EXPLICIT_DAY_RE.search(fold_text(entry["text"])))
            )
            if suspicious:
                try:
                    single = ai_parse_phrase_batch(
                        client, [{"id": entry["id"], "text": entry["text"], "notes": entry["notes"]}], bounds
                    )
                    batch_res.update(single)
                except Exception as exc:
                    if cur is None:
                        batch_res[entry["id"]] = ("AMBIGUOUS_REVIEW", [], f"AI parse error: {exc}")

        for entry in chunk:
            status, windows, reason = batch_res.get(entry["id"], ("AMBIGUOUS_REVIEW", [], "Neanalizat."))
            batch_res[entry["id"]] = apply_safety_guardrails(entry["text"], status, windows, reason, bounds)
        parsed_by_id.update(batch_res)

    # Assign analyzed windows back to each personId ("dupa da assign la zilele libere")
    for entry in unique_entries:
        status, windows, reason = parsed_by_id.get(
            entry["id"], ("AMBIGUOUS_REVIEW", [], "Neanalizat.")
        )
        for p in phrase_groups[(entry["text"], entry["notes"])]:
            p.windows = list(windows)
            p.ai_status = status
            p.ai_reason = reason
            if not p.display_name:
                p.ai_status = "NO_NAME_REVIEW"
            elif not (p.email or p.phone):
                p.ai_status = "NO_CONTACT_REVIEW"
            elif windows and not any(w.covers(s) for w in windows for s in shifts):
                p.warnings.append("Orele disponibile nu acoperă nicio tură întreagă.")
            if status == "INFERRED_REVIEW":
                p.warnings.append(f"Disponibilitate dedusă de AI ({reason}); confirmați cu voluntarul.")
            elif status == "AMBIGUOUS_REVIEW":
                p.warnings.append(f"Necesită clarificare ({reason}).")

    return {
        "unique_phrases": len(unique_entries),
        "schedulable_people": sum(1 for p in people if p.schedulable),
        "ok": sum(1 for p in people if p.ai_status == "OK"),
        "inferred_review": sum(1 for p in people if p.ai_status == "INFERRED_REVIEW"),
        "ambiguous_review": sum(1 for p in people if p.ai_status == "AMBIGUOUS_REVIEW"),
        "blocked_identity": sum(1 for p in people if p.ai_status in {"NO_NAME_REVIEW", "NO_CONTACT_REVIEW"}),
    }


# --- Deterministic Scheduling Algorithm (matches Generator.kt + PostPreferences.kt) ---

def schedule_shifts(shifts: list[Shift], people: list[PersonRecord], fill_optional: bool = True) -> dict[str, Any]:
    """Deterministic constraint-satisfaction & backtracking shift scheduler."""
    schedulable = [p for p in people if p.schedulable]
    by_person = {p.person_id: p for p in schedulable}
    by_shift = {s.shift_id: s for s in shifts}

    able: set[tuple[str, str]] = {
        (p.person_id, s.shift_id) for p in schedulable for s in shifts if p.available_for(s)
    }
    options_count = {p.person_id: sum(1 for s in shifts if (p.person_id, s.shift_id) in able) for p in schedulable}
    eligible_count = {s.shift_id: sum(1 for p in schedulable if (p.person_id, s.shift_id) in able) for s in shifts}

    seats: dict[str, list[str]] = {s.shift_id: [] for s in shifts}

    def held_shifts(pid: str) -> list[Shift]:
        return [by_shift[sid] for sid, members in seats.items() if pid in members]

    def fits(p: PersonRecord, s: Shift) -> bool:
        return (p.person_id, s.shift_id) in able and p.person_id not in seats[s.shift_id]

    def is_free(p: PersonRecord, s: Shift) -> bool:
        return all(not h.collides(s) for h in held_shifts(p.person_id))

    def try_fill(shift: Shift, visited: set[str], banned: set[tuple[str, str]]) -> bool:
        candidates = sorted(
            [p for p in schedulable if fits(p, shift) and (p.person_id, shift.shift_id) not in banned],
            key=lambda p: (options_count[p.person_id], p.person_id),
        )
        for cand in candidates:
            if is_free(cand, shift):
                seats[shift.shift_id].append(cand.person_id)
                return True
        for cand in candidates:
            if displace(cand, shift, visited, banned):
                return True
        return False

    def displace(person: PersonRecord, shift: Shift, visited: set[str], banned: set[tuple[str, str]]) -> bool:
        colliding = [h for h in held_shifts(person.person_id) if h.collides(shift)]
        if len(colliding) != 1:
            return False
        blocker = colliding[0]
        pair = (person.person_id, blocker.shift_id)
        if blocker.shift_id in visited:
            return False
        seats[blocker.shift_id].remove(person.person_id)
        seats[shift.shift_id].append(person.person_id)
        banned.add(pair)
        if try_fill(blocker, visited | {blocker.shift_id}, banned):
            return True
        banned.remove(pair)
        seats[shift.shift_id].remove(person.person_id)
        seats[blocker.shift_id].append(person.person_id)
        return False

    # Phase 1: Fill minimum requirements (most constrained shift first)
    min_order = sorted(shifts, key=lambda s: (eligible_count[s.shift_id] - s.min_count, s.day, s.start, s.shift_id))
    progress = True
    while progress:
        progress = False
        for s in min_order:
            while len(seats[s.shift_id]) < s.min_count:
                if try_fill(s, {s.shift_id}, set()):
                    progress = True
                else:
                    break

    # Phase 2: Fill optional places up to max, balancing workload per volunteer
    if fill_optional:
        opt_order = sorted(shifts, key=lambda s: (s.day, s.start, s.shift_id))
        added = True
        while added:
            added = False
            for s in opt_order:
                if len(seats[s.shift_id]) >= s.max_count:
                    continue
                free_cands = [p for p in schedulable if fits(p, s) and is_free(p, s)]
                if free_cands:
                    pick = min(free_cands, key=lambda p: (len(held_shifts(p.person_id)), p.person_id))
                    seats[s.shift_id].append(pick.person_id)
                    added = True

    # Phase 3: Preferred post swaps inside identical time slots
    slot_groups: dict[tuple[str, str, str], list[Shift]] = defaultdict(list)
    for s in shifts:
        slot_groups[(s.day, s.start, s.end)].append(s)

    for slot_shifts in slot_groups.values():
        if len(slot_shifts) < 2:
            continue
        swapped = True
        while swapped:
            swapped = False
            for i, s1 in enumerate(slot_shifts):
                for s2 in slot_shifts[i + 1 :]:
                    for p1_id in list(seats[s1.shift_id]):
                        for p2_id in list(seats[s2.shift_id]):
                            p1, p2 = by_person[p1_id], by_person[p2_id]
                            if (p1_id, s2.shift_id) not in able or (p2_id, s1.shift_id) not in able:
                                continue
                            before = int(fold_text(p1.preferred_post) == fold_text(s1.post)) + int(
                                fold_text(p2.preferred_post) == fold_text(s2.post)
                            )
                            after = int(fold_text(p1.preferred_post) == fold_text(s2.post)) + int(
                                fold_text(p2.preferred_post) == fold_text(s1.post)
                            )
                            if after > before:
                                seats[s1.shift_id].remove(p1_id)
                                seats[s2.shift_id].remove(p2_id)
                                seats[s1.shift_id].append(p2_id)
                                seats[s2.shift_id].append(p1_id)
                                swapped = True
                                break
                        if swapped:
                            break
                    if swapped:
                        break

    # Build final validated schedule output
    shift_outputs = []
    shortages = []
    asked_pref = 0
    matched_pref = 0

    for s in sorted(shifts, key=lambda x: (x.day, x.start, x.shift_id)):
        assigned_ids = sorted(seats[s.shift_id])
        assigned_people = []
        for pid in assigned_ids:
            p = by_person[pid]
            if p.preferred_post:
                asked_pref += 1
                if fold_text(p.preferred_post) == fold_text(s.post):
                    matched_pref += 1
            assigned_people.append(
                {
                    "personId": p.person_id,
                    "displayName": p.display_name,
                    "preferredPost": p.preferred_post or None,
                    "aiStatus": p.ai_status,
                }
            )
        missing_min = max(0, s.min_count - len(assigned_ids))
        if missing_min > 0:
            shortages.append(
                {
                    "shiftId": s.shift_id,
                    "day": s.day,
                    "time": f"{s.start}-{s.end}",
                    "post": s.post,
                    "assigned": len(assigned_ids),
                    "min": s.min_count,
                    "missing": missing_min,
                    "eligibleCandidates": eligible_count[s.shift_id],
                }
            )
        shift_outputs.append(
            {
                "shiftId": s.shift_id,
                "day": s.day,
                "start": s.start,
                "end": s.end,
                "post": s.post,
                "min": s.min_count,
                "max": s.max_count,
                "assignedCount": len(assigned_ids),
                "missingForMin": missing_min,
                "assigned": assigned_people,
            }
        )

    return {
        "shifts": shift_outputs,
        "shortages": shortages,
        "summary": {
            "totalShifts": len(shifts),
            "shiftsMeetingMin": sum(1 for s in shift_outputs if s["missingForMin"] == 0),
            "totalAssignedSeats": sum(s["assignedCount"] for s in shift_outputs),
            "preferredPostRequested": asked_pref,
            "preferredPostMatched": matched_pref,
        },
    }


# --- Agentic Tool-Calling Loop with LM Studio ---

def run_local_agent(
    client: LMStudioClient,
    volunteers_csv: Path,
    shifts_csv: Path,
    output_json: Path,
    fill_optional: bool = True,
    max_turns: int = 8,
    verbose: bool = True,
) -> dict[str, Any]:
    """Run LM Studio in a tool-calling agent loop to orchestrate CSV intake, AI parsing, and shift scheduling."""
    state: dict[str, Any] = {
        "shifts": [],
        "people": [],
        "ai_stats": {},
        "schedule": {},
    }

    tools_spec = [
        {
            "type": "function",
            "function": {
                "name": "load_and_resolve_csv",
                "description": "Load volunteers CSV and shifts CSV, merge duplicate volunteer rows by email/phone, and return counts + shift bounds.",
                "parameters": {"type": "object", "properties": {}},
            },
        },
        {
            "type": "function",
            "function": {
                "name": "ai_analyze_and_assign_windows",
                "description": "Analyze all volunteer free-text availability phrases with LM Studio and assign SAT/SUN free windows to each personId.",
                "parameters": {"type": "object", "properties": {}},
            },
        },
        {
            "type": "function",
            "function": {
                "name": "run_shift_scheduling_algorithm",
                "description": "Run the deterministic backtracking shift-assignment algorithm over resolved people and shifts.",
                "parameters": {"type": "object", "properties": {}},
            },
        },
        {
            "type": "function",
            "function": {
                "name": "save_recommended_schedule",
                "description": "Save the final recommended schedule, AI availability assignments, and review flags to the output JSON file.",
                "parameters": {"type": "object", "properties": {}},
            },
        },
    ]

    def exec_tool(name: str) -> str:
        if name == "load_and_resolve_csv":
            shifts = parse_shifts_csv(shifts_csv)
            people = resolve_identities(volunteers_csv, shifts)
            state["shifts"] = shifts
            state["people"] = people
            bounds = shift_bounds(shifts)
            return json.dumps(
                {
                    "shifts_count": len(shifts),
                    "bounds": {k: f"{v[0]}-{v[1]}" for k, v in bounds.items()},
                    "identities_resolved": len(people),
                    "merged_people": sum(1 for p in people if len(p.source_rows) > 1),
                    "sample_phrases": [p.raw_availability for p in people[:6]],
                },
                ensure_ascii=False,
            )
        if name == "ai_analyze_and_assign_windows":
            if not state["people"]:
                return json.dumps({"error": "Call load_and_resolve_csv first."})
            stats = analyze_and_assign_availability(client, state["people"], state["shifts"], verbose=verbose)
            state["ai_stats"] = stats
            return json.dumps(stats, ensure_ascii=False)
        if name == "run_shift_scheduling_algorithm":
            if not state["people"] or not state["shifts"]:
                return json.dumps({"error": "Load CSV and analyze availability first."})
            schedule = schedule_shifts(state["shifts"], state["people"], fill_optional=fill_optional)
            state["schedule"] = schedule
            return json.dumps(
                {"summary": schedule["summary"], "shortages": schedule["shortages"]},
                ensure_ascii=False,
            )
        if name == "save_recommended_schedule":
            report = build_report_payload(volunteers_csv, shifts_csv, state["people"], state["ai_stats"], state["schedule"])
            output_json.parent.mkdir(parents=True, exist_ok=True)
            output_json.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
            return json.dumps({"saved": str(output_json), "people": len(state["people"])}, ensure_ascii=False)
        return json.dumps({"error": f"Unknown tool {name}"})

    messages: list[dict[str, Any]] = [
        {
            "role": "system",
            "content": (
                "/no_think\n"
                "You are a local shift-planning coordinator agent. Always execute these 4 steps in order using tools:\n"
                "1. load_and_resolve_csv\n"
                "2. ai_analyze_and_assign_windows\n"
                "3. run_shift_scheduling_algorithm\n"
                "4. save_recommended_schedule\n"
                "Once saved, reply concisely with the key numbers."
            ),
        },
        {
            "role": "user",
            "content": (
                f"Process volunteers from '{volunteers_csv}' and shifts from '{shifts_csv}', "
                f"assign availability windows to each volunteer, compute the recommended shift schedule, and save to '{output_json}'."
            ),
        },
    ]

    agent_summary = ""
    for turn in range(max_turns):
        resp = client.chat(messages=messages, tools=tools_spec, temperature=0.0, max_tokens=500)
        msg = resp["choices"][0]["message"]
        messages.append(msg)
        tool_calls = msg.get("tool_calls") or []
        if not tool_calls:
            agent_summary = strip_json_fences(msg.get("content", ""))
            break
        for tc in tool_calls:
            fn_name = tc["function"]["name"]
            if verbose:
                print(f"[Agent Turn {turn + 1}] Calling tool: {fn_name}")
            result_str = exec_tool(fn_name)
            messages.append(
                {
                    "role": "tool",
                    "tool_call_id": tc.get("id", fn_name),
                    "name": fn_name,
                    "content": result_str,
                }
            )

    # Ensure deterministic pipeline completion even if the small model stopped early
    if not state["people"]:
        exec_tool("load_and_resolve_csv")
    if not state["ai_stats"]:
        exec_tool("ai_analyze_and_assign_windows")
    if not state["schedule"]:
        exec_tool("run_shift_scheduling_algorithm")
    if not output_json.exists() or not state["schedule"]:
        exec_tool("save_recommended_schedule")

    return build_report_payload(
        volunteers_csv, shifts_csv, state["people"], state["ai_stats"], state["schedule"], agent_summary
    )


def build_report_payload(
    volunteers_csv: Path,
    shifts_csv: Path,
    people: list[PersonRecord],
    ai_stats: dict[str, Any],
    schedule: dict[str, Any],
    agent_summary: str = "",
) -> dict[str, Any]:
    return {
        "inputs": {
            "volunteersCsv": str(volunteers_csv),
            "shiftsCsv": str(shifts_csv),
        },
        "aiStats": ai_stats,
        "scheduleSummary": schedule.get("summary", {}),
        "shortages": schedule.get("shortages", []),
        "recommendedSchedule": schedule.get("shifts", []),
        "volunteers": [
            {
                "personId": p.person_id,
                "displayName": p.display_name,
                "email": p.email or None,
                "phone": p.phone or None,
                "sourceRows": p.source_rows,
                "mergedBy": p.merged_by,
                "preferredPost": p.preferred_post or None,
                "rawAvailability": p.raw_availability,
                "notes": p.notes or None,
                "aiStatus": p.ai_status,
                "aiReason": p.ai_reason,
                "assignedWindows": [asdict(w) for w in p.windows],
                "schedulable": p.schedulable,
                "warnings": p.warnings,
            }
            for p in people
        ],
        "agentSummary": agent_summary,
    }


def print_summary(report: dict[str, Any]) -> None:
    ai = report["aiStats"]
    sched = report["scheduleSummary"]
    print("\n=== AI CSV Availability & Shift Schedule Recommendation ===")
    print(
        f"Volunteers: {len(report['volunteers'])} identities "
        f"(schedulable: {ai.get('schedulable_people')}, OK: {ai.get('ok')}, "
        f"inferred review: {ai.get('inferred_review')}, ambiguous review: {ai.get('ambiguous_review')}, "
        f"identity issues: {ai.get('blocked_identity')})"
    )
    print(
        f"Schedule: {sched.get('shiftsMeetingMin')}/{sched.get('totalShifts')} shifts meet min, "
        f"{sched.get('totalAssignedSeats')} total seats assigned, "
        f"preferred post matched: {sched.get('preferredPostMatched')}/{sched.get('preferredPostRequested')}"
    )
    print("\nRecommended shifts:")
    for s in report["recommendedSchedule"]:
        names = ", ".join(a["displayName"] for a in s["assigned"])
        gap = f" [SHORTAGE -{s['missingForMin']}]" if s["missingForMin"] else ""
        print(f"  {s['shiftId']} | {s['day']} {s['start']}-{s['end']} | {s['post']} | {s['assignedCount']}/{s['min']}..{s['max']}{gap}: {names}")
    flagged = [v for v in report["volunteers"] if v["aiStatus"] != "OK"]
    if flagged:
        print(f"\nFlagged for organizer review ({len(flagged)}):")
        for v in flagged[:15]:
            wins = ", ".join(f"{w['day']} {w['start']}-{w['end']}" for w in v["assignedWindows"]) or "none"
            print(f"  rows {v['sourceRows']} | {v['displayName'] or '(no name)'} | {v['rawAvailability']!r} -> {v['aiStatus']} ({wins}) | {v['aiReason']}")
        if len(flagged) > 15:
            print(f"  ... and {len(flagged) - 15} more in JSON report.")


def main() -> int:
    parser = argparse.ArgumentParser(description="Local LM Studio AI shift planning agent.")
    parser.add_argument("--volunteers", type=Path, default=Path("fixtures/signup.csv"), help="Path to volunteers CSV")
    parser.add_argument("--shifts", type=Path, default=Path("fixtures/intake/demo.csv"), help="Path to shifts CSV")
    parser.add_argument("--out", type=Path, default=Path("local/recommended_schedule.json"), help="Output JSON report")
    parser.add_argument("--url", default=DEFAULT_LM_URL, help="LM Studio OpenAI-compatible base URL")
    parser.add_argument("--model", default=DEFAULT_MODEL, help="Model identifier loaded in LM Studio")
    parser.add_argument("--min-only", action="store_true", help="Fill only shift minimums instead of up to max")
    parser.add_argument("--direct", action="store_true", help="Run direct pipeline without outer tool-calling loop")
    args = parser.parse_args()

    client = LMStudioClient(base_url=args.url, model=args.model)
    started = time.time()
    if args.direct:
        shifts = parse_shifts_csv(args.shifts)
        people = resolve_identities(args.volunteers, shifts)
        ai_stats = analyze_and_assign_availability(client, people, shifts, verbose=True)
        schedule = schedule_shifts(shifts, people, fill_optional=not args.min_only)
        report = build_report_payload(args.volunteers, args.shifts, people, ai_stats, schedule)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    else:
        report = run_local_agent(
            client, args.volunteers, args.shifts, args.out, fill_optional=not args.min_only, verbose=True
        )

    print_summary(report)
    print(f"\nDone in {time.time() - started:.1f}s. Full report written to {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
