import { z } from "zod";

const VALID_CEFR_LEVELS = new Set(["A1", "A2", "B1", "B2", "C1", "C2"]);

function normalizeCsvField(value: string | string[] | undefined): string {
  if (!value) return "";
  const items = Array.isArray(value)
    ? value
    : value.split(/[,\n;]/u);
  const cleaned = items
    .map((item) => item.trim())
    .filter(Boolean);
  return Array.from(new Set(cleaned)).join(", ").slice(0, 500);
}

function normalizeBand(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined || value === "") return null;
  const numeric = typeof value === "number" ? value : Number(String(value).trim());
  if (!Number.isFinite(numeric) || numeric < 4.0 || numeric > 9.0) {
    return null;
  }
  return Math.round(numeric * 2) / 2;
}

function normalizeCefr(value: string | undefined): string {
  if (!value) return "";
  const upper = value.trim().toUpperCase();
  return VALID_CEFR_LEVELS.has(upper) ? upper : "";
}

function normalizePartOfSpeech(value: string | undefined): string {
  if (!value) return "";
  const lower = value.trim().toLowerCase();
  switch (lower) {
    case "n":
    case "noun":
      return "noun";
    case "v":
    case "verb":
      return "verb";
    case "adj":
    case "adjective":
    case "a":
      return "adj";
    case "adv":
    case "adverb":
      return "adv";
    case "prep":
    case "preposition":
      return "prep";
    case "conj":
    case "conjunction":
      return "conj";
    case "idiom":
    case "phrase":
      return lower;
    default:
      return lower.slice(0, 40);
  }
}

export const vocabLookupInputSchema = z.object({
  word: z
    .string()
    .trim()
    .min(1, "Word is required")
    .max(80, "Word must be at most 80 characters")
    .refine((value) => /[a-zA-Z]/.test(value), {
      message: "Word must contain English letters",
    }),
  contextSentence: z.string().trim().max(1000).optional().default(""),
  readingTitle: z.string().trim().max(200).optional().default(""),
});

export type VocabLookupInput = z.infer<typeof vocabLookupInputSchema>;

const csvStringSchema = z
  .union([z.string(), z.array(z.string())])
  .optional()
  .default("")
  .transform((val) => normalizeCsvField(val));

export const aiVocabLookupOutputSchema = z.object({
  word: z.string().trim().min(1).max(100),
  phonetic: z.string().trim().max(120).optional().default(""),
  partOfSpeech: z
    .string()
    .trim()
    .max(40)
    .optional()
    .default("")
    .transform((val) => normalizePartOfSpeech(val)),
  cefrLevel: z
    .string()
    .trim()
    .max(20)
    .optional()
    .default("")
    .transform((val) => normalizeCefr(val)),
  band: z
    .union([z.number(), z.string(), z.null()])
    .optional()
    .transform((val) => normalizeBand(val)),
  meaningVi: z.string().trim().min(1).max(500),
  englishDefinition: z.string().trim().max(800).optional().default(""),
  example: z.string().trim().max(1000).optional().default(""),
  exampleVi: z.string().trim().max(1000).optional().default(""),
  collocations: csvStringSchema,
  synonyms: csvStringSchema,
  antonyms: csvStringSchema,
});

export type AiVocabLookupOutput = z.infer<typeof aiVocabLookupOutputSchema>;

export const storyWordInputSchema = z.object({
  savedWordId: z.string().trim().max(120).optional().default(""),
  word: z
    .string()
    .trim()
    .min(1, "Target word cannot be empty")
    .max(80, "Target word must be at most 80 characters")
    .refine((value) => /[a-zA-Z]/.test(value), {
      message: "Each target word must contain English letters",
    }),
  partOfSpeech: z.string().trim().max(40).optional().default(""),
  meaningVi: z.string().trim().max(500).optional().default(""),
  example: z.string().trim().max(1000).optional().default(""),
});

export type StoryWordInput = z.infer<typeof storyWordInputSchema>;

export const STORY_LENGTH_VALUES = ["SHORT", "MEDIUM", "LONG"] as const;
export type StoryLength = (typeof STORY_LENGTH_VALUES)[number];

export const vocabStoryInputSchema = z
  .object({
    targetWords: z
      .array(storyWordInputSchema)
      .min(1, "Select at least 1 target word")
      .max(12, "Maximum 12 target words per story"),
    targetBand: z.string().trim().min(1).max(30).default("6.5 - 7.5"),
    length: z.enum(STORY_LENGTH_VALUES).default("MEDIUM"),
    topic: z.string().trim().max(100).optional().default("General"),
  })
  .superRefine((value, ctx) => {
    const seen = new Set<string>();
    for (const item of value.targetWords) {
      const normalized = item.word.trim().toLowerCase().replace(/\s+/g, " ");
      if (normalized) seen.add(normalized);
    }
    if (seen.size === 0) {
      ctx.addIssue({
        code: "custom",
        path: ["targetWords"],
        message: "At least one valid target word is required",
      });
    }
  });

export type VocabStoryInput = z.infer<typeof vocabStoryInputSchema>;

export const aiStoryTargetWordItemSchema = z.object({
  word: z.string().trim().min(1).max(100),
  partOfSpeech: z
    .string()
    .trim()
    .max(40)
    .optional()
    .default("")
    .transform((val) => normalizePartOfSpeech(val)),
  ipa: z.string().trim().max(120).optional().default(""),
  cefrLevel: z
    .string()
    .trim()
    .max(20)
    .optional()
    .default("")
    .transform((val) => normalizeCefr(val)),
  band: z
    .union([z.number(), z.string(), z.null()])
    .optional()
    .transform((val) => normalizeBand(val)),
  meaningVi: z.string().trim().max(500).optional().default(""),
  englishDefinition: z.string().trim().max(800).optional().default(""),
  exampleInStory: z.string().trim().max(1000).optional().default(""),
  exampleInStoryVi: z.string().trim().max(1000).optional().default(""),
});

export const aiStoryOutputSchema = z.object({
  title: z.string().trim().min(2).max(200),
  content: z.string().trim().min(40).max(8000),
  translationVi: z.string().trim().max(12000).optional().default(""),
  targetWords: z.array(aiStoryTargetWordItemSchema).max(24).optional().default([]),
});

export type AiStoryOutput = z.infer<typeof aiStoryOutputSchema>;
