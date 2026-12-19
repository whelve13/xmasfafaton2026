# Iustin • Phone attendance and hours

## Check someone in within seconds
Branch feat/attendance-phone • Reviewer Denis. Own B/attendance, F/attendance, F/mine, matching tests and fixtures/attendance. Build the vertical flow from phone action to stored hours.

### U1 • Define the attendance record
- Start with one completed shift 09:00–12:00 and two synthetic people. Use Mihai’s assignmentId as the key within Denis’s event. Store status, arrival, actor, updated time and version. No mark means PENDING. Retain corrections for organizers without exposing an audit trail publicly.
- Implement GET E/roster and its ?shiftId=T01 filter, PUT E/attendance/{assignmentId} and GET E/mine. Return only allowed rows and reject unrelated assignments and events. Resolve the volunteer from authenticated membership. Never return email, phone, age, private notes or another volunteer’s personal schedule.
- Existing QR confirms enrollment for a whole event. Do not route shift marks through confirmEnrollment. Implement manual lookup first. Supply sample roster data and components AttendancePage and MinePage to Liviu for routing.

### U2 • Calculate once in minutes
- Agree with mentors on the time convention. Proposed PRESENT starts at shift start. LATE requires an actual arrival inside the shift and no later than now. ABSENT and PENDING contribute zero. Reject invalid times and future check-ins with a correction message.
- Compute max(0, min(now, end) − max(start, arrival)) in event-local time for attended rows. Use the event date and zone. Inject a test clock. Sum integer minutes across assignments before formatting. Never infer a standard four-hour shift.
- A correction replaces the previous contribution. A retry cannot add hours. Check expectedRevision and reload on conflict. Share one workedMinutes implementation through Denis’s agreed interface so Mihai can aggregate published IDs without copying the formula.

### U3 • First handoff
- Give Denis role tests and a forbidden-event example. Give Mihai totals before and after a correction. Ask Liviu for navigation, shared styles, Romanian labels and the two routes. Keep UI and server work inside your feature folders. Never edit the common routing or translation files.

### Contract test
- Mark the same assignment twice on one device and attempt an older correction from another. Confirm a single record remains and total minutes match the last accepted mark.

## Make errors easy to undo
Target 4 phone status points and 4 calculated-hours points. Share the mobile and ease-of-use demonstration with Liviu. Prioritize rapid manual check-in and trustworthy recovery over QR.

### U4 • Design the coordinator screen
- Open the assigned shift directly. Show the post, time, pending count, searchable name list and large labeled Prezent, Întârziat and Absent buttons. Use at least 44 px tap targets, visible focus and text alongside color. Keep search and scroll position after saving.
- For late arrival, show a time input with a sensible default only for a live shift. For completed shifts require an explicit arrival. Show the saved status and calculated minutes, with a quick correction action. For undo, restore the previous state including PENDING via an authorized update.
- Prevent duplicate taps while saving. Show a retry option for a lost connection and keep the last confirmed result visible. On 409 reload the row before allowing a new decision. Never display a successful mark until confirmed by the server.
- In MinePage show only the signed-in person’s shifts, status and total. Handle missing membership and no assignments separately. Do not guess links from a name match.

### U5 • Test the actual numbers
- Completed Saturday rehearsal. Sam 09:00–10:00 present = 60. Alex 09:00–12:00 late at 09:15 = 165. Rae absent = 0. Total 225 minutes or 3 h 45 min. Change Rae to present, retry and expect 405 minutes or 6 h 45 min. Verify the anonymous total with Liviu.
- Test Sunday T14 20:00–23:00. A present mark = 180, arriving 20:30 = 150 at close and 30 at 21:00. Test wrong event, stale revision, invalid time, blank arrival, two devices and loss of connectivity.

### U6 • Rehearse on a physical phone
- With Denis verify login, keyboard behavior, search and correction on the actual demo device. Ask a teammate unfamiliar with the screen to find a volunteer and mark present in under five seconds. Rehearse the three marks and correction in 70 seconds.
- Only after manual checks pass, consider assignment-specific QR with event validation, confirmation and a camera-denied fallback. Never embed personal details in a QR.
