# Liviu • Schedule UI and demo

## Connect the existing Angular app
Branch feat/ui-schedule • Reviewer Iustin. Own F/board, F/public and F/shared plus the Angular shell, routes, navigation, common styles, shared DTOs, translations and frontend dependencies. Coordinate the demo.

### L1 • Unblock the other screens
- Start in frontend/src/app. Keep the current authentication, event navigation, Angular HttpClient and core/api/auth.interceptor.ts. Use relative /api/v1 paths from the playbook. Existing Apollo code generation reads both backend schemas. Leave generated service files untouched.
- In app.routes.ts, app.routes.server.ts and config/routes.config.ts reserve /events/:id/shifts with import, plan, attendance and mine children, and /schedule/:slug for anonymous visitors. Add parameterized client routes before the prerender wildcard. Support direct reload and back navigation.
- Read GET E/context for allowed actions. Existing NGO and moderator UI checks cannot establish permission for an event. Use authenticated navigation for private pages and allow the public page even for signed-in users. Ask Denis to enforce the same actions on the server.
- Agree on F/intake/intake.ts, F/attendance/attendance.ts and F/mine/mine.ts. They own IntakePage, AttendancePage and MinePage. Use temporary shell placeholders in your own folder until their components land. Never import a missing file on main. Publish shared styles and Romanian label keys early.

### L2 • Build the organizer board
- Show Saturday and Sunday grouped by time and post. Each card displays assigned, minimum, maximum and an explicit shortage, e.g. “4 alocați · minim 6 · maxim 10 · lipsesc 2”. Allow filtering to understaffed shifts and opening a specific roster.
- Connect Mihai’s plan, assign, candidates, edit and publish endpoints. Explain ineligible candidates. Provide add, remove and replace with a before/after preview. Keep canceled edits harmless. Show stale edits with reload, pending actions and actionable errors.
- Keep a visible next action after upload and assignment. Distinguish a draft from a published schedule. Disable duplicate requests and show a public-link copy action only after the server confirms publication.

### First integration check
- Build with pnpm codegen and pnpm build from frontend. Visit a private route and the anonymous schedule directly after a browser reload. Confirm there is no prerender failure and no accidental sign-in loop.

## Show the outcome to the jury
Share the 6 publication points with Mihai. Lead the 8 visual design and 10 demo points. Coordinate evidence for usefulness, ease and originality from the other four owners.

### L3 • Publish a readable schedule
- Open /schedule/:slug in a signed-out browser without a redirect. Display the event title, shift day and times, posts, safe volunteer labels, staffing thresholds, gap counts and total hours actually worked. Show zero-person shifts. Never substitute planned hours or turnout for assigned headcount.
- Re-fetch on refresh and return to the tab. Show last update, loading, empty and expired-link states. Confirm draft changes do not appear until published. Check that an attendance correction changes total minutes. Display 405 as 6 h 45 min.
- Avoid raw contact fields, private status and personal notes in the DOM, browser storage, tooltips, network responses and exports. If a payload contains them, report it to Denis and Mihai immediately. A hidden column cannot fix the server.

### L4 • Own the mobile review
- Test 360 px, 390 px and projected desktop views. Use readable type, 44 px controls, visible keyboard focus and icon-plus-text status. Check Romanian accents, long names, crowded shifts, daylight contrast, keyboard overlap and no horizontal page scrolling.
- Run the real flow with Ion and Iustin on a phone. Record time to first check-in and fix navigation friction. Return component-specific fixes to their owners. Keep one useful extra ready, such as a validated pre-shift replacement. Cut animations and secondary charts first.

### L5 • Lead the submission
- Verify the private repo, accepted mentor and jury access, genuine commits from all five people and the actual medium-track deadline. Confirm how to credit the earlier project. Check Denis’s README on a fresh machine and collect sanitized proof for the scorecard.
- Use the playbook’s timed script. Prepare organizer, coordinator, volunteer and signed-out sessions separately. Rehearse twice with a timer, one narrator and a spare synthetic event. Show publication at 1:55 and the corrected public total by 4:05. Finish before five minutes and leave three for questions.
- Submit the tested revision and repository link. Keep final claims limited to features the team can show live.
