const REASONS = new Set(["scam", "telemarketer", "spam", "other"]);
const NUMBER = /^\+[1-9]\d{7,14}$/;
const HEX = /^[0-9a-f]{64}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const DAILY_LIMIT = 30;

// Feedback. Kept apart from rule reports: its own path, its own package, its own limits.
const FEEDBACK_KINDS = new Set(["bug", "idea", "other"]);
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const VERSION = /^[0-9A-Za-z.+-]{1,24}$/;
const FEEDBACK_MIN = 5;
const FEEDBACK_MAX = 1000;
const FEEDBACK_BATCH_MAX = 10;
const FEEDBACK_PER_CLIENT_DAILY = 5;
const FEEDBACK_PER_NETWORK_DAILY = 10;
const FEEDBACK_GLOBAL_DAILY = 100;
const DEFAULT_REPO = "fenix79-newbie/call-guard";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "POST" && url.pathname === "/report") return handleReport(request, env);
    if (request.method === "POST" && url.pathname === "/feedback") return handleFeedback(request, env);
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

async function handleFeedback(request, env) {
  if (!env.GITHUB_TOKEN) return json({ error: "not_configured" }, 503);
  const length = Number(request.headers.get("content-length") || "0");
  if (length > 65536) return json({ error: "too_large" }, 413);
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ error: "bad_json" }, 400);
  }
  const items = Array.isArray(body.feedback) ? body.feedback : [];
  if (items.length === 0 || items.length > FEEDBACK_BATCH_MAX) return json({ error: "bad_batch" }, 400);
  const network = await sha256Hex(`net|${request.headers.get("CF-Connecting-IP") || "unknown"}`);
  const accepted = [];
  const rejected = [];
  for (const item of items) {
    const result = await acceptFeedback(item, env, network);
    if (result.status === "ok") accepted.push(result.id);
    else if (result.status === "skip") rejected.push(result.id);
    else if (result.status === "rate") return json({ error: "rate_limited", accepted, rejected }, 429);
    else return json({ error: "upstream", accepted, rejected }, 502);
  }
  return json({ accepted, rejected }, 200);
}

async function acceptFeedback(item, env, network) {
  const id = String(item && item.id || "");
  const kind = String(item && item.kind || "");
  const message = typeof (item && item.message) === "string" ? item.message : "";
  const version = String(item && item.app_version || "");
  const client = String(item && item.client_hash || "").toLowerCase();
  const payload = String(item && item.payload_hash || "").toLowerCase();
  const date = String(item && item.date || "");
  const bad = { status: "skip", id };
  if (!UUID.test(id) || !FEEDBACK_KINDS.has(kind) || !HEX.test(client) || !DATE.test(date) || !VERSION.test(version)) return bad;
  if (message.length < FEEDBACK_MIN || message.length > FEEDBACK_MAX) return bad;
  if ((await sha256Hex(`${id}|${kind}|${message}|${client}`)) !== payload) return bad;

  // Already filed: the phone may retry after a lost reply. Say yes again without a second issue.
  if (await env.REPORTS.get(`fb:${id}`)) return { status: "ok", id };
  // The same text again within a week is spam or a double tap. Accept it quietly, file nothing.
  const textKey = `fbtext:${await sha256Hex(message.trim().toLowerCase())}`;
  if (await env.REPORTS.get(textKey)) return { status: "ok", id };

  const day = new Date().toISOString().slice(0, 10);
  const clientKey = `frate:c:${client}:${day}`;
  const networkKey = `frate:n:${network}:${day}`;
  const globalKey = `frate:g:${day}`;
  const [clientUsed, networkUsed, globalUsed] = await Promise.all([
    env.REPORTS.get(clientKey),
    env.REPORTS.get(networkKey),
    env.REPORTS.get(globalKey),
  ]).then((values) => values.map((value) => Number(value || "0")));
  if (clientUsed >= FEEDBACK_PER_CLIENT_DAILY || networkUsed >= FEEDBACK_PER_NETWORK_DAILY || globalUsed >= FEEDBACK_GLOBAL_DAILY) {
    return { status: "rate", id };
  }

  const issue = await createIssue(env, id, kind, message, version, date);
  if (!issue) return { status: "upstream", id };

  const ttl = { expirationTtl: 60 * 60 * 48 };
  await Promise.all([
    env.REPORTS.put(`fb:${id}`, String(issue), { expirationTtl: 60 * 60 * 24 * 30 }),
    env.REPORTS.put(textKey, "1", { expirationTtl: 60 * 60 * 24 * 7 }),
    env.REPORTS.put(clientKey, String(clientUsed + 1), ttl),
    env.REPORTS.put(networkKey, String(networkUsed + 1), ttl),
    env.REPORTS.put(globalKey, String(globalUsed + 1), ttl),
  ]);
  return { status: "ok", id };
}

// Anything typed by a stranger ends up in a public issue. Defuse mentions, issue references and HTML.
function sanitizeText(text) {
  return String(text)
    .replace(/\r\n?/g, "\n")
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, "")
    .replace(/@/g, "@\u200b")
    .replace(/#(\d)/g, "#\u200b$1")
    .replace(/</g, "&lt;");
}

function buildIssue(id, kind, message, version, date) {
  const clean = sanitizeText(message).trim();
  const firstLine = clean.split("\n")[0].replace(/[\[\]]/g, "").trim().slice(0, 60);
  const quoted = clean.split("\n").map((line) => `> ${line}`).join("\n");
  return {
    title: `[${kind}] ${firstLine || "feedback"}`,
    body: [
      `Anonymous feedback from the CallGuard app (version ${version}, type: ${kind}).`,
      "",
      quoted,
      "",
      "---",
      `feedback-id: \`${id}\` · submitted ${date} (UTC)`,
    ].join("\n"),
  };
}

async function createIssue(env, id, kind, message, version, date) {
  const repo = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(env.GITHUB_REPO || "") ? env.GITHUB_REPO : DEFAULT_REPO;
  const { title, body } = buildIssue(id, kind, message, version, date);
  for (const labels of [["feedback"], []]) {
    let response;
    try {
      response = await fetch(`https://api.github.com/repos/${repo}/issues`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.GITHUB_TOKEN}`,
          Accept: "application/vnd.github+json",
          "X-GitHub-Api-Version": "2022-11-28",
          "User-Agent": "callguard-feedback-worker",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ title, body, labels }),
      });
    } catch {
      return null;
    }
    if (response.status === 201) {
      const created = await response.json().catch(() => ({}));
      return Number(created.number) || 1;
    }
    // A label the token may not create: try once more without it.
    if (response.status !== 422 || labels.length === 0) return null;
  }
  return null;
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
