# COORDINATION.md — shared log between teammates and their agents

Append only. Newest at the bottom. Format:

`YYYY-MM-DD HH:MM | from (person/agent) | to | type (REQUEST / CONTRACT / BLOCKER / DECISION / DONE) | message`

---
2026-12-19 14:34 | Denis/Codex | team | DONE | Keycloak migration report prepared in KEYCLOAK_MIGRATION_REPORT.md; local Compose login smoke passes for all four roles. Report documents hosted configuration, provider contracts, authentication fixes and event-scoped permissions for backend/frontend coordination.
2026-12-19 15:50 | Claude | team | DONE | Backend: self-register now rejects MODERATOR (403); /api/v1/users/** requires ROLE_KEYCLOAK_SERVICE (granted to the keycloak Basic account in application*.yml). Uncommitted, pending Denis.
