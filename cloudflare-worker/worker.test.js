import test from "node:test";
import assert from "node:assert/strict";
import worker from "./worker.js";

class FakeKV {
  constructor() {
    this.map = new Map();
  }
  async get(key) {
    return this.map.has(key) ? this.map.get(key) : null;
  }
  async put(key, value) {
    this.map.set(key, value);
  }
  async list() {
    return { keys: [...this.map.keys()].filter((k) => k.startsWith("report:")).map((name) => ({ name })), list_complete: true };
  }
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

let counter = 0;
async function note(message, overrides = {}) {
  counter += 1;
  const id = `00000000-0000-4000-8000-${String(counter).padStart(12, "0")}`;
  const client = overrides.client || "a".repeat(64);
  const kind = overrides.kind || "bug";
  return {
    id,
    kind,
    message,
    app_version: "0.5.0",
    client_hash: client,
    payload_hash: overrides.payload_hash || (await sha256Hex(`${id}|${kind}|${message}|${client}`)),
    date: "2026-12-10",
  };
}

function post(path, body, ip = "203.0.113.7") {
  return new Request(`https://w.example${path}`, {
    method: "POST",
    headers: { "content-type": "application/json", "CF-Connecting-IP": ip },
    body: JSON.stringify(body),
  });
}

function setup() {
  const issues = [];
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    assert.equal(url, "https://api.github.com/repos/fenix79-newbie/call-guard/issues");
    assert.equal(init.headers.Authorization, "Bearer test-token");
    const payload = JSON.parse(init.body);
    issues.push(payload);
    return new Response(JSON.stringify({ number: 100 + issues.length }), { status: 201 });
  };
  const env = { REPORTS: new FakeKV(), GITHUB_TOKEN: "test-token" };
  return { issues, env, restore: () => (globalThis.fetch = realFetch) };
}

test("feedback becomes a GitHub issue and is acknowledged by id", async () => {
  const { issues, env, restore } = setup();
  try {
    const item = await note("The button on the home page does nothing for me");
    const response = await worker.fetch(post("/feedback", { feedback: [item] }), env);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { accepted: [item.id], rejected: [] });
    assert.equal(issues.length, 1);
    assert.match(issues[0].title, /^\[bug\] The button/);
    assert.match(issues[0].body, /> The button on the home page/);
    assert.deepEqual(issues[0].labels, ["feedback"]);
  } finally {
    restore();
  }
});

test("a retried id does not create a second issue", async () => {
  const { issues, env, restore } = setup();
  try {
    const item = await note("Please add a dark theme for the lookup page");
    await worker.fetch(post("/feedback", { feedback: [item] }), env);
    const again = await worker.fetch(post("/feedback", { feedback: [item] }), env);
    assert.deepEqual((await again.json()).accepted, [item.id]);
    assert.equal(issues.length, 1);
  } finally {
    restore();
  }
});

test("the same text sent twice files only one issue", async () => {
  const { issues, env, restore } = setup();
  try {
    const first = await note("Exactly the same words twice");
    const second = await note("  exactly the same WORDS twice ");
    const response = await worker.fetch(post("/feedback", { feedback: [first, second] }), env);
    assert.deepEqual((await response.json()).accepted, [first.id, second.id]);
    assert.equal(issues.length, 1);
  } finally {
    restore();
  }
});

test("a bad hash, kind, length or id is rejected without touching GitHub", async () => {
  const { issues, env, restore } = setup();
  try {
    const good = await note("This one is fine and long enough");
    const wrongHash = await note("Tampered after hashing here", { payload_hash: "b".repeat(64) });
    const wrongKind = await note("Unknown kind of note here", { kind: "spam" });
    const short = await note("hey");
    const long = await note("x".repeat(1001));
    const response = await worker.fetch(post("/feedback", { feedback: [good, wrongHash, wrongKind, short, long] }), env);
    const result = await response.json();
    assert.deepEqual(result.accepted, [good.id]);
    assert.deepEqual(result.rejected, [wrongHash.id, wrongKind.id, short.id, long.id]);
    assert.equal(issues.length, 1);
  } finally {
    restore();
  }
});

