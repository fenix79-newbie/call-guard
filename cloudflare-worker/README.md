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

## Endpoints

- `POST /report` with `{ "reports": [ { "number", "reason", "client_hash", "payload_hash", "date" } ] }`
- `GET /export` with `Authorization: Bearer <EXPORT_TOKEN>`

The export body is `{ "reports": [ ... ] }`. `.github/workflows/aggregate-rules.yml` reads it once a week, drops `rules/whitelist.txt`, and writes `rules/blocklist.txt` when `MIN_REPORTS` unique client hashes agree.
