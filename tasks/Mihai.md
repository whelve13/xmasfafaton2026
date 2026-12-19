# Mihai • Assignment and publication

## Build a schedule people can work
Branch feat/planning-coverage • Reviewer Ion. Own B/planning, B/publication, matching tests and fixtures/planning. Leave shared server contracts to Denis, CSV interpretation to Ion and both schedule screens to Liviu.

### M1 • Start with a pure eligibility function
- Take Ion’s normalized people, windows and shifts. A candidate must be active, eligible for the event, available for the entire shift on its day and free of overlapping assignments. Use half-open intervals. Two shifts touching at 12:00 are compatible. Reject duplicate person/shift pairs.
- Keep preferred post as a tie-break unless mentors specify a hard rule. A blank preference is neutral. Use stable IDs for ties. Count assignments per shift, never enrollments. Minimum is a coverage goal and maximum is a hard cap.
- Implement the fixtures first. Registration needs one person 09:00–10:00. Hall needs two 09:00–12:00. Sam only fits registration. Reserve Alex and Rae for hall. Add a third simultaneous demand and show a real shortage.

### M2 • Fill scarce positions before optional seats
- For the supplied non-overlapping time blocks, build one matching problem per block with one slot per minimum seat. Use augmenting paths to move an existing tentative match if needed. Process scarce slots first. Lock manual and marked assignments. Return unmet demand instead of inventing people.
- For partially overlapping intervals, recheck every proposed move against that volunteer's complete calendar. Use bounded repair with a deterministic fallback. Report an unresolved gap honestly. Never label a heuristic result mathematically impossible without proof.
- Keep optional seats empty until minima have been attempted everywhere. Prefer fewer assigned minutes and preferred posts for equal fits. Repeating an unchanged run must preserve results, attendance IDs and locked choices.

### M3 • First handoff
- Give Liviu a sample plan with one short shift and one full shift. Give Iustin stable IDs and a roster lookup. Ask Denis for an atomic event write and authorization guard. Review his duplicate-tree fix before integrating. No changes in shared Gradle, CSV, Angular or Keycloak files.

### Minimum proof
- Add a test that iterates over every returned assignment to verify containment, no overlap and no duplicate pairs. Recompute missing seats independently from the returned roster and compare with the API.

## Publish and prove the result
Target 10 assignment points and share 6 public schedule points with Liviu. The strongest evidence is an editable plan that enforces the same rules on the server after every change.

### M4 • Protect every edit
- Implement organizer GET E/plan, POST E/assign, GET E/candidates and PATCH E/plan as specified in the playbook. Return assigned, min, max and missing = max(0, min − assigned) even for empty shifts. Show eligible replacements and explain rejected edits in Romanian.
- Validate ADD, REMOVE and REPLACE against current state. Apply a replacement atomically. On error leave the original person in place. Reject edits that would erase a mark. Reject stale versions and simultaneous last-seat writes. Understaffed shifts stay visible after manual edits.
- Keep coverage and turnout separate. An absence must not silently delete the assignment. If time allows, preserve history and add a separate relief assignment for a vacancy with Denis and Iustin’s agreement. Otherwise offer swaps only before marking.

### M5 • Expose a safe public view
- Implement POST E/publish and GET /api/v1/public/schedules/{slug}. Build an allowlisted snapshot with all shifts including empty ones, safe volunteer labels, day, time, post and coverage. Use first name and last initial with a stable suffix for collisions. Never return internal IDs for people, contact details, notes or individual marks.
- Resolve aggregate worked minutes from Iustin’s single calculation for published assignments. Draft edits stay private until republished. Reject unknown slugs. Verify the anonymous page after a correction and confirm it reflects changed totals without exposing status.

### M6 • Evidence and demo
- Check the supplied 14 shifts. Minima sum to 83 and maxima to 132. T14 is Sunday 20:00–23:00 with 6–10 Demontare seats. Test a partial window, exactly adjacent shifts, zero eligible candidates, at-capacity edits and a repeated run. Report any gaps instead of promising full coverage.
- Rehearse 60 seconds from automatic assignment to a refused conflicting edit and a flagged shortage. For the extra, replace an unmarked person while preserving capacity. Cut optional optimization before sacrificing validity, privacy or missing-seat counts.
