# CSV import walkthrough

Use the synthetic `fixtures/signup.csv` with `fixtures/intake/demo.csv`. The separate `shortage.csv` adds S3 for the shortage demonstration. Use a different event for that variant after scheduling starts.

## First 55 seconds

- 0–15 s • Select the two files and choose **Verificați fișierele**. Nothing has been saved.
- 15–30 s • Filter by **Duplicate unite**. Alex links three source rows by email and phone. Sam and Rae both have blank phones and remain separate.
- 30–45 s • Open **De verificat**. Kim needs hours and Pat needs a contact. Add an interval for Kim to demonstrate a correction, then remove it to keep the rehearsal roster unchanged.
- 45–55 s • Confirm three available volunteers and two omitted. Repeat the same files to demonstrate zero new people. The event must still belong to the authenticated organizer.

## Checks

From backend on Windows run `.\gradlew.bat test --tests "com.project.volunteer.shifts.intake.*" bootJar`. The tests that use the organizers' sign-up sheet (`fixtures/intake/hackathon-volunteers.csv`, not committed) are skipped when that file is absent. The optional database round trip requires a disposable loopback MongoDB URI passed to the test JVM as ion.test.uri. From frontend run `pnpm exec ng test --watch=false --include="src/app/pages/shifts/intake/*.spec.ts"` and `pnpm build`.

## Reliability notes

Re-uploading the same answers in a different row order keeps manual corrections and skips. The import matches answers without using row numbers and updates the row references. It rebuilds records whose answers changed. A sign-up with no usable contact keeps its stored ID when the answers match.

When shift hours, posts or capacities change, the import keeps manual corrections and explicit skips for unchanged sign-ups. It recalculates availability from the new hours unless the organizer edited it by hand. Volunteers excluded automatically become eligible again when the issue clears.

Contacts: `0037369123456` and `+373 69 123 456` and `069123456` are one phone. A value that is present but unusable (email, phone, age) is ignored and reported in the issue list without echoing it. The latest valid age wins.

Availability also accepts line breaks between clauses, dash variants, `8.00-12.00`, `ora 9`, and the Russian connector `и`. Anything not fully understood, such as a clause without a day, stays empty and needs review.

### Import issues report

GET `/api/v1/events/{eventId}/shifts/preview/{previewId}/issues.csv` returns a UTF-8 CSV with a byte order mark for Excel. Columns are Fișier, Rând, Tip problemă, Explicație and Corecție sugerată. It reads only the caller's own unexpired preview, changes nothing and carries no names, contacts, ages, notes or raw answers. Cells that start with `=`, `+`, `-` or `@` are prefixed with an apostrophe.

From the frontend, call it through Angular HttpClient so the bearer interceptor adds the token. A plain link would be unauthenticated:

```ts
this.http.get(`/api/v1/events/${eventId}/shifts/preview/${previewId}/issues.csv`, { responseType: 'blob' })
  .subscribe(blob => { const url = URL.createObjectURL(blob); const a = document.createElement('a');
    a.href = url; a.download = 'probleme-import.csv'; a.click(); URL.revokeObjectURL(url); });
```

Show the button only while the preview is on screen. After 15 minutes the endpoint answers 409 and the user uploads again.

### Disposable database check

Start `docker run -d --name volunteer-test-mongo -p 127.0.0.1:27099:27017 mongo:7.0`, then run `$env:ION_TEST_URI='mongodb://127.0.0.1:27099/?directConnection=true'; .\gradlew.bat test --tests "com.project.volunteer.shifts.intake.*"` from backend. The tests read `ion.test.uri` or `ION_TEST_URI`, create their own databases and drop them. Remove only that container afterwards.
