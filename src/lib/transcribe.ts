import { spawn } from "node:child_process";
import path from "node:path";
import { cuesFromPlainText, groupWords, type Cue, type Word } from "./subtitles";

export type TranscriptResult = {
  text: string;
  language: string;
  duration: number;
  words: Word[];
  cues: Cue[];
  engine: string;
};

function asWords(raw: unknown): Word[] {
  if (!Array.isArray(raw)) return [];
  const words: Word[] = [];
  for (const item of raw) {
    if (!item || typeof item !== "object") continue;
    const row = item as Record<string, unknown>;
    const text = String(row.text ?? row.word ?? "").trim();
    const start = Number(row.start);
    const end = Number(row.end);
    if (!text || !Number.isFinite(start) || !Number.isFinite(end)) continue;
    words.push({ text, start, end: Math.max(end, start + 0.04) });
  }
  return words;
}

function transcribeLocal(audioPath: string, language: string): Promise<TranscriptResult> {
  const script = path.join(process.cwd(), "scripts", "transcribe_local.py");
  return new Promise((resolve, reject) => {
    const child = spawn("python3", [script, audioPath, language || "es"], {
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stdout = "";
    let stderr = "";
    const timer = setTimeout(() => {
      child.kill("SIGKILL");
      reject(new Error("la transcripción local tardó demasiado"));
    }, 240_000);
    child.stdout.on("data", (chunk) => {
      stdout += String(chunk);
    });
    child.stderr.on("data", (chunk) => {
      stderr += String(chunk);
    });
    child.on("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
    child.on("close", (code) => {
      clearTimeout(timer);
      if (code !== 0) {
        reject(new Error(stderr.trim() || "la transcripción local falló"));
        return;
      }
      try {
        const data = JSON.parse(stdout) as Record<string, unknown>;
        const words = asWords(data.words);
        const text = String(data.text ?? "").trim();
        const duration = Number(data.duration ?? 0);
        resolve({
          text,
          language: String(data.language ?? language),
          duration,
          words,
          cues: words.length > 0 ? groupWords(words) : cuesFromPlainText(text, duration),
          engine: String(data.engine ?? "faster-whisper-base"),
        });
      } catch {
        reject(new Error("la transcripción local devolvió un resultado inválido"));
      }
    });
  });
}

export async function transcribeAudio(audioPath: string, language: string): Promise<TranscriptResult> {
  try {
    return await transcribeLocal(audioPath, language);
  } catch (error) {
    const detail = error instanceof Error ? error.message : "error desconocido";
    const unavailable = new Error(
      `Whisper local no está disponible en el servidor (${detail}).`,
    ) as Error & { fallback?: string };
    unavailable.fallback = "browser";
    throw unavailable;
  }
}

export function transcriptionMode(): "whisper-local" {
  return "whisper-local";
}
