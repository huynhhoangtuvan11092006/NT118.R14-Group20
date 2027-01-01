import type { RequestHandler } from "express";
import multer from "multer";
import { HttpError } from "../lib/http-error.js";
import { evaluateSpeaking } from "../services/ai_speaking.service.js";

const upload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: 40 * 1024 * 1024, files: 1, fields: 0, parts: 2 },
}).single("audio");

export const receiveAudio: RequestHandler = (req, res, next) => {
  if (!req.is("multipart/form-data")) {
    return next(new HttpError(415, "INVALID_CONTENT_TYPE", "Use multipart/form-data."));
  }
  upload(req, res, (error: unknown) => {
    if (error instanceof multer.MulterError && error.code === "LIMIT_FILE_SIZE") {
      return next(new HttpError(413, "AUDIO_TOO_LARGE", "Maximum audio size is 40 MiB."));
    }
    if (error || !req.file?.size) {
      return next(new HttpError(400, "INVALID_UPLOAD", "Send one non-empty file named audio."));
    }
    if (!/^(audio\/|application\/(octet-stream|ogg)$|video\/(mp4|3gpp|webm)$)/i.test(req.file.mimetype)) {
      return next(new HttpError(415, "UNSUPPORTED_AUDIO", "Expected an audio recording."));
    }
    next();
  });
};

export const evaluateSpeakingController: RequestHandler = async (req, res) => {
  if (!req.file) throw new HttpError(400, "MISSING_AUDIO", "Audio is required.");
  res.set("Cache-Control", "no-store").json(await evaluateSpeaking(req.file.buffer));
};
