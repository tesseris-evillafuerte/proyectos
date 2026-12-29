import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { after } from "next/server";
import { sql } from "./db";
import { fontById, parseEditorSettings } from "./editor-settings";
import { cutClip, probeMedia } from "./ffmpeg";
import { readMediaObject, replaceMediaBytes } from "./media-store";
import { getOwnedProject, listCues } from "./projects";
import { cuesForRange, toAss } from "./subtitles";

const STALE_MS = 15 * 60 * 1000;
const jobs = globalThis as unknown as { clipExportJobs?: Set<string> };

function activeJobs() {
  jobs.clipExportJobs ??= new Set();
  return jobs.clipExportJobs;
}

function exportErrorMessage(error: unknown) {
  const raw = error instanceof Error ? error.message : "No pude exportar el clip.";
  return raw
    .split("\n")
    .map((line) => line.trim())
    .filter(Boolean)
    .slice(-3)
    .join(" ")
    .slice(0, 280);
}

async function touchClip(clipId: string) {
  await sql("update clips set updated_at = now() where id = $1 and status = 'running'", [clipId]).catch(
    () => undefined,
  );
}

export async function runClipExport(clipId: string, owner: string) {
  const rows = await sql<{
    id: string;
    project_id: string;
    start_sec: number;
    end_sec: number;
    burn_subtitles: boolean;
    status: string;
  }>("select id, project_id, start_sec, end_sec, burn_subtitles, status from clips where id = $1 and owner = $2", [
    clipId,
    owner,
  ]);
  const clip = rows[0];
  if (!clip || clip.status !== "running") return;

  const project = await getOwnedProject(clip.project_id, owner);
  if (!project?.source_object_id) {
    await sql("update clips set status = 'error', error = $1, updated_at = now() where id = $2", [
      "No encontré el video de este proyecto.",
      clipId,
    ]);
    return;
  }

  const dir = await mkdtemp(path.join(tmpdir(), "ve-clip-"));
  const heartbeat = setInterval(() => {
    void touchClip(clipId);
  }, 15_000);
  try {
    await touchClip(clipId);
    const inputPath = path.join(dir, "source.bin");
    const outputPath = path.join(dir, "clip.mp4");
    const assPath = path.join(dir, "clip.ass");
    const overlayPath = path.join(dir, "overlay.bin");
    const source = await readMediaObject(project.source_object_id, owner);
    await writeFile(inputPath, source);
    const settings = parseEditorSettings(project.editor_settings);
    const probe = await probeMedia(inputPath);
    const sourceWidth = probe.width || Number(project.width ?? 0) || 1280;
    const sourceHeight = probe.height || Number(project.height ?? 0) || 720;
    let overlayFile: string | null = null;
    if (project.overlay_object_id) {
      const overlay = await readMediaObject(project.overlay_object_id, owner);
      await writeFile(overlayPath, overlay);
      overlayFile = overlayPath;
    }
    const start = Number(clip.start_sec);
    const end = Number(clip.end_sec);
    let subtitlePath: string | null = null;
    if (clip.burn_subtitles) {
      const cues = await listCues(project.id);
      const ranged = cuesForRange(
        cues.map((c) => ({ start: Number(c.start_sec), end: Number(c.end_sec), text: c.text })),
        start,
        end,
      );
      if (ranged.length > 0) {
        const canvasWidth = settings.canvasWidth || sourceWidth;
        const canvasHeight = settings.canvasHeight || sourceHeight;
        const font = fontById(settings.subtitleFont);
        await writeFile(
          assPath,
          toAss(
            ranged,
            {
              canvasWidth,
              canvasHeight,
              fontName: font.family,
              fontSize: settings.subtitleSize,
              x: settings.subtitleX,
              y: settings.subtitleY,
              w: settings.subtitleW,
              h: settings.subtitleH,
            },
            start,
          ),
          "utf8",
        );
        subtitlePath = assPath;
      }
    }
    await cutClip({
      inputPath,
      outputPath,
      start,
      end,
      subtitlePath,
      settings,
      sourceWidth,
      sourceHeight,
      overlayPath: overlayFile,
      overlayKind: project.overlay_kind,
    });
    const output = await readFile(outputPath);
    const objectId = await replaceMediaBytes({
      owner,
      projectId: project.id,
      kind: "clip",
      mime: "video/mp4",
      bytes: output,
    });
    await sql(
      `update clips set status = 'ready', mime = 'video/mp4', size_bytes = $1, object_id = $2, error = null, updated_at = now()
       where id = $3 and owner = $4 and status = 'running'`,
      [output.length, objectId, clipId, owner],
    );
  } catch (error) {
    const message = exportErrorMessage(error);
    await sql("update clips set status = 'error', error = $1, updated_at = now() where id = $2 and status = 'running'", [
      message.slice(0, 500),
      clipId,
    ]).catch(() => undefined);
  } finally {
    clearInterval(heartbeat);
    await rm(dir, { recursive: true, force: true }).catch(() => undefined);
  }
}

export function startClipExport(clipId: string, owner: string) {
  const running = activeJobs();
  if (running.has(clipId)) return;
  running.add(clipId);
  const task = () =>
    runClipExport(clipId, owner).finally(() => {
      running.delete(clipId);
    });
  try {
    after(task);
  } catch {
    void task();
  }
}

export async function recoverRunningClips(projectId: string, owner: string) {
  await sql(
    `update clips
     set status = 'error',
         error = 'La exportación se interrumpió. Vuelve a exportar el clip.',
         updated_at = now()
     where project_id = $1 and owner = $2 and status = 'running'
       and coalesce(updated_at, created_at) < now() - interval '15 minutes'`,
    [projectId, owner],
  ).catch(() => undefined);

  const running = await sql<{ id: string; updated_at: string | Date; created_at: string | Date }>(
    "select id, updated_at, created_at from clips where project_id = $1 and owner = $2 and status = 'running'",
    [projectId, owner],
  );
  const now = Date.now();
  for (const clip of running) {
    const stamp = new Date(clip.updated_at || clip.created_at).getTime();
    if (Number.isFinite(stamp) && now - stamp > STALE_MS) continue;
    startClipExport(clip.id, owner);
  }
}
