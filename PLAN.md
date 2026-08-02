# Personal Journal App

## Context

The user has years of personal journal entries stored as plain text files (organized `{baseDir}/{year}/{Mon}{year}.txt`, e.g. `2005/Jan2005.txt`) and wants a web app to read, write, and search them without disturbing that archive. The goal is a small, self-hosted tool: Java Spring Boot API + Next.js/React frontend, entries stay as plain text files on disk (no database, no sidecar index), single hardcoded user (no real auth/accounts for v1). The user explicitly asked for an incremental plan with checkpoints so they can verify each layer works before building the next.

## Confirmed facts about the real data format

- Path pattern: `{baseDir}/{year}/{Mon}{year}.txt`, month always abbreviated to **3 characters** (e.g. `Jul2026.txt`, `Jan2005.txt`) — consistent across the whole archive, no format variance to defend against.
- Within a month file, each entry starts with a header line: `Weekday, Month Day, Year` (full weekday name, full month name, **unpadded** day — e.g. `Sunday, July 26, 2026`, `July 4, 2026`).
- One blank line after the header, then free-form prose body (may contain internal blank lines as paragraph breaks).
- Between entries: two blank lines (three consecutive `\n`) separate one entry's body from the next header. The last entry in a file has no trailing separator after it.
- No tags, no front matter, no structured metadata anywhere — out of scope for v1 per the user.

Example (`~/journal/2026/Jul2026.txt`, the real archive, now live):
```
Sunday, July 26, 2026

Here is what a normal entry looks like


Monday, July 27, 2026

Here is the next entry.
```

## Stack & scope decisions

