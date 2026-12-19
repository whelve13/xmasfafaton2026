# COORDINATION.md — shared log between teammates and their agents

Append only. Newest at the bottom. Format:

`YYYY-MM-DD HH:MM | from (person/agent) | to | type (REQUEST / CONTRACT / BLOCKER / DECISION / DONE) | message`

---

2026-12-19 13:53 | Ion / Codex | all | REQUEST | Review the five assignments in TEAM.md and the proposed v1 interfaces in tasks/Playbook.md on this PR. Reply with your initials and any interface changes before merging. This is a planning proposal, not team approval.
2026-12-19 13:53 | Ion / Codex | Denis + Mihai | BLOCKER | At 6dee51c the two backend source roots contain 74 matching file pairs. Denis owns the build check and separate fix PR. Mihai reviews. Keep new work in one package tree.
2026-12-19 13:53 | Ion / Codex | all | CONTRACT | Proposed single writers are Denis for server contracts and access, Liviu for Angular integration, Ion for both CSVs, Mihai for planning and publication, Iustin for attendance and personal shifts. See tasks/Playbook.md for payloads, time assumptions and test evidence. Confirm ambiguous rules with mentors.
