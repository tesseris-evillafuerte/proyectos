import { mkdir, mkdtemp, readFile, rm, stat, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { sql } from "./db";
import { fontById, parseEditorSettings } from "./editor-settings";
import { concatClips, cutClip, probeMedia } from "./ffmpeg";
import { newId } from "./ids";
import { deleteMediaObject, readMediaObject, replaceMediaBytes } from "./media-store";
import { getOwnedProject, listCues, type ClipRow } from "./projects";
import { cuesForRange, toAss } from "./subtitles";

const SEGMENT_SEC = 8;
const SHORT_CLIP_SEC = 12;

type ClipExportRow = ClipRow & {
  export_lock?: string | null;
  export_lock_until?: string | Date | null;
};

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

function segmentCount(start: number, end: number) {
  const duration = Math.max(0.1, end - start);
  if (duration <= SHORT_CLIP_SEC) return 1;
  return Math.max(1, Math.ceil(duration / SEGMENT_SEC));
}

function segmentRange(start: number, end: number, index: number, total: number) {
  if (total <= 1) return { start, end };
  const partStart = start + index * SEGMENT_SEC;
  const partEnd = index === total - 1 ? end : Math.min(end, partStart + SEGMENT_SEC);
  return { start: partStart, end: partEnd };
}

async function sourceFile(objectId: string, owner: string) {
  const dir = path.join(tmpdir(), "ve-src-cache");
  await mkdir(dir, { recursive: true });
  const filePath = path.join(dir, `${objectId}.bin`);
  const bytes = await readMediaObject(objectId, owner);
  try {
    const info = await stat(filePath);
    if (info.size === bytes.length) return filePath;
  } catch {
    // Cache miss: write the source again.
  }
  await writeFile(filePath, bytes);
  return filePath;
}

async function releaseLock(clipId: string, token: string) {
  await sql(
    "update clips set export_lock = null, export_lock_until = null, updated_at = now() where id = $1 and export_lock = $2",
    [clipId, token],
  ).catch(() => undefined);
}

async function claimClip(clipId: string, owner: string, token: string) {
  const rows = await sql<ClipExportRow>(
    `update clips
     set export_lock = $1,
         export_lock_until = now() + interval '55 seconds',
         updated_at = now()
     where id = $2 and owner = $3 and status = 'running'
       and (export_lock_until is null or export_lock_until < now())
     returning *`,
    [token, clipId, owner],
  );
  return rows[0] ?? null;
}

async function writeAss(input: {
  projectId: string;
  assPath: string;
  start: number;
  end: number;
  settings: ReturnType<typeof parseEditorSettings>;
  sourceWidth: number;
  sourceHeight: number;
}) {
  const cues = await listCues(input.projectId);
  const ranged = cuesForRange(
    cues.map((c) => ({ start: Number(c.start_sec), end: Number(c.end_sec), text: c.text })),
    input.start,
    input.end,
  );
  if (ranged.length === 0) return null;
  const canvasWidth = input.settings.canvasWidth || input.sourceWidth;
  const canvasHeight = input.settings.canvasHeight || input.sourceHeight;
  const font = fontById(input.settings.subtitleFont);
  await writeFile(
    input.assPath,
    toAss(
      ranged,
      {
        canvasWidth,
        canvasHeight,
        fontName: font.family,
        fontSize: input.settings.subtitleSize,
        bold: input.settings.subtitleBold,
        color: input.settings.subtitleColor,
        x: input.settings.subtitleX,
        y: input.settings.subtitleY,
        w: input.settings.subtitleW,
        h: input.settings.subtitleH,
      },
      input.start,
    ),
    "utf8",
  );
  return input.assPath;
}

async function encodeRange(input: {
  clip: ClipExportRow;
  owner: string;
  dir: string;
  start: number;
  end: number;
  outputPath: string;
}) {
  const project = await getOwnedProject(input.clip.project_id, input.owner);
  if (!project?.source_object_id) throw new Error("No encontré el video de este proyecto.");
  const inputPath = await sourceFile(project.source_object_id, input.owner);
  const settings = parseEditorSettings(project.editor_settings);
  const probe = await probeMedia(inputPath);
  const sourceWidth = probe.width || Number(project.width ?? 0) || 1280;
  const sourceHeight = probe.height || Number(project.height ?? 0) || 720;
  let overlayPath: string | null = null;
  if (project.overlay_object_id) {
    overlayPath = path.join(input.dir, "overlay.bin");
    const overlay = await readMediaObject(project.overlay_object_id, input.owner);
    await writeFile(overlayPath, overlay);
  }
  const subtitlePath = input.clip.burn_subtitles
    ? await writeAss({
        projectId: project.id,
        assPath: path.join(input.dir, "clip.ass"),
        start: input.start,
        end: input.end,
        settings,
        sourceWidth,
        sourceHeight,
      })
    : null;
  await cutClip({
    inputPath,
    outputPath: input.outputPath,
    start: input.start,
    end: input.end,
    subtitlePath,
    settings,
    sourceWidth,
    sourceHeight,
    overlayPath,
    overlayKind: project.overlay_kind,
  });
}

async function finishClip(clip: ClipExportRow, owner: string, output: Buffer) {
  const objectId = await replaceMediaBytes({
    owner,
    projectId: clip.project_id,
    kind: "clip",
    mime: "video/mp4",
    bytes: output,
  });
  await sql(
    `update clips
     set status = 'ready', mime = 'video/mp4', size_bytes = $1, object_id = $2, error = null,
         export_lock = null, export_lock_until = null, updated_at = now()
     where id = $3 and owner = $4 and status = 'running'`,
    [output.length, objectId, clip.id, owner],
  );
  const parts = await sql<{ object_id: string }>("select object_id from clip_export_parts where clip_id = $1", [clip.id]);
  await sql("delete from clip_export_parts where clip_id = $1", [clip.id]);
  for (const part of parts) {
    await deleteMediaObject(part.object_id, owner).catch(() => undefined);
  }
}

export async function advanceClipExport(clipId: string, owner: string) {
  const existing = await sql<ClipExportRow>("select * from clips where id = $1 and owner = $2", [clipId, owner]);
  const current = existing[0];
  if (!current) return { busy: false, clip: null };
  if (current.status !== "running") return { busy: false, clip: current };

  const token = newId();
  const clip = await claimClip(clipId, owner, token);
  if (!clip) return { busy: true, clip: current };

  const dir = await mkdtemp(path.join(tmpdir(), "ve-clip-"));
  const heartbeat = setInterval(() => {
    void sql(
      `update clips
       set export_lock_until = now() + interval '55 seconds', updated_at = now()
       where id = $1 and export_lock = $2 and status = 'running'`,
      [clipId, token],
    ).catch(() => undefined);
  }, 10_000);

  try {
    const start = Number(clip.start_sec);
    const end = Number(clip.end_sec);
    const total = segmentCount(start, end);
    if (Number(clip.export_parts_total) !== total) {
      await sql("update clips set export_parts_total = $1, updated_at = now() where id = $2", [total, clipId]);
    }

    if (total === 1) {
      const outputPath = path.join(dir, "clip.mp4");
      await encodeRange({ clip, owner, dir, start, end, outputPath });
      await finishClip(clip, owner, await readFile(outputPath));
    } else {
      const parts = await sql<{ idx: number }>(
        "select idx from clip_export_parts where clip_id = $1 order by idx asc",
        [clipId],
      );
      const done = new Set(parts.map((part) => Number(part.idx)));
      let next = 0;
      while (done.has(next) && next < total) next += 1;

      if (next < total) {
        const range = segmentRange(start, end, next, total);
        const outputPath = path.join(dir, `part-${next}.mp4`);
        await encodeRange({ clip, owner, dir, start: range.start, end: range.end, outputPath });
        const objectId = await replaceMediaBytes({
          owner,
          projectId: clip.project_id,
          kind: "clip-part",
          mime: "video/mp4",
          bytes: await readFile(outputPath),
        });
        await sql(
          `insert into clip_export_parts (clip_id, idx, object_id, start_sec, end_sec)
           values ($1, $2, $3, $4, $5)
           on conflict (clip_id, idx) do nothing`,
          [clipId, next, objectId, range.start, range.end],
        );
        await sql(
          "update clips set export_parts_done = $1, export_parts_total = $2, updated_at = now() where id = $3",
          [next + 1, total, clipId],
        );
      } else {
        const stored = await sql<{ idx: number; object_id: string }>(
          "select idx, object_id from clip_export_parts where clip_id = $1 order by idx asc",
          [clipId],
        );
        const partPaths: string[] = [];
        for (const part of stored) {
          const partPath = path.join(dir, `part-${part.idx}.mp4`);
          await writeFile(partPath, await readMediaObject(part.object_id, owner));
          partPaths.push(partPath);
        }
        const outputPath = path.join(dir, "clip.mp4");
        await concatClips(partPaths, outputPath);
        await finishClip(clip, owner, await readFile(outputPath));
      }
    }
  } catch (error) {
    const message = exportErrorMessage(error);
    await sql(
      `update clips
       set status = 'error', error = $1, export_lock = null, export_lock_until = null, updated_at = now()
       where id = $2 and status = 'running'`,
      [message.slice(0, 500) || "No pude exportar el clip.", clipId],
    ).catch(() => undefined);
  } finally {
    clearInterval(heartbeat);
    await releaseLock(clipId, token);
    await rm(dir, { recursive: true, force: true }).catch(() => undefined);
  }

  const fresh = await sql<ClipExportRow>("select * from clips where id = $1 and owner = $2", [clipId, owner]);
  return { busy: false, clip: fresh[0] ?? null };
}

export async function recoverRunningClips(projectId: string, owner: string) {
  await sql(
    `update clips
     set export_lock = null, export_lock_until = null
     where project_id = $1 and owner = $2 and status = 'running'
       and export_lock_until is not null and export_lock_until < now()`,
    [projectId, owner],
  ).catch(() => undefined);

  await sql(
    `update clips
     set status = 'error',
         error = 'La exportación se interrumpió. Vuelve a exportar el clip.',
         export_lock = null,
         export_lock_until = null,
         updated_at = now()
     where project_id = $1 and owner = $2 and status = 'running'
       and coalesce(updated_at, created_at) < now() - interval '15 minutes'`,
    [projectId, owner],
  ).catch(() => undefined);
}

export async function deleteClipExportParts(clipId: string, owner: string) {
  const parts = await sql<{ object_id: string }>("select object_id from clip_export_parts where clip_id = $1", [clipId]);
  await sql("delete from clip_export_parts where clip_id = $1", [clipId]).catch(() => undefined);
  for (const part of parts) {
    await deleteMediaObject(part.object_id, owner).catch(() => undefined);
  }
}

