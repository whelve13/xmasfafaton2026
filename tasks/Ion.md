# Ion • CSV import and availability

## Turn sign-ups into usable records
Branch feat/import-preview • Reviewer Mihai. Own B/intake, F/intake, matching tests and fixtures/intake. B and F are defined in TEAM.md. Deliver both file parsers, the review screen and import endpoints.

### I1 • Read both real formats
- Pair fixtures/signup.csv with fixtures/intake/demo.csv and shortage.csv. Use the two-shift and three-shift examples in the playbook. Request any Gradle dependency from Denis. Use a tested CSV reader for UTF-8 BOM, quotes, escaped quotes, embedded commas or newlines and semicolon files. Preserve physical row numbers. Never split CSV on commas by hand.
- Support Marca temporală, Nume complet, Email, Telefon, Vârsta, Disponibilitate, Post preferat, Mărime tricou and Observații plus the English fixture aliases. Normalize headers separately from values. Keep phone numbers as text. Keep notes private and out of logs.
- Parse ture.csv fields ID, Zi, Început, Sfârșit, Post, Minim and Maxim. Validate unique IDs, weekend days, real times, end after start and 0 ≤ min ≤ max. Flag invalid rows with a clear reason. Allow valid rows to continue. Stop for missing required headers with a fix suggestion.

### I2 • Merge people without losing corrections
- Trim and lowercase emails. Remove phone punctuation. Normalize valid 0XXXXXXXX and +373XXXXXXXX to one Moldovan key. Preserve other valid international numbers including +1 fixtures. Never match missing or invalid keys. Use email OR phone, including transitive chains.
- Keep a stable event-specific person ID and all source row references. Sort by parsed timestamp, not file position. Prefer the latest nonblank value, flag conflicting names and changed availability, display the earlier value and allow organizer override. Avoid quietly unioning old and new availability.
- Keep people with no usable identity in review. A missing preference is neutral. Missing or ambiguous availability must not make someone available all weekend. Keep signup data separate from login accounts.

### I3 • First handoff
- Send Mihai safe person IDs, preferred posts and half-open windows with normalized shifts. Give Liviu an IntakePage component under F/intake and sample preview errors. Request the shared route from Liviu. Keep all intake-specific HTTP logic inside your folder.

### Before integrating
- Post one sanitized preview and one committed result with all private fields removed from the example. Show that the original file can be uploaded a second time with zero new identities.

## Make the preview trustworthy
Target all 10 import points and contribute to robustness and ease of use. Run the judges' file through the same import path as the supplied data. Counts are regression checks only.

### I4 • Parse the 44 nonblank availability forms
- Normalize case, diacritics, dashes, abbreviations and whitespace. Recognize Romanian, English and Russian weekend names, including суббота утро and воскресенье весь день. Parse multiple clauses independently. Apply shared modifiers to both days when explicit.
- Confirm day parts with mentors. Proposed event defaults are morning 08:00–12:00, afternoon 12:00–16:00 and evening 16:00 to closing. Use event hours for all-day. Keep explicit times exact. Saturday 10–16 cannot cover 08–12. Merge adjacent windows only within one day.
- Flag dayless “după ora 14”, “depinde”, unknowns, blank entries and Friday-only offers. Never assign a negated day. Ask for confirmation before inferring the other day. Show the original phrase beside editable day and time fields.

### I5 • Deliver preview and commit
- Implement POST E/preview and POST E/import from the playbook. Build a Romanian two-file picker, summary counts, merge reasons, row-level corrections, skipped-row summary and clear confirm button. A cancelled preview changes nothing. Escape uploaded text when rendered.
- Bind preview IDs to the event and organizer. Reject expired or stale submissions. Make repeat upload stable and preserve marks. Hand off the committed revision to Liviu for refresh and tell Mihai which rows were excluded.

### I6 • Evidence and demo
- Supplied files should produce 150 sign-ups, 90 singletons and 30 merged pairs, 120 identities total. Check 4 blank emails, 8 blank phones, 2 blank availability cells, 43 blank preferences and 14 shifts. Sixteen duplicate pairs differ in raw availability text. Review meaning before classifying changes.
- Test the Alex chain, blank Sam and Rae phones, reversed rows, bad bounds, malformed UTF-8, missing cells and a second import. In the demo show one merge and one recoverable issue in 55 seconds. Commit synthetic tests only. If time is tight keep manual review and drop cosmetic import charts.
