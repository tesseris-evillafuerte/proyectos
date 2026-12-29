import { spawn, type ChildProcessWithoutNullStreams } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { sql } from "./db";
import { extractAudio } from "./ffmpeg";
import { newId } from "./ids";
import { deleteMediaObject, readMediaObject, replaceMediaBytes } from "./media-store";
import { getOwnedProject, type ProjectRow } from "./projects";
import { nextSpeechWindow, sliceWav, wavDuration } from "./speech-windows";
import { groupWords, roundTime, sortCues, type Word } from "./subtitles";

export type TranscriptResult = {
  text: string;
  language: string;
  duration: number;
  words: Word[];
  engine: string;
};

const MODEL = "small";
const STEP_TIMEOUT_MS = 55_000;

function pythonEnv(extra: Record<string, string> = {}) {
  const packages = path.join(process.cwd(), ".python-packages");
  const current = process.env.PYTHONPATH?.trim();
  return {
    ...process.env,
    ...extra,
    PYTHONPATH: current ? `${packages}${path.delimiter}${current}` : packages,
  };
}

type TranscriptProject = ProjectRow & {
  transcript_lock?: string | null;
  transcript_lock_until?: string | Date | null;
  transcript_audio_object_id?: string | null;
  transcript_words?: string | null;
};

type WorkerState = {
  child: ChildProcessWithoutNullStreams;
  ready: Promise<void>;
  queue: Promise<unknown>;
};

const runtime = globalThis as unknown as { whisperWorker?: WorkerState };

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
    words.push({ text, start: roundTime(start), end: roundTime(Math.max(end, start + 0.04)) });
  }
  return words;
}

function parseWords(raw: string | null | undefined): Word[] {
  if (!raw) return [];
  try {
    return asWords(JSON.parse(raw));
  } catch {
    return [];
  }
}

function parseResult(stdout: string, language: string): TranscriptResult {
  const data = JSON.parse(stdout) as Record<string, unknown>;
  if (data.error) throw new Error(String(data.error));
  return {
    text: String(data.text ?? "").trim(),
    language: String(data.language ?? language),
    duration: Number(data.duration ?? 0),
    words: asWords(data.words),
    engine: String(data.engine ?? `faster-whisper-${MODEL}`),
  };
}

function stopWorker() {
  const current = runtime.whisperWorker;
  runtime.whisperWorker = undefined;
  if (!current) return;
  current.child.kill("SIGKILL");
}

function startWorker(): WorkerState {
  const script = path.join(process.cwd(), "scripts", "whisper_worker.py");
  const child = spawn("python3", [script, MODEL], {
    stdio: ["pipe", "pipe", "pipe"],
    env: pythonEnv({ WHISPER_MODEL: MODEL, PYTHONUNBUFFERED: "1" }),
  });
  let stdout = "";
  const ready = new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => {
      child.kill("SIGKILL");
      reject(new Error("Whisper tardó demasiado en cargar"));
    }, 40_000);
    const onData = (chunk: Buffer | string) => {
      stdout += String(chunk);
      const lineEnd = stdout.indexOf("\n");
      if (lineEnd < 0) return;
      const line = stdout.slice(0, lineEnd);
      stdout = stdout.slice(lineEnd + 1);
      child.stdout.off("data", onData);
      clearTimeout(timer);
      try {
        const data = JSON.parse(line) as { ready?: boolean; error?: string };
        if (data.ready) resolve();
        else reject(new Error(data.error || "Whisper no pudo cargar"));
      } catch {
        reject(new Error("Whisper devolvió un inicio inválido"));
      }
    };
    child.stdout.on("data", onData);
    child.on("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
    child.on("close", () => {
      clearTimeout(timer);
      reject(new Error("Whisper se cerró al cargar"));
    });
  });
  const state: WorkerState = { child, ready, queue: Promise.resolve() };
  child.on("close", () => {
    if (runtime.whisperWorker === state) runtime.whisperWorker = undefined;
  });
  runtime.whisperWorker = state;
  return state;
}

