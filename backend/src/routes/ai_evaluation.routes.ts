import { receiveAudio, evaluateSpeakingController } from "../controllers/speaking.controller.js";
import { Router } from "express";
import { evaluateWritingController, generateRoadmapController } from "../controllers/ai_evaluation.controller.js";
import { optionalAuth, requireAuth } from "../middlewares/auth.middleware.js";

export const aiEvaluationRouter = Router();
aiEvaluationRouter.post("/speaking", requireAuth, receiveAudio, evaluateSpeakingController);
aiEvaluationRouter.use(optionalAuth);
aiEvaluationRouter.post("/writing", evaluateWritingController);
aiEvaluationRouter.post("/roadmap", generateRoadmapController);

