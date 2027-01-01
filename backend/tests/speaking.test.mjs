import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { once } from "node:events";

Object.assign(process.env, {
  DATABASE_URL: "postgresql://localhost/test", GEMINI_API_KEY: "mock-only",
  JWT_ACCESS_SECRET: "x".repeat(40), JWT_REFRESH_SECRET: "y".repeat(40),
});
const { app } = await import("../dist/app.js");
const { signAccessToken } = await import("../dist/lib/jwt.js");
const token = signAccessToken("11111111-1111-1111-1111-111111111111");
const realFetch = globalThis.fetch;
let server, endpoint, reply, calls = 0;
const score = band => ({ band, feedback: "Nhận xét", suggestion: "Luyện tập" });
const example = { assessable: true, transcript: "Um, I went home.",
  criteria: { fluency: score(6), grammar: score(6), vocabulary: score(7), pronunciation: score(6) } };
before(async () => {
  server = app.listen(0, "127.0.0.1");
  await once(server, "listening");
  endpoint = "http://127.0.0.1:" + server.address().port + "/api/v1/ai/evaluate/speaking";
  globalThis.fetch = async (url, options) => {
    calls++;
    assert.match(url, /^https:\/\/generativelanguage\.googleapis\.com\//);
    const parts = JSON.parse(options.body).contents[0].parts;
    assert.equal(parts[0].inlineData.mimeType, "audio/wav");
    assert.equal(Buffer.from(parts[0].inlineData.data, "base64").toString("ascii", 0, 4), "RIFF");
    return Response.json({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(reply) }] } }] });
  };
});
after(() => { globalThis.fetch = realFetch; server.close(); });

function recording(seconds, format = "wav", silent = false) {
  const bytes = execFileSync(process.env.FFMPEG_PATH || "ffmpeg", ["-v","error","-f","lavfi","-i",
    silent ? "anullsrc=r=16000:cl=mono" : "sine=frequency=400:sample_rate=16000",
    "-t", String(seconds), ...(format === "mp4" ? ["-movflags","frag_keyframe+empty_moov"] : []),
    "-bitexact", "-f", format, "pipe:1"], { maxBuffer: 10000000 });
  // A non-seekable pipe leaves both RIFF lengths unset. Finalize the test file.
  if (format === "wav") {
    bytes.writeUInt32LE(bytes.length - 8, 4);
    bytes.writeUInt32LE(bytes.length - 44, 40);
  }
  return bytes;
}
async function post(data, type = "audio/wav", auth = true) {
  const body = new FormData();
  if (data) body.append("audio", new Blob([data], { type }), "recording");
  const response = await realFetch(endpoint, { method: "POST", body,
    headers: { connection: "close", ...(auth ? { authorization: "Bearer " + token } : {}) } });
  return { status: response.status, body: await response.json() };
}
for (const [seconds, format] of [[60,"wav"],[120,"mp4"],[180,"wav"],[180,"mp4"]]) {
  test(seconds + "s " + format + " upload and grading", async () => {
    reply = example;
    const r = await post(recording(seconds, format), "audio/" + format);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    assert.equal(r.body.estimatedBand, 6.5);
    assert.deepEqual(r.body.criteria, example.criteria);
    assert.equal(r.body.transcript, example.transcript);
    assert.ok(Math.abs(r.body.durationSeconds - seconds) <= 0.1);
  });
}
test("reject invalid uploads before Gemini", async () => {
  const start = calls;
  assert.equal((await post(null, undefined, false)).status, 401);
  assert.equal((await post(null)).status, 400);
  assert.equal((await post("bad", "text/plain")).status, 415);
  assert.equal((await post("bad")).body.error, "INVALID_AUDIO");
  assert.equal((await post(recording(59))).body.error, "INVALID_DURATION");
  assert.equal((await post(recording(181))).body.error, "INVALID_DURATION");
  assert.equal((await post(recording(60, "wav", true))).body.error, "NO_SPEECH");
  assert.equal(calls, start);
});
test("reject invalid AI output or unassessable speech", async () => {
  const wav = recording(60);
  reply = { ...example, criteria: { ...example.criteria, grammar: score(12) } };
  assert.equal((await post(wav)).status, 502);
  reply = { assessable: false };
  assert.equal((await post(wav)).body.error, "NO_SPEECH");
});
