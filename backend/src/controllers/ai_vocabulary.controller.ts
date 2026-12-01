import type { Request, Response } from "express";
import { generateVocabularyStory, lookupVocabulary } from "../services/ai_vocabulary.service.js";
import { vocabLookupInputSchema, vocabStoryInputSchema } from "../validators/vocabulary_ai.validator.js";

export async function lookupVocabularyController(req: Request, res: Response): Promise<void> {
  const input = vocabLookupInputSchema.parse(req.body);
  const result = await lookupVocabulary(input);
  res.status(200).json(result);
}

export async function generateVocabularyStoryController(req: Request, res: Response): Promise<void> {
  const input = vocabStoryInputSchema.parse(req.body);
  const result = await generateVocabularyStory(input);
  res.status(200).json(result);
}