function transcribeWithWorker(audioPath: string, language: string, vad: boolean): Promise<TranscriptResult> {
  const state = runtime.whisperWorker ?? startWorker();
  const run = state.queue.then(async () => {
    await state.ready;
    return await new Promise<TranscriptResult>((resolve, reject) => {
      let buffer = "";
      const timer = setTimeout(() => {
        cleanup();
        stopWorker();
        reject(new Error("la transcripción local tardó demasiado"));
      }, STEP_TIMEOUT_MS);
      const onData = (chunk: Buffer | string) => {
        buffer += String(chunk);
        const lineEnd = buffer.indexOf("\n");
        if (lineEnd < 0) return;
        const line = buffer.slice(0, lineEnd);
        cleanup();
        try {
          resolve(parseResult(line, language));
        } catch (error) {
          reject(error);
        }
      };
      const onClose = () => {
        cleanup();
        reject(new Error("Whisper se cerró durante la transcripción"));
      };
      const cleanup = () => {
        clearTimeout(timer);
        state.child.stdout.off("data", onData);
        state.child.off("close", onClose);
      };
      state.child.stdout.on("data", onData);
      state.child.on("close", onClose);
      state.child.stdin.write(`${JSON.stringify({ audio: audioPath, language, vad })}\n`);
    });
  });
  state.queue = run.catch(() => undefined);
  return run;
}

function transcribeOnce(audioPath: string, language: string, vad: boolean): Promise<TranscriptResult> {
  const script = path.join(process.cwd(), "scripts", "transcribe_local.py");
  return new Promise((resolve, reject) => {
    const child = spawn("python3", [script, audioPath, language || "es", MODEL, vad ? "vad" : "novad"], {
      stdio: ["ignore", "pipe", "pipe"],
      env: pythonEnv({ WHISPER_MODEL: MODEL }),
    });
    let stdout = "";
    let stderr = "";
    const timer = setTimeout(() => {
      child.kill("SIGKILL");
      reject(new Error("la transcripción local tardó demasiado"));
    }, STEP_TIMEOUT_MS);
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
        resolve(parseResult(stdout, language));
      } catch {
        reject(new Error("la transcripción local devolvió un resultado inválido"));
      }
    });
  });
}

async function transcribeLocal(audioPath: string, language: string, vad = true): Promise<TranscriptResult> {
  try {
    const first = await transcribeWithWorker(audioPath, language, vad);
    if (!vad || first.words.length > 0 || first.text) return first;
    return await transcribeWithWorker(audioPath, language, false);
  } catch {
    stopWorker();
    const first = await transcribeOnce(audioPath, language, vad);
    if (!vad || first.words.length > 0 || first.text) return first;
    return await transcribeOnce(audioPath, language, false);
  }
}

function unavailable(error: unknown) {
  const detail = error instanceof Error ? error.message : "error desconocido";
  const next = new Error(`Whisper local no está disponible en el servidor (${detail}).`) as Error & {
    fallback?: string;
  };
  next.fallback = "browser";
  return next;
}

async function releaseLock(projectId: string, token: string) {
  await sql(
    "update projects set transcript_lock = null, transcript_lock_until = null where id = $1 and transcript_lock = $2",
    [projectId, token],
  ).catch(() => undefined);
}

export async function startTranscription(projectId: string, owner: string) {
  const project = await getOwnedProject(projectId, owner);
  if (!project?.source_object_id) throw new Error("Primero termina de subir el video.");
  const dir = await mkdtemp(path.join(tmpdir(), "ve-stt-"));
  const videoPath = path.join(dir, "source.bin");
  const audioPath = path.join(dir, "audio.wav");
  try {
    const bytes = await readMediaObject(project.source_object_id, owner);
    await writeFile(videoPath, bytes);
    await extractAudio(videoPath, audioPath);
    const { readFile } = await import("node:fs/promises");
    const wav = await readFile(audioPath);
    const duration = wavDuration(wav) || Number(project.duration_sec ?? 0);
    const previous = (project as TranscriptProject).transcript_audio_object_id;
    const audioId = await replaceMediaBytes({
      owner,
      projectId,
      kind: "transcript-audio",
      mime: "audio/wav",
      bytes: wav,
      existingId: previous,
    });
    await sql(
      `update projects
       set transcript_status = 'running', transcript_error = null, transcript_engine = null,
           transcript_audio_object_id = $1, transcript_next_sec = 0, transcript_duration_sec = $2,
           transcript_words = '[]', transcript_lock = null, transcript_lock_until = null, updated_at = now()
       where id = $3 and owner = $4`,
      [audioId, duration, projectId, owner],
    );
    return { duration, nextSec: 0 };
  } finally {
    await rm(dir, { recursive: true, force: true }).catch(() => undefined);
  }
}

