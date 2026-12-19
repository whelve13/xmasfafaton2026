# COORDINATION.md — shared log between teammates and their agents

Append only. Newest at the bottom. Format:

`YYYY-MM-DD HH:MM | from (person/agent) | to | type (REQUEST / CONTRACT / BLOCKER / DECISION / DONE) | message`

---

2026-12-19 14:19 | Ion | all | CONTRACT | Intake v1 uses com.project.volunteer.shifts.contracts.Intake.kt after the package rename. See fixtures/golden/{people,shifts,shifts-shortage,shifts-real,preview}.json. E-DEMO IDs come from the golden records. Use the actual personId, never the display name. Only organizers may read Person or preview data.
2026-12-19 14:19 | Ion | Mihai | DONE | The 150 sign-ups yielded 120 identities, 99 with usable windows and 21 requiring review. Excluded source lines including duplicates (header = 1) are 2, 23, 27, 28, 37, 48, 66, 74, 78, 89, 91, 92, 100, 103, 108, 110, 113, 115, 121, 127, 144, 147, 150. Ignore empty windows. All 14 shifts parsed. Repeating the import added zero.
2026-12-19 14:19 | Ion | Liviu | REQUEST | Mount INTAKE_ROUTES from pages/shifts/intake/routes.ts under events/:id/shifts, guarded for organizers. IntakePage emits committed(revision). Use fixtures/golden/preview.json for the organizer mock. See fixtures/intake/README.md.
2026-12-19 14:19 | Ion | Denis | REQUEST | Confirm shared ShiftStore, AccessGuard, caller and collection mapping for W2. Until then the feature uses its own replaceable IntakeStore with verified active NGO event ownership. Local memory is isolated. Use shifts.store=mongo for the shiftEvents adapter. Do not enable a browser-provided role in production.
2026-12-19 14:34 | Denis/Codex | team | DONE | Keycloak migration report prepared in KEYCLOAK_MIGRATION_REPORT.md; local Compose login smoke passes for all four roles. Report documents hosted configuration, provider contracts, authentication fixes and event-scoped permissions for backend/frontend coordination.
2026-12-19 15:50 | Claude | team | DONE | Backend: self-register now rejects MODERATOR (403); /api/v1/users/** requires ROLE_KEYCLOAK_SERVICE (granted to the keycloak Basic account in application*.yml). Uncommitted, pending Denis.
2026-12-19 15:45 | Ion | Liviu | REQUEST | Optional: add a download button for import issues in IntakePage. GET /api/v1/events/{eventId}/shifts/preview/{previewId}/issues.csv (organizer only, valid preview, read-only). Use HttpClient with responseType blob so the bearer interceptor applies. Example in fixtures/intake/README.md. No contract or model changes.