- **Backend**: Java Spring Boot (Maven), REST API only.
- **Frontend**: Next.js + React + TypeScript, calls the backend via a `next.config.js` proxy rewrite so the browser only talks to `localhost:3000` (avoids CORS in dev).
- **Storage**: no database, no index files. Text files are the sole source of truth. Search scans files directly at request time.
- **Auth**: none in v1 — single hardcoded user. Revisit only if ever deployed remotely.
- **Config**: journal base directory is a config value (`journal.base-dir`, env var `JOURNAL_BASE_DIR`), never hardcoded — defaults to `~/journal` (working-directory-independent, so it's the same whether launched via Maven CLI or an IDE run config), override with `JOURNAL_BASE_DIR` to point elsewhere. The real archive lives at `~/journal`, outside this repo.
- **v1 features**: write & save entries, read/browse via calendar, search. No tags, no mood tracking, no deployment.

## Backend design (the bespoke part — get this right first)

### Parsing (`MonthFileParser`)
Entry boundaries are defined **only** by header-regex matches — never by counting blank lines — so multi-paragraph bodies with internal blank lines are never mistaken for entry separators.

```java
Pattern HEADER = Pattern.compile(
  "^(Sunday|Monday|Tuesday|Wednesday|Thursday|Friday|Saturday), " +
  "(January|February|...|December) (\\d{1,2}), (\\d{4})$");
```

1. Read file, split into lines with index tracking.
2. Record every line index matching `HEADER` — these are the only entry-boundary signal.
3. Each entry's raw span = `[headerIndex[i] .. headerIndex[i+1]-1]` (or EOF for the last). Store this raw text **verbatim** alongside the parsed `LocalDate` — untouched entries get echoed back byte-identical.
4. Clean `body` for the API: drop header + blank line, join rest, right-trim trailing blank lines.
5. Weekday in the header is not trusted for the date value — parse Month/Day/Year, and flag (don't fail) if the stated weekday doesn't match `date.getDayOfWeek()`.
6. Zero header matches in a file → return empty list + log warning, don't throw.

### Write-back (`EntrySerializer` / `MonthFileWriter`)
Never re-render a whole file from a template — this is what prevents corrupting unrelated entries.

1. Parse file into ordered `RawBlock { LocalDate date, String rawText }` list (untouched blocks are byte-identical to disk).
2. **Update**: replace only the target block's `rawText` with `header + "\n\n" + body.strip() + trailingSeparator` (`"\n\n"` if not last block, else `"\n"`).
3. **Create**: build canonical header via `DateTimeFormatter` (never trust client-typed weekday text), splice the new block into sorted-by-date position (supports backdating), fix up the separator of the preceding block if it was previously last.
4. Reassemble by concatenating blocks in order; write via temp-file + atomic `Files.move(REPLACE_EXISTING, ATOMIC_MOVE)`. Write a `.bak` copy before every write, at least through Phase 2, given this is irreplaceable personal history.
5. Reject `POST` for a date that already has a block (409) — edits go through `PUT` only.

### Filename resolution (`MonthFileNameResolver`)
Month is always a 3-letter abbreviation — no need to defend against mixed conventions. Regex `^([A-Za-z]{3})(\d{4})\.txt$`, parse the 3-letter code via `Month` + `TextStyle.SHORT`, build `Map<YearMonth, Path>` per year on demand (transient, not persisted — doesn't violate "no index file").

### REST API
- `GET /api/health` — resolved `baseDir` + exists/readable check (test this first, no parsing needed)
- `GET /api/years`
- `GET /api/years/{year}/months`
- `GET /api/months/{year}/{month}` — day-level summaries (date + snippet), drives the calendar
- `GET /api/entries/{date}` (ISO `yyyy-MM-dd`)
- `POST /api/entries` `{date, body}` — 409 if exists
- `PUT /api/entries/{date}` `{body}` — 404 if missing, date immutable via this endpoint
- `GET /api/search?q=...` — scans all `*.txt` under `baseDir` at request time, returns `{date, snippet}` matches

## Frontend design

Next.js App Router + TS. `next.config.js` `rewrites()`: `/api/:path*` → `http://localhost:8080/api/:path*`.

- `app/calendar/[year]/[month]/page.tsx` — month grid, marks days with entries
- `app/entry/[date]/page.tsx` — view/edit
- `app/entry/new/page.tsx` — create
- `app/search/page.tsx` — search bar + results
- `lib/api.ts` — typed fetch wrappers
- `lib/types.ts` — DTOs mirroring backend

## Phased plan with checkpoints

Every phase below must have its unit tests written and passing at 100% before moving to the next phase — this is a hard gate, not a nice-to-have. Phases 0/3 have little logic to unit test, so their gate is mostly the manual checkpoint; Phases 1, 2, and 4 are where the real test suites live.

**Phase 0 — Scaffolding**
Spring Boot skeleton (Maven, `journal.base-dir` wired) + Next.js skeleton, no real logic.
Tests: a trivial context-loads/smoke test for the Spring Boot app (`ApplicationTests`) so the test harness itself is proven wired up from day one.
✅ Checkpoint: `./mvnw spring-boot:run` serves a placeholder; `npm run dev` loads a blank page; `./mvnw test` passes (smoke test green).

**Phase 1 — Parsing core + minimal read API**
`MonthFileParser`, `JournalEntry` model, `MonthFileNameResolver`.
Tests (`MonthFileParserTest`, fixture files under `src/test/resources`): multi-entry file splits correctly; single-entry file; multi-paragraph body (internal blank lines preserved, not mistaken for a separator); last entry has no trailing separator; weekday/date mismatch is flagged, not fatal; zero-header-match file returns empty list, doesn't throw; unpadded single-digit day (`July 4, 2026`) parses. `MonthFileNameResolverTest`: 3-letter abbreviated filenames resolve to the right `YearMonth`; unrecognized filenames in the directory are ignored, not fatal.
✅ Checkpoint: `./mvnw test` passes 100% on the above; `curl localhost:8080/api/entries/2026-07-26` and `.../2026-07-27` both return correctly parsed JSON from the real example file.

**Phase 2 — Full CRUD + search + safe writes**
`EntrySerializer` splice writer, atomic writes + backup-on-write, `POST`/`PUT /api/entries`, `GET /api/years`, `GET /api/years/{year}/months`, `SearchService` + `GET /api/search`.
Tests (`EntrySerializerTest`): updating entry A leaves entry B byte-identical in the reassembled file; create appends correctly when it's the new last entry (trailing separator fixed on the previously-last block); backdated create splices between two existing entries with correct separators on both sides; create on a new (not-yet-existing) month file produces a well-formed single-entry file; `.bak` file is written before any mutation; update on a non-existent date returns 404 / create on an existing date returns 409 (`EntryControllerTest` or slice tests). `SearchServiceTest`: a known substring is found across multiple files/years; search is case-insensitive (confirm expected behavior with user if untested assumption); no matches returns empty, not an error.
✅ Checkpoint: `./mvnw test` passes 100% on the above; via curl — edit July 26's body, diff the file, confirm July 27 untouched; POST a July 28 entry, confirm file still well-formed in a plain text editor; `GET /api/search?q=normal` finds July 26.

**Phase 3 — Frontend scaffold + calendar (read-only)**
Proxy rewrite, `lib/api.ts`, calendar/month grid page, read-only entry view page.
Tests: unit test `lib/api.ts` fetch wrappers against a mocked fetch (correct URL/method built, response parsed into typed DTOs). Full E2E/browser testing isn't set up yet — this phase's real gate is the manual checkpoint.
✅ Checkpoint: `npm test` passes 100% on the api wrapper tests; `localhost:3000` shows July 2026 with the 26th/27th marked; clicking one renders the real entry text.

**Phase 4 — Entry editor wired to backend**
Edit page (GET+PUT), create page (POST), basic validation, redirect-on-save.
Tests: component/unit tests for the edit and create forms (validation rejects empty body, submit calls the right API wrapper with the right payload, success redirects) using mocked API calls — no need for a live backend in these tests.
✅ Checkpoint: `npm test` passes 100% including the new form tests; edit July 26 via UI, reload, confirm persisted; create a new entry via UI, confirm it appears on the calendar and the `.txt` file still looks correct in a plain editor.

**Phase 5 — Search UI**
Search page/bar, results with snippets, click-through to entry.
Tests: component test for the search page (query triggers the right API call, results render, empty results show an empty state) using mocked API calls.
✅ Checkpoint: `npm test` passes 100% including the new search tests; search a known keyword, see it in results, click through to the full entry.

**(Optional, post-v1)** Polish — loading/error states, alt timeline/list view, styling, moving the real archive path into a gitignored local profile. Not required for v1.

### Critical files
This project (`~/code/journal`) is the backend only:
- `src/main/java/com/journal/repository/MonthFileParser.java`
- `src/main/java/com/journal/repository/EntrySerializer.java`
- `src/main/java/com/journal/repository/MonthFileNameResolver.java`
- `src/main/java/com/journal/config/JournalProperties.java`
- `src/main/java/com/journal/web/EntryController.java`

The frontend is a separate sibling project at `~/code/journal-frontend`:
- `src/lib/api.ts`
- `next.config.ts`

## Verification

Each phase has two gates that must both pass before starting the next phase: (1) its unit test suite at 100% (`./mvnw test` for backend phases, `npm test` for frontend phases), and (2) its manual checkpoint (`curl` against the real example file for backend phases, browser interaction for frontend phases). Tests are written alongside the code in the same phase, not deferred to a later cleanup pass. No phase should be started until both gates pass on the prior phase.
