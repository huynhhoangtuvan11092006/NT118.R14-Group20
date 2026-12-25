import assert from "node:assert/strict";
import { after, before, test } from "node:test";

process.env.DATABASE_URL = "postgresql://bandup:test@127.0.0.1:5432/bandup?schema=public";
process.env.JWT_ACCESS_SECRET = "local_test_access_secret_never_for_production_012345";
process.env.JWT_REFRESH_SECRET = "local_test_refresh_secret_never_for_production_987654";
process.env.GEMINI_API_KEY = "mock-vocab-key-do-not-leak";

const { app } = await import("../dist/app.js");
const { prisma } = await import("../dist/config/database.js");
const { lookupVocabulary, generateVocabularyStory, findExactWordOccurrences } = await import(
  "../dist/services/ai_vocabulary.service.js"
);
const { signAccessToken } = await import("../dist/lib/jwt.js");

const originalFetch = globalThis.fetch;
let listener;
let baseUrl;

const sampleLookupPayload = {
  word: "biodiversity",
  phonetic: "/ˌbaɪ.oʊ.daɪˈvɜːr.sə.t̬i/",
  partOfSpeech: "noun",
  cefrLevel: "C1",
  band: 7.5,
  meaningVi: "Đa dạng sinh học",
  englishDefinition:
    "The variety of plant and animal life in a particular habitat, ecosystem, or across the world.",
  example:
    "The deliberate reintroduction of indigenous trees has noticeably restored local biodiversity.",
  exampleVi:
    "Việc trồng lại có chủ đích các loài cây bản địa đã phục hồi rõ rệt sự đa dạng sinh học địa phương.",
  collocations: ["restore biodiversity", "marine biodiversity"],
  synonyms: ["biological diversity", "ecological variety"],
  antonyms: "",
};

const sampleStoryContent =
  "In the heart of the Amazon basin, scientists observed severe deterioration of local water quality.\n\n" +
  "However, an innovative agroforestry project stepped in to protect the fragile canopy. " +
  "By planting indigenous tree species, researchers restored local biodiversity and substantiated their initial hypothesis.";

const sampleStoryPayload = {
  title: "The Guardian of the Canopy",
  content: sampleStoryContent,
  targetWords: [
    {
      word: "biodiversity",
      partOfSpeech: "noun",
      ipa: "/ˌbaɪ.oʊ.daɪˈvɜːr.sə.t̬i/",
      cefrLevel: "C1",
      band: 7.5,
      meaningVi: "Đa dạng sinh học",
      englishDefinition: "Variety of living species in an ecosystem.",
      exampleInStory:
        "By planting indigenous tree species, researchers restored local biodiversity and substantiated their initial hypothesis.",
      exampleInStoryVi:
        "Bằng cách trồng các loài cây bản địa, các nhà nghiên cứu đã phục hồi đa dạng sinh học địa phương.",
    },
    {
      word: "indigenous",
      partOfSpeech: "adj",
      ipa: "/ɪnˈdɪdʒ.ə.nəs/",
      cefrLevel: "C1",
      band: 7.5,
      meaningVi: "Bản địa",
      englishDefinition: "Originating or occurring naturally in a particular place.",
      exampleInStory: "",
      exampleInStoryVi: "",
    },
    {
      word: "deterioration",
      partOfSpeech: "noun",
      ipa: "/dɪˌtɪr.i.əˈreɪ.ʃən/",
      cefrLevel: "C1",
      band: 7.5,
      meaningVi: "Sự suy thoái",
      englishDefinition: "The process of becoming progressively worse.",
      exampleInStory: "",
      exampleInStoryVi: "",
    },
    {
      word: "extraHallucinatedWord",
      partOfSpeech: "noun",
      meaningVi: "Không được nằm trong kết quả",
    },
  ],
};

let nextGlobalFetchHandler = null;

before(async () => {
  globalThis.fetch = async (url, init) => {
    if (nextGlobalFetchHandler) {
      return nextGlobalFetchHandler(url, init);
    }
    if (String(url).startsWith("https://generativelanguage.googleapis.com/")) {
      const bodyStr = String(init?.body ?? "");
      const isStoryRequest = bodyStr.includes("Mandatory target words");
      const jsonText = isStoryRequest
        ? JSON.stringify(sampleStoryPayload)
        : JSON.stringify(sampleLookupPayload);
      return Response.json({
        candidates: [{ content: { parts: [{ text: jsonText }] } }],
      });
    }
    return originalFetch(url, init);
  };

  await new Promise((resolve) => {
    listener = app.listen(0, "127.0.0.1", resolve);
  });
  baseUrl = `http://127.0.0.1:${listener.address().port}`;
});

after(async () => {
  globalThis.fetch = originalFetch;
  await new Promise((resolve) => listener.close(resolve));
  await prisma.$disconnect();
});

test("POST /api/v1/ai/vocabulary/lookup rejects empty or non-English word with 400", async () => {
  const res = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/lookup`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ word: "   " }),
  });
  assert.equal(res.status, 400);
  const json = await res.json();
  assert.equal(json.error, "VALIDATION_ERROR");

  const resNumeric = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/lookup`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ word: "12345" }),
  });
  assert.equal(resNumeric.status, 400);
});

