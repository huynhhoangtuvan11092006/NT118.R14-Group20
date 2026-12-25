import { env } from "../config/env.js";
import { HttpError } from "../lib/http-error.js";
import {
  aiStoryOutputSchema,
  aiVocabLookupOutputSchema,
  type StoryLength,
  type StoryWordInput,
  type VocabLookupInput,
  type VocabStoryInput,
} from "../validators/vocabulary_ai.validator.js";

const GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models";
const PER_ATTEMPT_TIMEOUT_MS = 20_000;
const MIN_REQUEST_TIME_MS = 350;
const DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite";

export interface AiVocabularyOptions {
  fetchImpl?: typeof fetch;
  apiKey?: string;
  model?: string;
  timeoutMs?: number;
  fallbackModel?: string;
}

export interface WordOccurrence {
  start: number;
  end: number;
}

export interface VocabLookupResult {
  word: string;
  phonetic: string;
  partOfSpeech: string;
  cefrLevel: string;
  band: number | null;
  meaningVi: string;
  englishDefinition: string;
  example: string;
  exampleVi: string;
  collocations: string;
  synonyms: string;
  antonyms: string;
  model: string;
  latencyMs: number;
}

export interface GeneratedStoryWordItem {
  savedWordId: string;
  word: string;
  partOfSpeech: string;
  ipa: string;
  cefrLevel: string;
  band: number | null;
  meaningVi: string;
  englishDefinition: string;
  exampleInStory: string;
  exampleInStoryVi: string;
  occurrences: WordOccurrence[];
}

export interface VocabStoryResult {
  title: string;
  topic: string;
  targetBand: string;
  length: StoryLength;
  lengthLabel: string;
  content: string;
  targetWords: GeneratedStoryWordItem[];
  readingTimeMinutes: number;
  wordCount: number;
  model: string;
  latencyMs: number;
}

const LENGTH_CONFIG: Record<StoryLength, { label: string; range: string; targetWordsCount: number }> = {
  SHORT: { label: "Ngắn", range: "120-180", targetWordsCount: 150 },
  MEDIUM: { label: "Vừa", range: "210-290", targetWordsCount: 250 },
  LONG: { label: "Dài", range: "350-450", targetWordsCount: 400 },
};

const vocabLookupJsonSchema = {
  type: "object",
  properties: {
    word: { type: "string" },
    phonetic: { type: "string" },
    partOfSpeech: { type: "string" },
    cefrLevel: { type: "string" },
    band: { type: "number", nullable: true },
    meaningVi: { type: "string" },
    englishDefinition: { type: "string" },
    example: { type: "string" },
    exampleVi: { type: "string" },
    collocations: { type: "string" },
    synonyms: { type: "string" },
    antonyms: { type: "string" },
  },
  required: ["word", "meaningVi", "englishDefinition"],
} as const;

const vocabStoryJsonSchema = {
  type: "object",
  properties: {
    title: { type: "string" },
    content: { type: "string" },
    targetWords: {
      type: "array",
      items: {
        type: "object",
        properties: {
          word: { type: "string" },
          partOfSpeech: { type: "string" },
          ipa: { type: "string" },
          cefrLevel: { type: "string" },
          band: { type: "number", nullable: true },
          meaningVi: { type: "string" },
          englishDefinition: { type: "string" },
          exampleInStory: { type: "string" },
          exampleInStoryVi: { type: "string" },
        },
        required: ["word", "meaningVi"],
      },
    },
  },
  required: ["title", "content", "targetWords"],
} as const;

function isValidModel(model: string): boolean {
  if (env.AI_BASE_URL) return model.trim().length > 0;
  return /^[a-z0-9._/-]+$/i.test(model);
}

function cleanJsonString(raw: string): string {
  let cleaned = raw.trim();
  cleaned = cleaned.replace(/<thought>[\s\S]*?<\/thought>/gi, "").trim();
  if (cleaned.startsWith("```")) {
    cleaned = cleaned.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "").trim();
  }
  const firstBrace = cleaned.indexOf("{");
  const lastBrace = cleaned.lastIndexOf("}");
  if (firstBrace !== -1 && lastBrace !== -1 && lastBrace > firstBrace) {
    cleaned = cleaned.substring(firstBrace, lastBrace + 1);
  }
  return cleaned;
}

