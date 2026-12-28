import { spawn } from "node:child_process";
import { access } from "node:fs/promises";
import { constants } from "node:fs";
import path from "node:path";

async function exists(filePath: string | null | undefined): Promise<string | null> {
  if (!filePath) return null;
  try {
    await access(filePath, constants.X_OK);
    return filePath;
  } catch {
    return null;
  }
}

export async function ffmpegPath(): Promise<string> {
  const fromEnv = await exists(process.env.FFMPEG_PATH);
  if (fromEnv) return fromEnv;
  const packed = await exists(path.join(process.cwd(), "node_modules", "ffmpeg-static", "ffmpeg"));
  if (packed) return packed;
  const system = await exists("/usr/bin/ffmpeg");
  if (system) return system;
  throw new Error("ffmpeg no está disponible en este entorno");
}

export async function ffprobePath(): Promise<string> {
  const fromEnv = await exists(process.env.FFPROBE_PATH);
  if (fromEnv) return fromEnv;
  const packed = await exists(
    path.join(process.cwd(), "node_modules", "ffprobe-static", "bin", "linux", "x64", "ffprobe"),
  );
  if (packed) return packed;
  const system = await exists("/usr/bin/ffprobe");
  if (system) return system;
  throw new Error("ffprobe no está disponible en este entorno");
}

export function runCommand(
  bin: string,
  args: string[],
  timeoutMs = 180_000,
): Promise<{ stdout: string; stderr: string }> {
  return new Promise((resolve, reject) => {
    const child = spawn(bin, args, { stdio: ["ignore", "pipe", "pipe"] });
    let stdout = "";
    let stderr = "";
    const timer = setTimeout(() => {
      child.kill("SIGKILL");
      reject(new Error("el proceso tardó demasiado"));
    }, timeoutMs);
    child.stdout.on("data", (chunk) => {
      stdout += String(chunk);
      if (stdout.length > 2_000_000) stdout = stdout.slice(-1_000_000);
    });
    child.stderr.on("data", (chunk) => {
      stderr += String(chunk);
      if (stderr.length > 2_000_000) stderr = stderr.slice(-1_000_000);
    });
    child.on("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
    child.on("close", (code) => {
      clearTimeout(timer);
      if (code === 0) resolve({ stdout, stderr });
      else reject(new Error(stderr.trim() || `el proceso terminó con código ${code}`));
    });
  });
}

export type ProbeInfo = {
  duration: number;
  width: number | null;
  height: number | null;
};

export async function probeMedia(filePath: string): Promise<ProbeInfo> {
  const bin = await ffprobePath();
  const { stdout } = await runCommand(bin, [
    "-v",
    "error",
    "-show_entries",
    "format=duration:stream=width,height,codec_type",
    "-of",
    "json",
    filePath,
  ]);
  const parsed = JSON.parse(stdout) as {
    format?: { duration?: string };
    streams?: Array<{ codec_type?: string; width?: number; height?: number }>;
  };
  const video = parsed.streams?.find((s) => s.codec_type === "video");
  return {
    duration: Number(parsed.format?.duration ?? 0),
    width: video?.width ?? null,
    height: video?.height ?? null,
  };
}

export async function extractAudio(inputPath: string, outputPath: string): Promise<void> {
  const bin = await ffmpegPath();
  await runCommand(bin, [
    "-y",
    "-i",
    inputPath,
    "-vn",
    "-ac",
    "1",
    "-ar",
    "16000",
    "-c:a",
    "pcm_s16le",
    outputPath,
  ]);
}

export async function cutClip(input: {
  inputPath: string;
  outputPath: string;
  start: number;
  end: number;
  subtitlePath?: string | null;
}): Promise<void> {
  const bin = await ffmpegPath();
  const duration = Math.max(0.1, input.end - input.start);
  const args = [
    "-y",
    "-ss",
    input.start.toFixed(3),
    "-i",
    input.inputPath,
    "-t",
    duration.toFixed(3),
  ];
  if (input.subtitlePath) {
    const escaped = input.subtitlePath.replace(/\\/g, "\\\\").replace(/:/g, "\\:").replace(/'/g, "\\'");
    args.push(
      "-vf",
      `subtitles='${escaped}':force_style='FontName=DejaVu Sans,FontSize=22,PrimaryColour=&H00FFFFFF&,OutlineColour=&H00000000&,BorderStyle=1,Outline=2,Shadow=0,Alignment=2,MarginV=28'`,
    );
  }
  args.push(
    "-c:v",
    "libx264",
    "-preset",
    "veryfast",
    "-crf",
    "23",
    "-c:a",
    "aac",
    "-b:a",
    "128k",
    "-movflags",
    "+faststart",
    "-pix_fmt",
    "yuv420p",
    input.outputPath,
  );
  await runCommand(bin, args, 240_000);
}
