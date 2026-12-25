import assert from "node:assert/strict";
import { after, before, beforeEach, test } from "node:test";

// Không dùng API key thật và không gọi mạng: mọi phản hồi AI đều được giả lập.
process.env.DATABASE_URL = "postgresql://bandup:test@127.0.0.1:5432/bandup?schema=public";
process.env.JWT_ACCESS_SECRET = "local_test_access_secret_never_for_production_012345";
process.env.JWT_REFRESH_SECRET = "local_test_refresh_secret_never_for_production_987654";
process.env.GEMINI_API_KEY = "mock-key-do-not-use";
for (const name of ["AI_BASE_URL", "BASE_URL", "OPENAI_BASE_URL", "ROUTER_BASE_URL"]) process.env[name] = "";

const { app } = await import("../dist/app.js");
const { prisma } = await import("../dist/config/database.js");
const { generateVocabularyPassage } = await import("../dist/services/ai_vocabulary_passage.service.js");

const input = {
  words: [
    { word: "deteriorate", meaningVi: "suy giảm", example: "Air quality continues to deteriorate." },
    { word: "mitigate", meaningVi: "giảm nhẹ", example: "Trees mitigate the effects of heat." },
    { word: "a blessing in disguise", meaningVi: "trong cái rủi có cái may", example: "Losing that job was a blessing in disguise." },
  ],
};
const good = {
  title: "A City Learns to Breathe",
  passage: "Air quality in the city had deteriorated for years. Planting trees helped to mitigate the problem. In the end, the crisis was a blessing in disguise.",
  translationVi: "Chất lượng không khí của thành phố đã suy giảm trong nhiều năm. Trồng cây giúp giảm nhẹ vấn đề.",
  usedWords: [
    { word: "deteriorate", form: "deteriorated" },
    { word: "mitigate", form: "mitigate" },
    { word: "a blessing in disguise", form: "a blessing in disguise" },
  ],
};
const gemini = (value) => Response.json({ candidates: [{ content: { parts: [{ text: typeof value === "string" ? value : JSON.stringify(value) }] } }] });
const sequence = (...steps) => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url: String(url), init });
    const step = steps[Math.min(calls.length, steps.length) - 1];
    if (step instanceof Error) throw step;
    return step();
  };
  return { fetchImpl, calls };
};
const run = (fetchImpl) => generateVocabularyPassage(input, { fetchImpl, apiKey: "k" });

const originalFetch = globalThis.fetch;
let listener;
let baseUrl;
let upstream;
before(async () => {
  globalThis.fetch = (url, init) => String(url).startsWith("https://generativelanguage.googleapis.com/") ? upstream(url, init) : originalFetch(url, init);
  await new Promise((resolve) => { listener = app.listen(0, "127.0.0.1", resolve); });
  baseUrl = `http://127.0.0.1:${listener.address().port}/api/v1/ai/evaluate/vocabulary-passage`;
});
beforeEach(() => { upstream = async () => gemini(good); });
after(async () => {
  globalThis.fetch = originalFetch;
  await new Promise((resolve) => listener.close(resolve));
  await prisma.$disconnect();
});
const post = (body) => originalFetch(baseUrl, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });

test("Trả về đoạn văn và dạng từ thật trong bài", async () => {
  const { fetchImpl, calls } = sequence(() => gemini(good));
  const result = await run(fetchImpl);
  assert.deepEqual(result.usedWords, good.usedWords);
  assert.deepEqual(result.missingWords, []);
  assert.equal(calls.length, 1);
  assert.ok(!calls[0].url.includes("key="), "API key không được nằm trong URL");
  assert.equal(calls[0].init.headers["x-goog-api-key"], "k");
  const sent = JSON.parse(calls[0].init.body).contents[0].parts[0].text;
  for (const { word, example } of input.words) assert.ok(sent.includes(word) && sent.includes(example));
});

test("Chấp nhận JSON bọc trong markdown", async () => {
  const { fetchImpl } = sequence(() => gemini("```json\n" + JSON.stringify(good) + "\n```"));
  assert.equal((await run(fetchImpl)).title, good.title);
});

test("Thiếu từ thì thử lại model khác", async () => {
  const partial = { ...good, passage: good.passage.replace("mitigate", "reduce") };
  const { fetchImpl, calls } = sequence(() => gemini(partial), () => gemini(good));
  assert.deepEqual((await run(fetchImpl)).missingWords, []);
  assert.equal(calls.length, 2);
});

test("AI khai đã dùng từ nhưng bài không có thì báo missingWords", async () => {
  const partial = { ...good, passage: good.passage.replace("mitigate", "reduce") };
  const { fetchImpl } = sequence(() => gemini(partial));
  const result = await run(fetchImpl);
  assert.deepEqual(result.missingWords, ["mitigate"]);
  assert.ok(!result.usedWords.some((item) => item.word === "mitigate"));
});

test("AI khai một từ không liên quan thì không được chấp nhận", async () => {
  const lie = { ...good, passage: good.passage.replace("mitigate", "reduce"), usedWords: [good.usedWords[0], { word: "mitigate", form: "city" }, good.usedWords[2]] };
  const { fetchImpl } = sequence(() => gemini(lie));
  assert.deepEqual((await run(fetchImpl)).missingWords, ["mitigate"]);
});

test("Lỗi của AI được đổi thành mã lỗi rõ ràng", async () => {
  const timeout = Object.assign(new Error("late"), { name: "TimeoutError" });
  const cases = [
    [() => new Response("", { status: 429 }), 429, "AI_RATE_LIMITED"],
    [() => new Response("", { status: 403 }), 503, "AI_NOT_CONFIGURED"],
    [() => new Response("", { status: 500 }), 502, "AI_UPSTREAM_ERROR"],
    [() => gemini("không phải JSON"), 502, "AI_INVALID_RESPONSE"],
    [timeout, 504, "AI_TIMEOUT"],
    [new Error("offline"), 502, "AI_UNAVAILABLE"],
  ];
  for (const [step, status, code] of cases) {
    await assert.rejects(run(sequence(step).fetchImpl), (error) => error.status === status && error.code === code);
  }
});

test("HTTP: dữ liệu hợp lệ trả 200", async () => {
  const res = await post(input);
  assert.equal(res.status, 200);
  assert.equal((await res.json()).passage, good.passage);
});

test("HTTP: quá ít từ, quá nhiều từ hoặc trùng từ trả 400", async () => {
  const many = Array.from({ length: 9 }, (_, i) => ({ ...input.words[0], word: `word${i}` }));
  for (const words of [input.words.slice(0, 2), many, [input.words[0], input.words[0], input.words[1]]]) {
    const res = await post({ words });
    assert.equal(res.status, 400);
    assert.equal((await res.json()).error, "VALIDATION_ERROR");
  }
});
