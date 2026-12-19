# Volunteer import demo

Use the synthetic `fixtures/signup.csv` with `fixtures/intake/demo.csv`. The separate `shortage.csv` adds S3 for the shortage demonstration. Use a different event for that variant after scheduling starts.

## First 55 seconds

- 0–15 s • Select the two files and choose **Verificați fișierele**. Nothing has been saved.
- 15–30 s • Filter by **Duplicate unite**. Alex links three source rows by email and phone. Sam and Rae both have blank phones and remain separate.
- 30–45 s • Open **De verificat**. Kim needs hours and Pat needs a contact. Add an interval for Kim to demonstrate a correction, then remove it to keep the rehearsal roster unchanged.
- 45–55 s • Confirm three available volunteers and two omitted. Repeat the same files to demonstrate zero new people. The event must still belong to the authenticated organizer.

## Integration

Liviu mounts `INTAKE_ROUTES` under `events/:id/shifts`. The child path is `import`. The shell may subscribe to `IntakePage.committed` for the saved revision. The feature uses Angular HttpClient and the existing bearer interceptor. No contacts are written to local storage.

POST `/api/v1/events/{eventId}/shifts/preview` with multipart parts `volunteers` and `shifts`. The organizer-only sample is in `../golden/preview.json`. Preview IDs expire after 15 minutes or eviction from the 24-entry process cache. Cancel drops the browser copy without updating the event. Use UTF-8, at most 1 MiB and 2,500 records per file.

POST `/api/v1/events/{eventId}/shifts/import` as JSON. Use the actual preview ID and revision. The following examples omit personal data.

```json
{"previewId":"demo-preview","expectedRevision":0,"corrections":[]}
```

```json
{"revision":1,"imported":3,"added":3,"skipped":2,"shifts":2}
```

A correction carries personId and optional displayName, email, phone, skip and windows. A window uses day SAT or SUN and local start/end HH:mm. A stale write returns HTTP 409. Missing contacts, names or intervals exclude the record from assignment. The private record remains available for review. New files replace the intake list before assignments. Existing assignments, marks and publication block changed imports in the Mongo adapter.

Morning starts at the first shift and ends at noon. Afternoon runs from noon to 16:00, including “după prânz”. Evening ends at closing. All day uses that day’s shift bounds. Explicit times are preserved. Dayless, negative and unclear answers need review. Confirm these conventions with mentors.

The package follows the application’s current com.project.volunteer root. IntakeConfiguration accepts an IntakeStore bean for integration. Until the shared store and guard land, the fallback uses the event owner and active NGO role. The local/test memory fallback resets on restart. Set SHIFTS_STORE=mongo to exercise the Mongo adapter. It writes people and shifts in shiftEvents with a conditional revision check. Do not expose raw documents, private signup history or organizer fixtures on public endpoints.

## Checks

From backend on Windows run `.\gradlew.bat test --tests "com.project.volunteer.shifts.intake.*" bootJar`. The local challenge test runs only if both source files are present at the root. The optional database round trip requires a disposable loopback MongoDB URI passed to the test JVM as ion.test.uri. From frontend run `pnpm exec ng test --watch=false --include="src/app/pages/shifts/intake/*.spec.ts"` and `pnpm build`.