export async function advanceTranscription(projectId: string, owner: string) {
  const rows = await sql<TranscriptProject>("select * from projects where id = $1 and owner = $2", [projectId, owner]);
  const current = rows[0];
  if (!current) return { busy: false, project: null };
  if (current.transcript_status !== "running") return { busy: false, project: current };

  const token = newId();
  const claimed = await sql<TranscriptProject>(
    `update projects
     set transcript_lock = $1, transcript_lock_until = now() + interval '58 seconds', updated_at = now()
     where id = $2 and owner = $3 and transcript_status = 'running'
       and (transcript_lock_until is null or transcript_lock_until < now())
     returning *`,
    [token, projectId, owner],
  );
  const project = claimed[0];
  if (!project) return { busy: true, project: current };

  const dir = await mkdtemp(path.join(tmpdir(), "ve-stt-step-"));
  try {
    if (!project.transcript_audio_object_id) throw new Error("No encontré el audio para transcribir.");
    const wav = await readMediaObject(project.transcript_audio_object_id, owner);
    const duration = Number(project.transcript_duration_sec ?? wavDuration(wav) ?? 0);
    const next = Math.max(0, Number(project.transcript_next_sec ?? 0));
    if (next >= duration - 0.05) {
      await finishTranscription(project, owner, parseWords(project.transcript_words), duration);
      const fresh = await getOwnedProject(projectId, owner);
      return { busy: false, project: fresh };
    }

    const window = nextSpeechWindow(wav, next, 18, 10);
    const slicePath = path.join(dir, "slice.wav");
    await writeFile(slicePath, sliceWav(wav, window.start, window.end));
    let result = await transcribeLocal(slicePath, project.language || "es");
    const spoken = window.end - window.start;
    if (spoken >= 8 && result.words.length < 4) {
      const retry = await transcribeLocal(slicePath, project.language || "es", false);
      if (retry.words.length > result.words.length) result = retry;
    }
    const kept = parseWords(project.transcript_words);
    for (const word of result.words) {
      const start = roundTime(word.start + window.start);
      const end = roundTime(word.end + window.start);
      kept.push({ text: word.text, start, end: Math.max(end, start + 0.04) });
    }
    const advanced = roundTime(Math.min(duration, window.end));
    await sql(
      `update projects
       set transcript_words = $1, transcript_next_sec = $2, transcript_engine = $3, updated_at = now()
       where id = $4 and owner = $5`,
      [JSON.stringify(kept), advanced, result.engine, projectId, owner],
    );
    if (advanced >= duration - 0.05) {
      await finishTranscription(project, owner, kept, duration);
    }
    const fresh = await getOwnedProject(projectId, owner);
    return { busy: false, project: fresh };
  } catch (error) {
    const detail = error instanceof Error ? error.message : "error desconocido";
    if (detail.includes("tardó demasiado")) {
      stopWorker();
      throw error;
    }
    const fail = unavailable(error);
    await sql(
      `update projects
       set transcript_status = 'error', transcript_error = $1, transcript_lock = null, transcript_lock_until = null, updated_at = now()
       where id = $2 and owner = $3`,
      [fail.message.slice(0, 500), projectId, owner],
    ).catch(() => undefined);
    throw fail;
  } finally {
    await releaseLock(projectId, token);
    await rm(dir, { recursive: true, force: true }).catch(() => undefined);
  }
}

async function finishTranscription(project: TranscriptProject, owner: string, words: Word[], duration: number) {
  const cues = words.length > 0 ? sortCues(groupWords(words)) : [];
  await sql("delete from cues where project_id = $1", [project.id]);
  for (const [index, cue] of cues.entries()) {
    await sql(
      "insert into cues (id, project_id, start_sec, end_sec, text, sort_order) values ($1, $2, $3, $4, $5, $6)",
      [newId(), project.id, roundTime(cue.start), roundTime(cue.end), cue.text.slice(0, 280), index],
    );
  }
  await sql(
    `update projects
     set transcript_status = 'ready', transcript_error = null, language = $1,
         transcript_next_sec = $2, transcript_words = null, transcript_lock = null, transcript_lock_until = null,
         updated_at = now()
     where id = $3 and owner = $4`,
    [(project.language || "es").slice(0, 8), duration, project.id, owner],
  );
  if (project.transcript_audio_object_id) {
    await deleteMediaObject(project.transcript_audio_object_id, owner).catch(() => undefined);
    await sql("update projects set transcript_audio_object_id = null where id = $1", [project.id]).catch(() => undefined);
  }
}

export async function transcribeAudio(audioPath: string, language: string): Promise<TranscriptResult> {
  try {
    return await transcribeLocal(audioPath, language);
  } catch (error) {
    throw unavailable(error);
  }
}

export function transcriptionMode(): "whisper-local" {
  return "whisper-local";
}

export function transcriptionEngine() {
  return `faster-whisper-${MODEL}`;
}
