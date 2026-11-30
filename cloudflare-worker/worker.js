const REASONS = new Set(["scam", "telemarketer", "spam", "other"]);
const NUMBER = /^\+[1-9]\d{7,14}$/;
const HEX = /^[0-9a-f]{64}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const DAILY_LIMIT = 30;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "POST" && url.pathname === "/report") return handleReport(request, env);
    if (request.method === "GET" && url.pathname === "/export") return handleExport(request, env);
    return json({ error: "not_found" }, 404);
  },
};

async function handleReport(request, env) {
  const length = Number(request.headers.get("content-length") || "0");
  if (length > 65536) return json({ error: "too_large" }, 413);
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ error: "bad_json" }, 400);
  }
  const items = Array.isArray(body.reports) ? body.reports : [body];
  if (items.length === 0 || items.length > 50) return json({ error: "bad_batch" }, 400);
  let accepted = 0;
  for (const item of items) {
    const result = await acceptOne(item, env);
    if (result === "rate") return json({ error: "rate_limited", accepted }, 429);
    if (result === "ok") accepted += 1;
  }
  return json({ accepted }, 200);
}

async function acceptOne(item, env) {
  const number = String(item.number || "");
  const reason = String(item.reason || "");
  const client = String(item.client_hash || "").toLowerCase();
  const payload = String(item.payload_hash || "").toLowerCase();
  const date = String(item.date || "");
  if (!NUMBER.test(number) || !REASONS.has(reason) || !HEX.test(client) || !DATE.test(date)) return "skip";
  const expected = await sha256Hex(`${number}|${reason}|${client}`);
  if (expected !== payload) return "skip";
  const dedupeKey = `report:${number}:${client}`;
  const existing = await env.REPORTS.get(dedupeKey);
  if (existing) {
    await env.REPORTS.put(dedupeKey, JSON.stringify({ number, reason, client_hash: client, date }));
    return "ok";
  }
  const rateKey = `rate:${client}:${date}`;
  const used = Number((await env.REPORTS.get(rateKey)) || "0");
  if (used >= DAILY_LIMIT) return "rate";
  await env.REPORTS.put(rateKey, String(used + 1), { expirationTtl: 60 * 60 * 48 });
  await env.REPORTS.put(dedupeKey, JSON.stringify({ number, reason, client_hash: client, date }));
  return "ok";
}

async function handleExport(request, env) {
  const token = env.EXPORT_TOKEN || "";
  const header = request.headers.get("Authorization") || "";
  if (!token || header !== `Bearer ${token}`) return json({ error: "unauthorized" }, 401);
  const reports = [];
  let cursor;
  do {
    const page = await env.REPORTS.list({ prefix: "report:", cursor, limit: 1000 });
    for (const key of page.keys) {
      const raw = await env.REPORTS.get(key.name);
      if (!raw) continue;
      try {
        reports.push(JSON.parse(raw));
      } catch {
        // A damaged row is skipped. The export stays usable.
      }
    }
    cursor = page.list_complete ? undefined : page.cursor;
  } while (cursor);
  return json({ reports }, 200);
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

function json(body, status) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}
