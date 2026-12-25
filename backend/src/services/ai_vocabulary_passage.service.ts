import { env } from "../config/env.js";
import { HttpError } from "../lib/http-error.js";
import {
  buildVocabularyPassagePrompt,
  VOCABULARY_PASSAGE_SYSTEM_PROMPT,
  vocabularyPassageJsonSchema,
} from "../prompts/vocabulary_passage_prompt.js";
import {
  vocabularyPassageOutputSchema,
  type VocabularyPassageInput,
  type VocabularyPassageOutput,
} from "../validators/vocabulary_passage.validator.js";

const GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models";
const MODELS = ["gemini-3.5-flash-lite", "gemini-3.5-flash"];
const ATTEMPT_TIMEOUT_MS = 20_000;

export interface PassageResult {
  title: string;
  passage: string;
  translationVi: string;
  usedWords: { word: string; form: string }[];
  missingWords: string[];
  model: string;
}

interface Options {
  fetchImpl?: typeof fetch;
  apiKey?: string;
}

/** Lấy phần chữ AI trả về, hỗ trợ cả định dạng Gemini và OpenAI/9Router. */
function extractText(body: unknown): string {
  const data = body as {
    candidates?: { content?: { parts?: { text?: string }[] } }[];
    choices?: { message?: { content?: string } }[];
  } | null;
  const gemini = data?.candidates?.[0]?.content?.parts?.map((part) => part.text ?? "").join("");
  return gemini || data?.choices?.[0]?.message?.content || "";
}

/** AI đôi khi bọc JSON trong ```json ... ```, nên chỉ lấy từ dấu { đầu tới dấu } cuối. */
function parseOutput(text: string): VocabularyPassageOutput | undefined {
  try {
    const json: unknown = JSON.parse(text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1));
    const parsed = vocabularyPassageOutputSchema.safeParse(json);
    return parsed.success ? parsed.data : undefined;
  } catch {
    return undefined;
  }
}

function tokens(text: string): string[] {
  return text.toLowerCase().match(/[a-z]+/g) ?? [];
}

/** "deteriorated" là một dạng của "deteriorate" vì cùng phần đầu từ. */
function isFormOf(word: string, form: string): boolean {
  const formTokens = tokens(form);
  return tokens(word)
    .filter((token) => token.length >= 3)
    .some((token) => {
      const stem = token.slice(0, Math.max(3, token.length - 2));
      return formTokens.some((item) => item.startsWith(stem));
    });
}

