# Frontend Handoff — Smart Replacement & Live Coverage

For Liviu. All three endpoints below are now implemented and persisted atomically in `shiftEvents`.

## Placement

- On each shift card in the organizer/coordinator schedule and attendance view:
  - Show a compact live coverage strip (`actualAttendanceCount / minRequired`, `actualCoveragePercent%`, `pendingCount`, `absentCount`, `replacementsAwaitingCheckIn`).
  - When `remainingReplacementNeed > 0` (organizer only), show the **Găsește înlocuitor** button next to the absent volunteer / shortage badge.

## Endpoints

1. **Live coverage** (organizer & in-scope coordinator):
   - `GET /api/v1/events/{eventId}/shifts/{shiftId}/live-coverage`
   - Sample response: [live-coverage-response.json](live-coverage-response.json)
2. **Replacement recommendations** (organizer only):
   - `GET /api/v1/events/{eventId}/shifts/{shiftId}/replacement-candidates?absentPersonId={id}&limit=3`
   - Pass `&all=true` for a "Vezi toți voluntarii eligibili" toggle.
   - Sample response: [candidates-response.json](candidates-response.json)
3. **Confirm replacement** (planned — after `INTEGRATION.md` lands):
   - `POST /api/v1/events/{eventId}/shifts/{shiftId}/replacements`
   - Body: `{ "absentPersonId": "p_alex", "replacementPersonId": "p_elena", "expectedIntakeRevision": 1, "expectedPlanVersion": 1 }`

## Romanian UI Labels

- Shortage badge: **Personal insuficient**
- Single absence label: **Lipsește un voluntar**
- Action button: **Găsește înlocuitor**
- Recommendations title: **Voluntari recomandați**
- Confirm button: **Confirmă înlocuirea**
- Confirmed badge: **Înlocuitor confirmat**
- Awaiting check-in badge: **În așteptarea prezenței**
- Empty state: **Nu există voluntari disponibili pentru această tură.**
- No-need state: **Tura are deja suficienți voluntari; nu este necesar un înlocuitor.**

## States & UX

- **Loading:** Disable **Găsește înlocuitor** and show a short inline spinner/skeleton ("Se caută voluntari eligibili…").
- **Empty (`totalEligible === 0`):** Display `message` clearly without hiding the coverage strip.
- **Errors:**
  - `401` / `403`: Hide/clear candidates and show plain Romanian permission message.
  - `409` (`VACANCY_ALREADY_FILLED`, `STALE_PLAN`, `STALE_INTAKE_REVISION`, `NOT_ABSENT`): Keep the shift visible, show the error message, and re-fetch both `live-coverage` and `replacement-candidates`.
- **Confirmation behavior:** Never update coverage optimistically; disable **Confirmă înlocuirea** during submit, then on `200` replace the shift's live coverage with the returned `coverage` and re-fetch the roster.
- **Mobile:** Keep 44 px minimum touch targets, readable text alongside status colors (red shortage, amber awaiting check-in, green covered), and never render internal IDs, emails, phones, ages, or notes.
