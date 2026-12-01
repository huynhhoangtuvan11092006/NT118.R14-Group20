import { Router } from "express";
import {
  generateVocabularyStoryController,
  lookupVocabularyController,
} from "../controllers/ai_vocabulary.controller.js";
import { optionalAuth } from "../middlewares/auth.middleware.js";

export const aiVocabularyRouter = Router();

aiVocabularyRouter.use(optionalAuth);
aiVocabularyRouter.post("/lookup", lookupVocabularyController);
aiVocabularyRouter.post("/story", generateVocabularyStoryController);
