import { spawn } from "node:child_process";
import { access, copyFile, writeFile } from "node:fs/promises";
import { constants } from "node:fs";
import path from "node:path";
import { even, evenOffset, fitVideoBox, type EditorSettings } from "./editor-settings";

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

type ProbeStream = {
  codec_type?: string;
  width?: number;
  height?: number;
  tags?: { rotate?: string };
  side_data_list?: Array<{ rotation?: number | string }>;
};

function streamRotation(stream: ProbeStream | undefined): number {
  if (!stream) return 0;
  const side = stream.side_data_list?.find((item) => item.rotation != null);
  if (side?.rotation != null && Number.isFinite(Number(side.rotation))) {
    return Number(side.rotation);
  }
  const tagged = Number(stream.tags?.rotate ?? 0);
  return Number.isFinite(tagged) ? tagged : 0;
}

function displaySize(width: number | null, height: number | null, rotation: number) {
  if (!width || !height) return { width, height };
  const turn = ((Math.round(rotation) % 360) + 360) % 360;
  if (turn === 90 || turn === 270) return { width: height, height: width };
  return { width, height };
}

export async function probeMedia(filePath: string): Promise<ProbeInfo> {
  const bin = await ffprobePath();
  const { stdout } = await runCommand(bin, [
    "-v",
    "error",
    "-show_streams",
    "-show_format",
    "-of",
    "json",
    filePath,
  ]);
  const parsed = JSON.parse(stdout) as {
    format?: { duration?: string };
    streams?: ProbeStream[];
  };
  const video = parsed.streams?.find((s) => s.codec_type === "video");
  const codedWidth = video?.width ?? null;
  const codedHeight = video?.height ?? null;
  const size = displaySize(codedWidth, codedHeight, streamRotation(video));
  return {
    duration: Number(parsed.format?.duration ?? 0),
    width: size.width,
    height: size.height,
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

function escapeFilterPath(filePath: string) {
  return filePath.replace(/\\/g, "\\\\").replace(/:/g, "\\:").replace(/'/g, "\\'");
}

export async function cutClip(input: {
  inputPath: string;
  outputPath: string;
  start: number;
  end: number;
  subtitlePath?: string | null;
  settings: EditorSettings;
  sourceWidth: number;
  sourceHeight: number;
  overlayPath?: string | null;
  overlayKind?: string | null;
}): Promise<void> {
  const bin = await ffmpegPath();
  const duration = Math.max(0.1, input.end - input.start);
  const srcW = Math.max(2, input.sourceWidth || 1280);
  const srcH = Math.max(2, input.sourceHeight || 720);
  const cropW = even(srcW * input.settings.cropW);
  const cropH = even(srcH * input.settings.cropH);
  const cropX = Math.min(evenOffset(srcW * input.settings.cropX), Math.max(0, srcW - cropW));
  const cropY = Math.min(evenOffset(srcH * input.settings.cropY), Math.max(0, srcH - cropH));
  const canvasW = even(input.settings.canvasWidth || srcW);
  const canvasH = even(input.settings.canvasHeight || srcH);
  const fitted =
    input.settings.videoW > 0 && input.settings.videoH > 0
      ? {
          videoX: input.settings.videoX,
          videoY: input.settings.videoY,
          videoW: input.settings.videoW,
          videoH: input.settings.videoH,
        }
      : fitVideoBox(cropW, cropH, canvasW, canvasH);
  const videoW = even(canvasW * fitted.videoW);
  const videoH = even(canvasH * fitted.videoH);
  const videoX = Math.round(canvasW * fitted.videoX);
  const videoY = Math.round(canvasH * fitted.videoY);
  const bg = input.settings.background.replace("#", "0x");
  const fontsDir = path.join(process.cwd(), "public", "fonts");

  const args = ["-y", "-ss", input.start.toFixed(3), "-t", duration.toFixed(3), "-i", input.inputPath];
  if (input.overlayPath) {
    if (input.overlayKind === "video") args.push("-stream_loop", "-1");
    else args.push("-loop", "1");
    args.push("-i", input.overlayPath);
  }

  const filters: string[] = [];
  filters.push(`color=c=${bg}:s=${canvasW}x${canvasH}:d=${duration.toFixed(3)}[canvas]`);
  filters.push(
    `[0:v]crop=${cropW}:${cropH}:${cropX}:${cropY},scale=${videoW}:${videoH},setsar=1[scaled]`,
  );
  filters.push(`[canvas][scaled]overlay=${videoX}:${videoY}:eof_action=repeat:shortest=1[base]`);
  let last = "base";
  if (input.overlayPath) {
    const overlayW = even(canvasW * input.settings.overlayW);
    const overlayX = Math.round(canvasW * input.settings.overlayX);
    const overlayY = Math.round(canvasH * input.settings.overlayY);
    filters.push(`[1:v]scale=${overlayW}:-2[ov]`);
    filters.push(`[base][ov]overlay=${overlayX}:${overlayY}:eof_action=repeat[laid]`);
    last = "laid";
  }
  if (input.subtitlePath) {
    filters.push(
      `[${last}]subtitles='${escapeFilterPath(input.subtitlePath)}':fontsdir='${escapeFilterPath(fontsDir)}'[vout]`,
    );
    last = "vout";
  }

  args.push("-filter_complex", filters.join(";"), "-map", `[${last}]`, "-map", "0:a?");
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
    "-shortest",
    input.outputPath,
  );
  const timeoutMs = Math.min(600_000, Math.max(240_000, Math.ceil(duration * 4_000)));
  await runCommand(bin, args, timeoutMs);
}

export async function concatClips(partPaths: string[], outputPath: string): Promise<void> {
  if (partPaths.length === 0) throw new Error("No hay partes para unir el clip.");
  if (partPaths.length === 1) {
    await copyFile(partPaths[0], outputPath);
    return;
  }
  const bin = await ffmpegPath();
  const listPath = `${outputPath}.concat.txt`;
  const body = partPaths.map((part) => `file '${part.replace(/'/g, "'\\''")}'`).join("\n");
  await writeFile(listPath, body, "utf8");
  await runCommand(
    bin,
    ["-y", "-f", "concat", "-safe", "0", "-i", listPath, "-c", "copy", "-movflags", "+faststart", outputPath],
    120_000,
  );
}
