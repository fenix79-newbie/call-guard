# CallGuard community reports

A free-tier Cloudflare Worker that stores sanitized spam-number reports in Workers KV. The Android app can keep using a private GitHub file with no server. This Worker is only for optional community reporting.

The phone uploads `number`, `reason` (`scam`, `telemarketer`, `spam`, or `other`), `client_hash`, `payload_hash`, and a UTC `date`. It does not upload notes, contact names, or the owner's phone number. Numbers found in the phone's contacts, and numbers whose source is PenipuMY, are not sent.

`payload_hash` is the lowercase hex SHA-256 of `number|reason|client_hash` (UTF-8). The Worker checks that hash before writing. The same `(number, client_hash)` is stored once. Each client hash can add 30 new numbers per UTC day.

## Deploy

```bash
cd cloudflare-worker
npx wrangler kv namespace create REPORTS
```

Put the printed id into `wrangler.toml`, then:

```bash
npx wrangler secret put EXPORT_TOKEN
npx wrangler deploy
```

`EXPORT_TOKEN` is a long random string. It is used by GitHub Actions and is not stored in the app.

## Feedback (v0.5.0)

The same Worker also takes anonymous feedback from the app and turns each note into a GitHub issue, so nobody needs a GitHub account. Rule reports and feedback are separate requests on separate paths with separate limits.

```bash
npx wrangler secret put GITHUB_TOKEN
```

`GITHUB_TOKEN` is a **fine-grained personal access token** limited to this one repository with only **Issues: Read and write**. It lives as a Worker secret and is never in the app or in this repository. `GITHUB_REPO` (default `fenix79-newbie/call-guard`) is set in `wrangler.toml`. Without `GITHUB_TOKEN` the endpoint answers 503 and the app keeps the notes queued.

Every accepted note becomes an issue titled `[kind] first words`, labelled `feedback` when the token may use that label. The text is quoted, `@` mentions and `#123` references are defused and `<` is escaped, so a stranger cannot ping people or link other issues.

Checks and limits, all enforced here and not only in the app:

- The body is at most 64 KB and 10 notes. Each note needs a UUID `id`, a `kind` of `bug`, `idea` or `other`, 5 to 1,000 characters, an `app_version`, a 64-character hex `client_hash` and a `payload_hash` equal to the SHA-256 of `id|kind|message|client_hash`. A note that fails is listed under `rejected`.
- Per install (`client_hash`): 5 new notes per UTC day. Per network address: 10 per day. In total: 100 per day. Past a limit the Worker answers 429 and still lists the notes it accepted.
- The network address is stored only as a SHA-256 counter key with a 48-hour expiry. It is never stored with the note text.
- The same `id` again is acknowledged without a second issue (the phone may retry after a lost reply). The same text again within 7 days is acknowledged and dropped.
- Counters are written only after GitHub confirms the issue, so a GitHub outage does not use up anyone's allowance. KV counters are not atomic, so the limits are a brake on abuse and not an exact quota.

Tests: `npm test` in this folder (Node 20 or later, no dependencies). CI runs them.

## Endpoints

- `POST /report` with `{ "reports": [ { "number", "reason", "client_hash", "payload_hash", "date" } ] }`
- `POST /feedback` with `{ "feedback": [ { "id", "kind", "message", "app_version", "client_hash", "payload_hash", "date" } ] }`. The reply is `{ "accepted": [ids], "rejected": [ids] }`.
- `GET /export` with `Authorization: Bearer <EXPORT_TOKEN>`

The export body is `{ "reports": [ ... ] }`. `.github/workflows/aggregate-rules.yml` reads it once a week, drops `rules/whitelist.txt`, and writes `rules/blocklist.txt` when `MIN_REPORTS` unique client hashes agree.