test("rate limit per install: the sixth note of a day gets 429 and the accepted ones are still listed", async () => {
  const { issues, env, restore } = setup();
  try {
    const batch = [];
    for (let i = 0; i < 6; i += 1) batch.push(await note(`Distinct note number ${i} with enough words`));
    const response = await worker.fetch(post("/feedback", { feedback: batch }), env);
    assert.equal(response.status, 429);
    const result = await response.json();
    assert.equal(result.error, "rate_limited");
    assert.equal(result.accepted.length, 5);
    assert.equal(issues.length, 5);
  } finally {
    restore();
  }
});

test("rate limit per network: new install ids from one address do not get around it", async () => {
  const { issues, env, restore } = setup();
  try {
    let limited = 0;
    for (let i = 0; i < 12; i += 1) {
      const item = await note(`Flood message number ${i} from one address`, { client: String(i % 10).repeat(64) });
      const response = await worker.fetch(post("/feedback", { feedback: [item] }, "198.51.100.9"), env);
      if (response.status === 429) limited += 1;
    }
    assert.equal(issues.length, 10);
    assert.equal(limited, 2);
  } finally {
    restore();
  }
});

test("a GitHub failure keeps the note unacknowledged and uncounted", async () => {
  const { env, restore } = setup();
  try {
    globalThis.fetch = async () => new Response("{}", { status: 500 });
    const item = await note("GitHub is down while this is sent");
    const response = await worker.fetch(post("/feedback", { feedback: [item] }), env);
    assert.equal(response.status, 502);
    assert.deepEqual((await response.json()).accepted, []);
    assert.equal([...env.REPORTS.map.keys()].filter((k) => k.startsWith("frate:") || k.startsWith("fb:")).length, 0);
  } finally {
    restore();
  }
});

test("without a GitHub token the endpoint says it is not configured", async () => {
  const item = await note("Nobody is listening yet for this one");
  const response = await worker.fetch(post("/feedback", { feedback: [item] }), { REPORTS: new FakeKV() });
  assert.equal(response.status, 503);
});

test("oversized or malformed bodies are refused", async () => {
  const { env, restore } = setup();
  try {
    const bad = await worker.fetch(new Request("https://w.example/feedback", { method: "POST", body: "{nope" }), env);
    assert.equal(bad.status, 400);
    const empty = await worker.fetch(post("/feedback", { feedback: [] }), env);
    assert.equal(empty.status, 400);
    const many = await worker.fetch(post("/feedback", { feedback: Array(11).fill({}) }), env);
    assert.equal(many.status, 400);
  } finally {
    restore();
  }
});

test("issue text defuses mentions, issue references and html", async () => {
  const { issues, env, restore } = setup();
  try {
    const item = await note("ping @octocat see #12 <script>alert(1)</script>\nsecond line @x");
    await worker.fetch(post("/feedback", { feedback: [item] }), env);
    const body = issues[0].body;
    assert.ok(!body.includes("@octocat"));
    assert.ok(!body.includes("#12"));
    assert.ok(!body.includes("<script>"));
    assert.ok(body.includes("> second line @\u200bx"));
    assert.ok(body.includes(`feedback-id: \`${item.id}\``));
    assert.ok(!issues[0].title.includes("[bug] [")); 
  } finally {
    restore();
  }
});

test("rule reports still work on their own path", async () => {
  const env = { REPORTS: new FakeKV() };
  const number = "+60123456789";
  const client = "c".repeat(64);
  const payload = await sha256Hex(`${number}|scam|${client}`);
  const response = await worker.fetch(
    post("/report", { reports: [{ number, reason: "scam", client_hash: client, payload_hash: payload, date: "2026-12-10" }] }),
    env,
  );
  assert.deepEqual(await response.json(), { accepted: 1 });
});