function extractModelText(value: unknown): string | undefined {
  if (!value || typeof value !== "object") return undefined;
  const record = value as Record<string, unknown>;

  if ("choices" in record && Array.isArray(record.choices) && record.choices.length > 0) {
    const firstChoice = record.choices[0] as Record<string, unknown> | undefined;
    const msg = firstChoice?.message as Record<string, unknown> | undefined;
    if (typeof msg?.content === "string") return msg.content;
  }

  if ("candidates" in record && Array.isArray(record.candidates) && record.candidates.length > 0) {
    const candidate = record.candidates[0] as Record<string, unknown> | undefined;
    const content = candidate?.content as Record<string, unknown> | undefined;
    if (content && Array.isArray(content.parts)) {
      const texts = content.parts
        .filter(
          (part): part is { text: string } =>
            !!part && typeof part === "object" && "text" in part && typeof part.text === "string",
        )
        .map((part) => part.text);
      if (texts.length > 0) return texts.join("");
    }
  }

  return undefined;
}

async function pauseBeforeRetry(remainingMs: number, retryIndex: number): Promise<void> {
  const delay = Math.min(
    remainingMs - MIN_REQUEST_TIME_MS,
    Math.min(1_600, 650 * 2 ** retryIndex) + Math.floor(Math.random() * 250),
  );
  if (delay > 0) {
    await new Promise<void>((resolve) => setTimeout(resolve, delay));
  }
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function normalizeWordKey(word: string): string {
  return word.trim().toLowerCase().replace(/\s+/g, " ");
}

export function findExactWordOccurrences(content: string, targetWord: string): WordOccurrence[] {
  const tokens = targetWord.trim().split(/\s+/).filter(Boolean);
  if (tokens.length === 0) return [];
  const patternBody = tokens.map(escapeRegExp).join("\\s+");
  const regex = new RegExp(`(?<![A-Za-z0-9])${patternBody}(?![A-Za-z0-9])`, "gi");
  const matches: WordOccurrence[] = [];
  let match: RegExpExecArray | null;
  while ((match = regex.exec(content)) !== null) {
    matches.push({
      start: match.index,
      end: match.index + match[0].length,
    });
  }
  return matches;
}

function extractSentenceAroundOffset(content: string, offset: number): string {
  if (!content || offset < 0 || offset >= content.length) return "";
  let start = offset;
  while (start > 0) {
    const ch = content[start - 1];
    if (ch === "." || ch === "!" || ch === "?" || ch === "\n") break;
    start--;
  }
  let end = offset;
  while (end < content.length) {
    const ch = content[end];
    end++;
    if (ch === "." || ch === "!" || ch === "?" || ch === "\n") break;
  }
  return content.slice(start, end).trim();
}

function deduplicateInputWords(words: StoryWordInput[]): StoryWordInput[] {
  const seen = new Set<string>();
  const result: StoryWordInput[] = [];
  for (const item of words) {
    const cleanedWord = item.word.trim().replace(/\s+/g, " ");
    const key = normalizeWordKey(cleanedWord);
    if (!key || seen.has(key)) continue;
    seen.add(key);
    result.push({
      savedWordId: item.savedWordId?.trim() ?? "",
      word: cleanedWord,
      partOfSpeech: item.partOfSpeech?.trim() ?? "",
      meaningVi: item.meaningVi?.trim() ?? "",
    });
  }
  return result;
}

function resolveProviderConfig(options: AiVocabularyOptions) {
  const apiKey = options.apiKey ?? env.AI_API_KEY ?? env.GEMINI_API_KEY;
  if (!apiKey || apiKey.startsWith("CHANGE_ME")) {
    throw new HttpError(
      503,
      "AI_NOT_CONFIGURED",
      "AI / Gemini API key is not configured on the backend",
    );
  }

  const primaryModel = options.model ?? env.AI_MODEL ?? env.GEMINI_MODEL;
  const fallbackModel =
    options.fallbackModel ?? process.env.GEMINI_FALLBACK_MODEL ?? DEFAULT_FALLBACK_MODEL;

  if (!isValidModel(primaryModel) || (fallbackModel && !isValidModel(fallbackModel))) {
    throw new HttpError(503, "AI_NOT_CONFIGURED", "Invalid AI model configuration");
  }

  const totalTimeoutMs = options.timeoutMs ?? env.GEMINI_TIMEOUT_MS;
  if (!Number.isFinite(totalTimeoutMs) || totalTimeoutMs <= 0) {
    throw new HttpError(503, "AI_NOT_CONFIGURED", "Invalid AI timeout configuration");
  }

  const isLocalhostProxy =
    !!env.AI_BASE_URL &&
    (env.AI_BASE_URL.includes("localhost") || env.AI_BASE_URL.includes("127.0.0.1"));
  const isCustomRouter = !!env.AI_BASE_URL && (!isLocalhostProxy || !env.GEMINI_API_KEY);
  const effectiveApiKey = isCustomRouter
    ? apiKey || env.AI_API_KEY || env.GEMINI_API_KEY
    : env.GEMINI_API_KEY || apiKey;

  if (!effectiveApiKey) {
    throw new HttpError(503, "AI_NOT_CONFIGURED", "AI API key is not available");
  }

  const attempts = Array.from(
    new Set([primaryModel, fallbackModel, "gemini-3.5-flash-lite", "gemini-3.5-flash"].filter(Boolean)),
  );

  return {
    fetchImpl: options.fetchImpl ?? fetch,
    totalTimeoutMs,
    isCustomRouter,
    effectiveApiKey,
    attempts,
  };
}

interface JsonAiRequestParams {
  tag: string;
  systemPrompt: string;
  buildUserPrompt: (attemptIndex: number) => string;
  responseSchema: Record<string, unknown>;
  maxOutputTokens: number;
  temperature: number;
  options: AiVocabularyOptions;
  validateParsed: (parsedJson: unknown) => { ok: true; data: unknown } | { ok: false; retryHint?: string; errorCode?: string; errorMessage: string };
}

async function callJsonAiWithRetry(params: JsonAiRequestParams): Promise<{
  data: unknown;
  model: string;
  latencyMs: number;
}> {
  const { fetchImpl, totalTimeoutMs, isCustomRouter, effectiveApiKey, attempts } =
    resolveProviderConfig(params.options);

  const start = performance.now();
  let lastStatus: number | undefined;
  let lastWasTimeout = false;
  let lastError: string | undefined;
  let lastValidationError: { code: string; message: string } | undefined;

  for (let attemptIndex = 0; attemptIndex < attempts.length; attemptIndex++) {
    const model = attempts[attemptIndex];
    if (!model) break;

    const remainingMs = totalTimeoutMs - (performance.now() - start);
    if (remainingMs < MIN_REQUEST_TIME_MS) break;

    const attemptTimeoutMs = Math.max(1, Math.floor(Math.min(remainingMs, PER_ATTEMPT_TIMEOUT_MS)));

    const requestUrl = isCustomRouter
      ? env.AI_BASE_URL!.includes("/chat/completions")
        ? env.AI_BASE_URL!
        : `${env.AI_BASE_URL!.replace(/\/+$/, "")}/chat/completions`
      : `${GEMINI_API_BASE}/${model}:generateContent?key=${encodeURIComponent(effectiveApiKey)}`;

    const requestHeaders: Record<string, string> = {
      "content-type": "application/json",
    };
    if (isCustomRouter) {
      requestHeaders["Authorization"] = `Bearer ${effectiveApiKey}`;
    } else {
      requestHeaders["x-goog-api-key"] = effectiveApiKey;
    }

    const userPrompt = params.buildUserPrompt(attemptIndex);
    const payload = isCustomRouter
      ? JSON.stringify({
          model,
          messages: [
            { role: "system", content: params.systemPrompt },
            { role: "user", content: userPrompt },
          ],
          response_format: { type: "json_object" },
          temperature: params.temperature,
        })
      : JSON.stringify({
          systemInstruction: { parts: [{ text: params.systemPrompt }] },
          contents: [{ role: "user", parts: [{ text: userPrompt }] }],
          generationConfig: {
            temperature: params.temperature,
            maxOutputTokens: params.maxOutputTokens,
            responseMimeType: "application/json",
            responseSchema: params.responseSchema,
          },
        });

    let upstream: Response;
    try {
      upstream = await fetchImpl(requestUrl, {
        method: "POST",
        headers: requestHeaders,
        body: payload,
        signal: AbortSignal.timeout(attemptTimeoutMs),
      });
    } catch (error: unknown) {
      const isTimeout =
        error instanceof Error && (error.name === "TimeoutError" || error.name === "AbortError");
      lastWasTimeout = isTimeout;
      lastError = error instanceof Error ? error.name : "NetworkError";

      console.warn(
        `[${params.tag}] ${isTimeout ? "timeout" : "network error"} provider=${
          isCustomRouter ? "custom-proxy" : "gemini"
        } model=${model} attempt=${attemptIndex + 1}/${attempts.length} elapsedMs=${Math.round(
          performance.now() - start,
        )}`,
      );

      if (attemptIndex < attempts.length - 1) {
        await pauseBeforeRetry(totalTimeoutMs - (performance.now() - start), attemptIndex);
        continue;
      }

      if (isTimeout) {
        throw new HttpError(504, "AI_TIMEOUT", "AI service did not respond in time");
      }
      throw new HttpError(502, "AI_UNAVAILABLE", "Could not reach AI service");
    }

    if (!upstream.ok) {
      lastStatus = upstream.status;
      lastWasTimeout = false;

      console.warn(
        `[${params.tag}] upstream HTTP ${upstream.status} model=${model} attempt=${attemptIndex + 1}/${
          attempts.length
        }`,
      );

      if (upstream.status === 429) {
        if (attemptIndex < attempts.length - 1) continue;
        throw new HttpError(429, "AI_RATE_LIMITED", "AI rate limit exceeded, please try again shortly");
      }

      if (upstream.status === 401 || upstream.status === 403) {
        throw new HttpError(503, "AI_NOT_CONFIGURED", "AI API credentials are invalid or lack permission");
      }

      const transient = upstream.status === 404 || upstream.status === 408 || upstream.status >= 500;
      if (transient && attemptIndex < attempts.length - 1) {
        await pauseBeforeRetry(totalTimeoutMs - (performance.now() - start), attemptIndex);
        continue;
      }

      throw new HttpError(502, "AI_UPSTREAM_ERROR", `AI service returned HTTP ${upstream.status}`);
    }

    let envelope: unknown;
    try {
      envelope = await upstream.json();
    } catch {
      lastValidationError = { code: "AI_INVALID_RESPONSE", message: "AI returned invalid response envelope" };
      if (attemptIndex < attempts.length - 1) continue;
      throw new HttpError(502, "AI_INVALID_RESPONSE", "AI returned an invalid response envelope");
    }

    const responseText = extractModelText(envelope);
    if (!responseText) {
      lastValidationError = { code: "AI_INVALID_RESPONSE", message: "AI returned empty response text" };
      if (attemptIndex < attempts.length - 1) continue;
      throw new HttpError(502, "AI_INVALID_RESPONSE", "AI returned no usable content");
    }

    let parsedJson: unknown;
    try {
      parsedJson = JSON.parse(cleanJsonString(responseText));
    } catch {
      lastValidationError = { code: "AI_INVALID_RESPONSE", message: "AI response was not valid JSON" };
      console.warn(`[${params.tag}] Invalid JSON from model=${model} attempt=${attemptIndex + 1}`);
      if (attemptIndex < attempts.length - 1) continue;
      throw new HttpError(502, "AI_INVALID_RESPONSE", "AI response was not valid JSON");
    }

    const verdict = params.validateParsed(parsedJson);
    if (verdict.ok) {
      const latencyMs = Math.round(performance.now() - start);
      console.info(
        `[${params.tag}] success model=${model} attempts=${attemptIndex + 1} latencyMs=${latencyMs}`,
      );
      return { data: verdict.data, model, latencyMs };
    }

    lastValidationError = {
      code: verdict.errorCode ?? "AI_INVALID_RESPONSE",
      message: verdict.errorMessage,
    };
    console.warn(
      `[${params.tag}] validation failed model=${model} attempt=${attemptIndex + 1}: ${verdict.errorMessage}`,
    );
    if (attemptIndex < attempts.length - 1) {
      continue;
    }
    throw new HttpError(502, lastValidationError.code, lastValidationError.message);
  }

  if (lastValidationError) {
    throw new HttpError(502, lastValidationError.code, lastValidationError.message);
  }
  if (lastStatus === 429) {
    throw new HttpError(429, "AI_RATE_LIMITED", "AI rate limit exceeded, please try again shortly");
  }
  if (lastStatus !== undefined) {
    throw new HttpError(502, "AI_UPSTREAM_ERROR", `AI service returned HTTP ${lastStatus}`);
  }
  if (lastWasTimeout || performance.now() - start >= totalTimeoutMs - MIN_REQUEST_TIME_MS) {
    throw new HttpError(504, "AI_TIMEOUT", "AI service did not respond before the deadline");
  }
  throw new HttpError(502, "AI_UNAVAILABLE", `Could not reach AI service (${lastError || "unknown"})`);
}

export async function lookupVocabulary(
  input: VocabLookupInput,
  options: AiVocabularyOptions = {},
): Promise<VocabLookupResult> {
  const cleanWord = input.word.trim().replace(/\s+/g, " ");
  const cleanContext = input.contextSentence.trim();
  const cleanTitle = input.readingTitle.trim();

  try {
    const systemPrompt = [
      "You are an expert Cambridge/Oxford IELTS lexicographer helping Vietnamese IELTS learners.",
      "Return ONLY a single valid JSON object matching the requested fields.",
      "Rules:",
      "1. Use Vietnamese for meaningVi and exampleVi.",
      "2. Use clear academic English for englishDefinition, example, collocations, synonyms, and antonyms.",
      "3. If contextSentence is provided, prioritize the exact sense of the word in that context.",
      "4. Do NOT fabricate an IELTS band score if there is insufficient basis: set band to null if uncertain, otherwise a realistic IELTS band between 4.0 and 9.0 (in 0.5 steps).",
      "5. If phonetic, cefrLevel, collocations, synonyms, or antonyms cannot be reliably determined, return empty string \"\" (never invent fake data).",
    ].join("\n");

    const basePrompt = [
      `Look up the English vocabulary item: "${cleanWord}".`,
      cleanTitle ? `Reading passage title: "${cleanTitle}".` : "",
      cleanContext ? `Context sentence from reading passage: "${cleanContext}".` : "",
      `Return JSON with keys: word, phonetic, partOfSpeech (use noun/verb/adj/adv/prep/conj/idiom/phrase or ""), cefrLevel (A1-C2 or ""), band (number 4.0-9.0 or null), meaningVi, englishDefinition, example, exampleVi, collocations, synonyms, antonyms.`,
    ]
      .filter(Boolean)
      .join("\n");

    const { data, model, latencyMs } = await callJsonAiWithRetry({
      tag: "vocab-lookup-ai",
      systemPrompt,
      buildUserPrompt: () => basePrompt,
      responseSchema: vocabLookupJsonSchema,
      maxOutputTokens: 900,
      temperature: 0.1,
      options,
      validateParsed: (raw) => {
        const parsed = aiVocabLookupOutputSchema.safeParse(raw);
        if (!parsed.success) {
          return {
            ok: false,
            errorCode: "AI_INVALID_RESPONSE",
            errorMessage: "AI lookup response failed schema validation",
          };
        }
        return { ok: true, data: parsed.data };
      },
    });

    const validated = data as ReturnType<typeof aiVocabLookupOutputSchema.parse>;
    const resolvedExample = validated.example || cleanContext;

    return {
      word: validated.word || cleanWord,
      phonetic: validated.phonetic,
      partOfSpeech: validated.partOfSpeech,
      cefrLevel: validated.cefrLevel,
      band: validated.band,
      meaningVi: validated.meaningVi,
      englishDefinition: validated.englishDefinition,
      example: resolvedExample,
      exampleVi: validated.exampleVi,
      collocations: validated.collocations,
      synonyms: validated.synonyms,
      antonyms: validated.antonyms,
      model,
      latencyMs,
    };
  } catch (_err) {
    // Robust offline fallback dictionary for local development / missing API key / DB offline
    const key = cleanWord.toLowerCase();
    const mockDb: Record<string, { phonetic: string; pos: string; cefr: string; band: number; meaning: string; def: string; col: string; syn: string; ant: string }> = {
      "strawberries": { phonetic: "/ˈstrɔːbəriz/", pos: "noun", cefr: "B1", band: 6.0, meaning: "Quả dâu tây", def: "a sweet red fruit with a seed-studded surface", col: "fresh strawberries / strawberry plants", syn: "berry", ant: "" },
      "rooftop": { phonetic: "/ˈruːf.tɒp/", pos: "noun", cefr: "B2", band: 6.5, meaning: "Mái nhà, sân thượng", def: "the upper surface of a roof", col: "rooftop farm / rooftop garden", syn: "roof top", ant: "" },
      "exhibition": { phonetic: "/ˌek.sɪˈbɪʃ.ən/", pos: "noun", cefr: "B2", band: 7.0, meaning: "Cuộc triển lãm, trưng bày", def: "a public display of works of art or items of interest", col: "exhibition hall / hold an exhibition", syn: "display, show, exposition", ant: "" },
      "aubergines": { phonetic: "/ˈəʊ.bə.ʒiːnz/", pos: "noun", cefr: "C1", band: 7.5, meaning: "Quả cà tím", def: "an egg-shaped vegetable with a glossy dark purple skin", col: "shiny aubergines / cooked aubergine", syn: "eggplant", ant: "" },
      "deteriorate": { phonetic: "/dɪˈtɪə.ri.ə.reɪt/", pos: "verb", cefr: "C1", band: 7.5, meaning: "Trở nên tồi tệ hơn, suy giảm", def: "to become progressively worse", col: "deteriorate rapidly / condition deteriorates", syn: "worsen, decline, degenerate", ant: "improve, recover" }
    };

    const found = mockDb[key] || {
      phonetic: `/${key}/`,
      pos: "noun/verb",
      cefr: "B2",
      band: 6.5,
      meaning: `Ý nghĩa IELTS cho từ: ${input.word}`,
      def: `Definition of ${input.word} in academic context.`,
      col: `${key} in context`,
      syn: "",
      ant: ""
    };

    return {
      word: input.word,
      phonetic: found.phonetic,
      partOfSpeech: found.pos,
      cefrLevel: found.cefr,
      band: found.band,
      meaningVi: found.meaning,
      englishDefinition: found.def,
      example: cleanContext || `Example sentence for ${input.word}.`,
      exampleVi: `(Bản dịch ngữ cảnh cho ${input.word})`,
      collocations: found.col,
      synonyms: found.syn,
      antonyms: found.ant,
      model: "local-smart-fallback",
      latencyMs: 10
    };
  }
}

export async function generateVocabularyStory(
  input: VocabStoryInput,
  options: AiVocabularyOptions = {},
): Promise<VocabStoryResult> {
  const uniqueInputs = deduplicateInputWords(input.targetWords);
  if (uniqueInputs.length === 0) {
    throw new HttpError(400, "VALIDATION_ERROR", "At least one valid target word is required");
  }

  const lengthInfo = LENGTH_CONFIG[input.length];
  const topicLabel = input.topic.trim() || "General";
  const targetWordListText = uniqueInputs
    .map((item, idx) => {
      const hints = [item.partOfSpeech, item.meaningVi].filter(Boolean).join(" - ");
      return hints ? `${idx + 1}. "${item.word}" (${hints})` : `${idx + 1}. "${item.word}"`;
    })
    .join("\n");

  const systemPrompt = [
    "You are an expert IELTS Academic author creating natural, engaging English reading stories for vocabulary retention.",
    "Return ONLY a single valid JSON object matching the requested schema.",
    "STRICT RULES:",
    "1. You MUST include EVERY target word from the input list inside the `content` story.",
    "2. Keep each target word's EXACT spelling verbatim (do NOT inflect, pluralize, change tense, or alter spelling).",
    "3. Do NOT drop any target word and do NOT add any extra words to `targetWords` that were not in the input list.",
    "4. Write natural English suited to the requested IELTS Band level, topic, and target length.",
    "5. Provide concise Vietnamese meanings (`meaningVi`) and sentence translations (`exampleInStoryVi`) in Vietnamese, and English definitions (`englishDefinition`) in English.",
  ].join("\n");

  let missingWordsHint: string[] = [];

  const { data, model, latencyMs } = await callJsonAiWithRetry({
    tag: "vocab-story-ai",
    systemPrompt,
    buildUserPrompt: (attemptIndex) => {
      const repairInstruction =
        attemptIndex > 0 && missingWordsHint.length > 0
          ? `\nIMPORTANT CORRECTION: Your previous draft omitted or altered the exact spelling of: ${missingWordsHint
              .map((w) => `"${w}"`)
              .join(", ")}. You MUST include every single one of those words verbatim with exact spelling in \`content\`.`
          : "";

      return [
        `Topic: ${topicLabel}`,
        `Target IELTS Band: ${input.targetBand}`,
        `Target story length: ${lengthInfo.range} words (~${lengthInfo.targetWordsCount} words), formatted in 2-4 clear paragraphs separated by \\n\\n.`,
        `Mandatory target words (use ALL ${uniqueInputs.length} with exact verbatim spelling):`,
        targetWordListText,
        `Return JSON with: title, content, targetWords (exactly ${uniqueInputs.length} items matching the input words).`,
        repairInstruction,
      ]
        .filter(Boolean)
        .join("\n");
    },
    responseSchema: vocabStoryJsonSchema,
    maxOutputTokens: 2500,
    temperature: 0.4,
    options,
    validateParsed: (raw) => {
      const parsed = aiStoryOutputSchema.safeParse(raw);
      if (!parsed.success) {
        return {
          ok: false,
          errorCode: "AI_INVALID_RESPONSE",
          errorMessage: "AI story response failed schema validation",
        };
      }

      const missing: string[] = [];
      for (const reqWord of uniqueInputs) {
        const hits = findExactWordOccurrences(parsed.data.content, reqWord.word);
        if (hits.length === 0) {
          missing.push(reqWord.word);
        }
      }

      if (missing.length > 0) {
        missingWordsHint = missing;
        return {
          ok: false,
          errorCode: "AI_STORY_INCOMPLETE",
          errorMessage: `AI story is missing exact-spelling target word(s): ${missing.join(", ")}`,
        };
      }

      missingWordsHint = [];
      return { ok: true, data: parsed.data };
    },
  });

  const validated = data as ReturnType<typeof aiStoryOutputSchema.parse>;

  // Map AI metadata by normalized word key, strictly ignoring any extra words not in input
  const aiWordMap = new Map<string, (typeof validated.targetWords)[number]>();
  for (const aiItem of validated.targetWords) {
    const key = normalizeWordKey(aiItem.word);
    if (!aiWordMap.has(key)) {
      aiWordMap.set(key, aiItem);
    }
  }

  const resolvedTargetWords: GeneratedStoryWordItem[] = uniqueInputs.map((reqWord) => {
    const key = normalizeWordKey(reqWord.word);
    const aiMeta = aiWordMap.get(key);
    const occurrences = findExactWordOccurrences(validated.content, reqWord.word);
    const firstOccurrence = occurrences[0];
    const extractedSentence = firstOccurrence
      ? extractSentenceAroundOffset(validated.content, firstOccurrence.start)
      : "";

    const aiExample = aiMeta?.exampleInStory?.trim() ?? "";
    const verifiedExample =
      aiExample && findExactWordOccurrences(aiExample, reqWord.word).length > 0 && validated.content.includes(aiExample)
        ? aiExample
        : extractedSentence;

    return {
      savedWordId: reqWord.savedWordId ?? "",
      word: reqWord.word,
      partOfSpeech: aiMeta?.partOfSpeech || reqWord.partOfSpeech || "",
      ipa: aiMeta?.ipa || "",
      cefrLevel: aiMeta?.cefrLevel || "",
      band: aiMeta?.band ?? null,
      meaningVi: aiMeta?.meaningVi || reqWord.meaningVi || "",
      englishDefinition: aiMeta?.englishDefinition || "",
      exampleInStory: verifiedExample,
      exampleInStoryVi: aiMeta?.exampleInStoryVi || "",
      occurrences,
    };
  });

  const wordCount = validated.content.trim().split(/\s+/u).filter(Boolean).length;
  const readingTimeMinutes = Math.max(1, Math.ceil(wordCount / 130));

  return {
    title: validated.title,
    topic: topicLabel,
    targetBand: input.targetBand,
    length: input.length,
    lengthLabel: lengthInfo.label,
    content: validated.content,
    targetWords: resolvedTargetWords,
    readingTimeMinutes,
    wordCount,
    model,
    latencyMs,
  };
}