/** Tạo mẫu tìm kiếm; coi dấu gạch nối và khoảng trắng như nhau ("bio-indicator" = "bio indicator"). */
function formPattern(form: string): string {
  return form
    .split(/[\s-]+/)
    .map((part) => part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"))
    .join("[\\s-]+");
}

/** Không tin AI hoàn toàn: từng từ phải thật sự có trong đoạn văn mới được tính là đã dùng. */
export function verifyUsedWords(input: VocabularyPassageInput, output: VocabularyPassageOutput) {
  const usedWords: { word: string; form: string }[] = [];
  const missingWords: string[] = [];

  for (const { word } of input.words) {
    const claimed = output.usedWords.find((item) => item.word.toLowerCase() === word.toLowerCase())?.form;
    const candidates = claimed && isFormOf(word, claimed) ? [claimed, word] : [word];
    const found = candidates
      .map((form) => new RegExp(`(?<![A-Za-z])${formPattern(form)}(?![A-Za-z])`, "i").exec(output.passage)?.[0])
      .find(Boolean);
    if (found) usedWords.push({ word, form: found });
    else missingWords.push(word);
  }
  return { usedWords, missingWords };
}

/**
 * Luồng xử lý: gọi AI -> kiểm tra JSON -> kiểm tra đủ từ.
 * Nếu lỗi hoặc thiếu từ thì thử model tiếp theo. Hết lượt mà vẫn thiếu từ thì
 * trả về bản thiếu ít từ nhất kèm danh sách `missingWords` để app báo cho người học.
 */
export async function generateVocabularyPassage(
  input: VocabularyPassageInput,
  options: Options = {},
): Promise<PassageResult> {
  // Ưu tiên giống ai_writing.service: router riêng (nếu có) rồi mới tới Gemini trực tiếp.
  const isLocalProxy = /localhost|127\.0\.0\.1/.test(env.AI_BASE_URL ?? "");
  const useRouter = !!env.AI_BASE_URL && (!isLocalProxy || !env.GEMINI_API_KEY);
  const apiKey = options.apiKey ?? (useRouter ? env.AI_API_KEY : env.GEMINI_API_KEY ?? env.AI_API_KEY);
  if (!apiKey || apiKey.startsWith("CHANGE_ME")) {
    throw new HttpError(503, "AI_NOT_CONFIGURED", "AI API key is not configured on the backend");
  }

  const fetchImpl = options.fetchImpl ?? fetch;
  const prompt = buildVocabularyPassagePrompt(input);
  let best: PassageResult | undefined;
  let lastError = new HttpError(502, "AI_UNAVAILABLE", "Could not reach the AI service");

  for (const model of MODELS) {
    const routerBase = (env.AI_BASE_URL ?? "").replace(/\/+$/, "");
    const url = useRouter
      ? (routerBase.endsWith("/chat/completions") ? routerBase : `${routerBase}/chat/completions`)
      : `${GEMINI_API_BASE}/${model}:generateContent`;
    const headers: Record<string, string> = {
      "content-type": "application/json",
      ...(useRouter ? { authorization: `Bearer ${apiKey}` } : { "x-goog-api-key": apiKey }),
    };
    const body = useRouter
      ? {
          model,
          messages: [
            { role: "system", content: VOCABULARY_PASSAGE_SYSTEM_PROMPT },
            { role: "user", content: prompt },
          ],
          response_format: { type: "json_object" },
          temperature: 0.7,
        }
      : {
          systemInstruction: { parts: [{ text: VOCABULARY_PASSAGE_SYSTEM_PROMPT }] },
          contents: [{ role: "user", parts: [{ text: prompt }] }],
          generationConfig: {
            temperature: 0.7,
            maxOutputTokens: 2500,
            responseMimeType: "application/json",
            responseSchema: vocabularyPassageJsonSchema,
          },
        };

    let text: string;
    try {
      const response = await fetchImpl(url, {
        method: "POST",
        headers,
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(ATTEMPT_TIMEOUT_MS),
      });
      if (!response.ok) {
        console.warn(`[vocab-passage] HTTP ${response.status} model=${model}`);
        lastError = response.status === 429
          ? new HttpError(429, "AI_RATE_LIMITED", "AI quota or rate limit exceeded")
          : response.status === 401 || response.status === 403
            ? new HttpError(503, "AI_NOT_CONFIGURED", "AI API key is invalid or lacks access")
            : new HttpError(502, "AI_UPSTREAM_ERROR", `AI service returned HTTP ${response.status}`);
        continue;
      }
      text = extractText(await response.json());
    } catch (error: unknown) {
      const timedOut = error instanceof Error && ["TimeoutError", "AbortError"].includes(error.name);
      console.warn(`[vocab-passage] ${timedOut ? "timeout" : "network error"} model=${model}`);
      lastError = timedOut
        ? new HttpError(504, "AI_TIMEOUT", "AI service did not respond in time")
        : new HttpError(502, "AI_UNAVAILABLE", "Could not reach the AI service");
      continue;
    }

    const output = parseOutput(text);
    if (!output) {
      console.warn(`[vocab-passage] invalid JSON model=${model}`);
      lastError = new HttpError(502, "AI_INVALID_RESPONSE", "AI returned an invalid passage");
      continue;
    }

    const { title, passage, translationVi } = output;
    const result: PassageResult = { title, passage, translationVi, ...verifyUsedWords(input, output), model };
    if (result.missingWords.length === 0) return result;
    if (!best || result.missingWords.length < best.missingWords.length) best = result;
  }

  if (best && best.usedWords.length > 0) return best;
  if (best) throw new HttpError(502, "AI_INVALID_RESPONSE", "AI passage did not use the requested words");
  throw lastError;
}
