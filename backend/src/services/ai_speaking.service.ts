import { z } from "zod";
import { HttpError } from "../lib/http-error.js";
import { transcribeAndAnalyze } from "./stt_service.js";

const rubric = `Then estimate IELTS Speaking bands (1–9 in 0.5 steps) for this recording only.
Use the actual audio for fluency and coherence (pauses, pace, self-corrections, linking),
and pronunciation (intelligibility, stress and rhythm, not accent preference).
Evaluate vocabulary range, precision and collocations, and grammar range and accuracy.
Use 5 for limited control with frequent problems, 6 for generally clear but uneven control,
7 for flexible sustained use with some errors, 8–9 for precise, consistently effective use.
For each criterion write feedback in Vietnamese with specific evidence, a strength or
limitation, and a practical suggestion in Vietnamese. Use exact English excerpts and
corrected examples where applicable. Never fabricate errors. For unassessable speech
use empty strings for feedback and suggestion.`;

const criterion = z.object({
  band: z.number().min(1).max(9).multipleOf(0.5),
  feedback: z.string().trim().min(1),
  suggestion: z.string().trim().min(1),
});
const criteria = z.object({
  fluency: criterion, vocabulary: criterion, grammar: criterion, pronunciation: criterion,
});
const assessment = z.object({ assessable: z.literal(true), transcript: z.string().trim().min(1), criteria });
function objectSchema(properties: Record<string, unknown>) {
  return { type: "OBJECT", properties, required: Object.keys(properties) };
}
const string = { type: "STRING" };
const criterionSchema = objectSchema({ band: { type: "NUMBER" }, feedback: string, suggestion: string });
const schema = objectSchema({
  assessable: { type: "BOOLEAN" }, transcript: string,
  criteria: objectSchema(Object.fromEntries(Object.keys(criteria.shape).map(k => [k, criterionSchema]))),
});

export async function evaluateSpeaking(audio: Buffer) {
  const { durationSeconds, result } = await transcribeAndAnalyze(audio, rubric, schema);
  if (z.object({ assessable: z.literal(false) }).safeParse(result).success) {
    throw new HttpError(422, "NO_SPEECH", "No assessable English speech detected.");
  }
  const parsed = assessment.safeParse(result);
  if (!parsed.success) throw new HttpError(502, "INVALID_AI_RESULT", "Invalid speaking assessment.");
  const { transcript, criteria: scores } = parsed.data;
  const bands = Object.values(scores).map(item => item.band);
  const average = bands.reduce((sum, band) => sum + band, 0) / bands.length;
  return { transcript, durationSeconds, estimatedBand: Math.round(average * 2) / 2, criteria: scores };
}