test("POST /api/v1/ai/vocabulary/lookup returns structured JSON (guest or JWT) and never leaks API key", async () => {
  const res = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/lookup`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      word: "biodiversity",
      contextSentence: "The reintroduction of trees restored local biodiversity.",
      readingTitle: "Reforestation & Microclimate",
    }),
  });
  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.word, "biodiversity");
  assert.equal(json.partOfSpeech, "noun");
  assert.equal(json.cefrLevel, "C1");
  assert.equal(json.band, 7.5);
  assert.equal(json.meaningVi, "Đa dạng sinh học");
  assert.equal(json.collocations, "restore biodiversity, marine biodiversity");
  assert.equal(json.synonyms, "biological diversity, ecological variety");
  assert.ok(!JSON.stringify(json).includes("mock-vocab-key-do-not-leak"));
});

test("lookupVocabulary returns null band when AI returns invalid/ungrounded band", async () => {
  const result = await lookupVocabulary(
    { word: "mitigate", contextSentence: "", readingTitle: "" },
    {
      apiKey: "mock-vocab-key-do-not-leak",
      fetchImpl: async () =>
        Response.json({
          candidates: [
            {
              content: {
                parts: [
                  {
                    text: JSON.stringify({
                      word: "mitigate",
                      phonetic: "",
                      partOfSpeech: "verb",
                      cefrLevel: "INVALID",
                      band: 2.0,
                      meaningVi: "Giảm nhẹ",
                      englishDefinition: "Make less severe.",
                      example: "",
                      exampleVi: "",
                      collocations: "",
                      synonyms: "",
                      antonyms: "",
                    }),
                  },
                ],
              },
            },
          ],
        }),
    },
  );
  assert.equal(result.band, null);
  assert.equal(result.cefrLevel, "");
});

test("POST /api/v1/ai/vocabulary/story rejects empty targetWords and invalid length with 400", async () => {
  const resEmpty = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/story`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ targetWords: [], targetBand: "6.5 - 7.5", length: "MEDIUM" }),
  });
  assert.equal(resEmpty.status, 400);

  const resInvalidLen = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/story`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      targetWords: [{ word: "biodiversity" }],
      targetBand: "6.5 - 7.5",
      length: "HUGE",
    }),
  });
  assert.equal(resInvalidLen.status, 400);
});

test("POST /api/v1/ai/vocabulary/story verifies target words, filters extra words, computes wordCount & occurrences", async () => {
  const token = signAccessToken("693cd292-a1f0-4400-9efa-b78b8d6ae7e9");
  const res = await originalFetch(`${baseUrl}/api/v1/ai/vocabulary/story`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      authorization: `Bearer ${token}`,
    },
    body: JSON.stringify({
      targetWords: [
        { savedWordId: "rvocab_1", word: "biodiversity", partOfSpeech: "noun", meaningVi: "Đa dạng sinh học" },
        { savedWordId: "rvocab_2", word: "indigenous", partOfSpeech: "adj", meaningVi: "Bản địa" },
        { savedWordId: "rvocab_3", word: "deterioration", partOfSpeech: "noun", meaningVi: "Sự suy thoái" },
      ],
      targetBand: "6.5 - 7.5",
      length: "MEDIUM",
      topic: "Environment",
    }),
  });
  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.title, "The Guardian of the Canopy");
  assert.equal(json.topic, "Environment");
  assert.equal(json.length, "MEDIUM");
  assert.equal(json.lengthLabel, "Vừa");
  assert.equal(json.targetWords.length, 3);
  assert.ok(!json.targetWords.some((w) => w.word === "extraHallucinatedWord"));
  for (const tw of json.targetWords) {
    assert.ok(tw.occurrences.length >= 1, `Expected occurrence offsets for ${tw.word}`);
    const first = tw.occurrences[0];
    assert.equal(json.content.slice(first.start, first.end).toLowerCase(), tw.word.toLowerCase());
    assert.ok(tw.exampleInStory.length > 0);
  }
  const expectedWords = json.content.trim().split(/\s+/).length;
  assert.equal(json.wordCount, expectedWords);
  assert.ok(json.readingTimeMinutes >= 1);
});

test("generateVocabularyStory retries when first draft omits a target word and succeeds on second attempt", async () => {
  let calls = 0;
  const result = await generateVocabularyStory(
    {
      targetWords: [
        { savedWordId: "id_1", word: "biodiversity", partOfSpeech: "noun", meaningVi: "Đa dạng sinh học" },
        { savedWordId: "id_2", word: "substantiate", partOfSpeech: "verb", meaningVi: "Chứng minh" },
      ],
      targetBand: "6.5 - 7.5",
      length: "SHORT",
      topic: "Environment",
    },
    {
      apiKey: "mock-vocab-key-do-not-leak",
      fetchImpl: async (_url, init) => {
        calls++;
        if (calls === 1) {
          // Missing "substantiate"
          return Response.json({
            candidates: [
              {
                content: {
                  parts: [
                    {
                      text: JSON.stringify({
                        title: "Draft One",
                        content:
                          "Forest restoration protects biodiversity across mountain valleys and supports rural communities every season.",
                        targetWords: [{ word: "biodiversity", meaningVi: "Đa dạng sinh học" }],
                      }),
                    },
                  ],
                },
              },
            ],
          });
        }
        assert.ok(String(init.body).includes("substantiate"));
        return Response.json({
          candidates: [
            {
              content: {
                parts: [
                  {
                    text: JSON.stringify({
                      title: "Draft Two",
                      content:
                        "Forest restoration protects biodiversity across mountain valleys, and field measurements substantiate long-term ecological recovery.",
                      targetWords: [
                        { word: "biodiversity", meaningVi: "Đa dạng sinh học" },
                        { word: "substantiate", meaningVi: "Chứng minh" },
                      ],
                    }),
                  },
                ],
              },
            },
          ],
        });
      },
    },
  );
  assert.equal(calls, 2);
  assert.equal(result.title, "Draft Two");
  assert.equal(result.targetWords.length, 2);
});

test("generateVocabularyStory throws 502 AI_STORY_INCOMPLETE if target words stay missing across retries", async () => {
  await assert.rejects(
    () =>
      generateVocabularyStory(
        {
          targetWords: [
            { savedWordId: "id_1", word: "biodiversity", partOfSpeech: "noun", meaningVi: "" },
            { savedWordId: "id_2", word: "evapotranspiration", partOfSpeech: "noun", meaningVi: "" },
          ],
          targetBand: "7.5",
          length: "SHORT",
          topic: "Environment",
        },
        {
          apiKey: "mock-vocab-key-do-not-leak",
          fetchImpl: async () =>
            Response.json({
              candidates: [
                {
                  content: {
                    parts: [
                      {
                        text: JSON.stringify({
                          title: "Incomplete Story",
                          content:
                            "This story only includes biodiversity and deliberately leaves out the second required academic vocabulary item.",
                          targetWords: [{ word: "biodiversity", meaningVi: "Đa dạng sinh học" }],
                        }),
                      },
                    ],
                  },
                },
              ],
            }),
        },
      ),
    (err) => err?.status === 502 && err?.code === "AI_STORY_INCOMPLETE",
  );
});

test("lookupVocabulary maps timeout to 504 AI_TIMEOUT without leaking key", async () => {
  await assert.rejects(
    () =>
      lookupVocabulary(
        { word: "resilient", contextSentence: "", readingTitle: "" },
        {
          apiKey: "mock-vocab-key-do-not-leak",
          timeoutMs: 2000,
          fetchImpl: async () => {
            const err = new Error("Aborted");
            err.name = "TimeoutError";
            throw err;
          },
        },
      ),
    (err) =>
      err?.status === 504 &&
      err?.code === "AI_TIMEOUT" &&
      !String(err.message).includes("mock-vocab-key-do-not-leak"),
  );
});

test("lookupVocabulary never invents a meaning when AI is not configured", async () => {
  await assert.rejects(
    () => lookupVocabulary({ word: "rooftop", contextSentence: "", readingTitle: "" }, { apiKey: "CHANGE_ME" }),
    (err) => err?.status === 503 && err?.code === "AI_NOT_CONFIGURED",
  );
});

test("generateVocabularyStory sends flashcard examples, returns translation and keeps the key out of the URL", async () => {
  let request;
  const result = await generateVocabularyStory(
    {
      targetWords: [
        { savedWordId: "a", word: "rooftop", partOfSpeech: "noun", meaningVi: "Sân thượng", example: "The rooftop farm is in Paris." },
      ],
      targetBand: "6.5",
      length: "SHORT",
      topic: "General",
    },
    {
      apiKey: "mock-vocab-key-do-not-leak",
      fetchImpl: async (url, init) => {
        request = { url: String(url), init };
        const story = {
          title: "City Farm",
          content: "Every morning, Lan climbs to the rooftop and waters the vegetables she shares with her neighbours.",
          translationVi: "Mỗi sáng, Lan leo lên sân thượng tưới rau.",
          targetWords: [],
        };
        return Response.json({ candidates: [{ content: { parts: [{ text: JSON.stringify(story) }] } }] });
      },
    },
  );
  assert.equal(result.translationVi, "Mỗi sáng, Lan leo lên sân thượng tưới rau.");
  assert.ok(request.init.body.includes("The rooftop farm is in Paris."));
  assert.ok(!request.url.includes("mock-vocab-key-do-not-leak"));
  assert.equal(request.init.headers["x-goog-api-key"], "mock-vocab-key-do-not-leak");
});

test("findExactWordOccurrences accepts hyphen/space variants and possessive idioms only", () => {
  assert.equal(findExactWordOccurrences("A hierarchical order fell.", "hierarchical-order").length, 1);
  assert.equal(findExactWordOccurrences("I only pull Tom's leg.", "pull someone's leg").length, 1);
  assert.equal(findExactWordOccurrences("The party was fun.", "art").length, 0);
});
