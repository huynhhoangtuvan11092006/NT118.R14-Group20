import { z } from "zod";

export const MIN_PASSAGE_WORDS = 3;
export const MAX_PASSAGE_WORDS = 8;

/** Dữ liệu app Android gửi lên: các từ người học chọn, kèm câu ví dụ có sẵn trong flashcard. */
export const vocabularyPassageInputSchema = z.object({
  words: z.array(z.object({
    word: z.string().trim().min(1).max(80),
    meaningVi: z.string().trim().min(1).max(300),
    example: z.string().trim().min(1).max(600),
  })).min(MIN_PASSAGE_WORDS).max(MAX_PASSAGE_WORDS),
  targetBand: z.number().min(4).max(9).optional(),
}).superRefine((value, ctx) => {
  const unique = new Set(value.words.map((item) => item.word.toLowerCase()));
  if (unique.size !== value.words.length) {
    ctx.addIssue({ code: "custom", path: ["words"], message: "Words must be unique" });
  }
});
export type VocabularyPassageInput = z.infer<typeof vocabularyPassageInputSchema>;

/** Dữ liệu AI phải trả về. `form` là dạng từ xuất hiện thật trong đoạn văn (vd: deteriorated). */
export const vocabularyPassageOutputSchema = z.object({
  title: z.string().trim().min(2).max(150),
  passage: z.string().trim().min(80).max(4000),
  translationVi: z.string().trim().min(40).max(5000),
  usedWords: z.array(z.object({
    word: z.string().trim().min(1).max(80),
    form: z.string().trim().min(1).max(120),
  })).max(20),
});
export type VocabularyPassageOutput = z.infer<typeof vocabularyPassageOutputSchema>;
