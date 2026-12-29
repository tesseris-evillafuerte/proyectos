import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { fontById, parseEditorSettings } from "../../../../../lib/editor-settings";
import { cutClip, probeMedia } from "../../../../../lib/ffmpeg";
import { errorJson, json } from "../../../../../lib/http";
import { newId } from "../../../../../lib/ids";
import { MAX_CLIP_SEC } from "../../../../../lib/limits";
import { readMediaObject, replaceMediaBytes } from "../../../../../lib/media-store";
import { getOwnedProject, listClips, listCues, publicClip } from "../../../../../lib/projects";
import { cuesForRange, toAss } from "../../../../../lib/subtitles";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 300;

type Ctx = { params: Promise<{ id: string }> };

export async function POST(request: Request, ctx: Ctx) {
  let clipId = "";
  let dir = "";
  try {
    const identity = await requireIdentity(request);
    if (identity instanceof Response) return identity;
    const { id } = await ctx.params;
    const project = await getOwnedProject(id, identity.sub);
    if (!project) return errorJson("No encontré ese proyecto.", 404);
    if (project.status !== "ready" || !project.source_object_id) {
      return errorJson("Primero termina de subir el video.");
    }
    const body = (await request.json().catch(() => null)) as
      | { start?: number; end?: number; title?: string; burnSubtitles?: boolean }
      | null;
    if (!body) return errorJson("No se pudo leer la solicitud.");
    const start = Number(body.start);
    const end = Number(body.end);
    const duration = Number(project.duration_sec ?? 0);
    if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) {
      return errorJson("Marca un inicio y un fin válidos.");
    }
    if (start < 0 || (duration > 0 && start >= duration)) {
      return errorJson("El inicio queda fuera del video.");
    }
    const clippedEnd = duration > 0 ? Math.min(end, duration) : end;
    if (clippedEnd - start > MAX_CLIP_SEC) {
      return errorJson("El clip puede durar hasta 10 minutos.");
    }
    if (clippedEnd - start < 0.2) return errorJson("El clip es demasiado corto.");

    clipId = newId();
    const title =
      String(body.title ?? "").trim().slice(0, 160) ||
      `Clip ${start.toFixed(1)}–${clippedEnd.toFixed(1)}`;
    const burn = Boolean(body.burnSubtitles);
    await sql(
      `insert into clips (id, project_id, owner, title, start_sec, end_sec, burn_subtitles, status)
       values ($1, $2, $3, $4, $5, $6, $7, 'running')`,
      [clipId, id, identity.sub, title, start, clippedEnd, burn],
    );

    dir = await mkdtemp(path.join(tmpdir(), "ve-clip-"));
    const inputPath = path.join(dir, "source.bin");
    const outputPath = path.join(dir, "clip.mp4");
    const assPath = path.join(dir, "clip.ass");
    const overlayPath = path.join(dir, "overlay.bin");
    const source = await readMediaObject(project.source_object_id, identity.sub);
    await writeFile(inputPath, source);
    const settings = parseEditorSettings(project.editor_settings);
    // Always re-probe: phone/WhatsApp files often store landscape pixels plus a
    // rotation matrix. ffmpeg autorotates on decode, so crop must use the
    // display size the editor preview already shows.
    const probe = await probeMedia(inputPath);
    const sourceWidth = probe.width || Number(project.width ?? 0) || 1280;
    const sourceHeight = probe.height || Number(project.height ?? 0) || 720;
    let overlayFile: string | null = null;
    if (project.overlay_object_id) {
      const overlay = await readMediaObject(project.overlay_object_id, identity.sub);
      await writeFile(overlayPath, overlay);
      overlayFile = overlayPath;
    }
    let subtitlePath: string | null = null;
    if (burn) {
      const cues = await listCues(id);
      const ranged = cuesForRange(
        cues.map((c) => ({ start: Number(c.start_sec), end: Number(c.end_sec), text: c.text })),
        start,
        clippedEnd,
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
      end: clippedEnd,
      subtitlePath,
      settings,
      sourceWidth,
      sourceHeight,
      overlayPath: overlayFile,
      overlayKind: project.overlay_kind,
    });
    const output = await readFile(outputPath);
    const objectId = await replaceMediaBytes({
      owner: identity.sub,
      projectId: id,
      kind: "clip",
      mime: "video/mp4",
      bytes: output,
    });
    await sql(
      `update clips set status = 'ready', mime = 'video/mp4', size_bytes = $1, object_id = $2, error = null
       where id = $3 and owner = $4`,
      [output.length, objectId, clipId, identity.sub],
    );
    const clips = await listClips(id, identity.sub);
    const clip = clips.find((c) => c.id === clipId);
    if (!clip) return errorJson("El clip se exportó, pero no pude leerlo.", 500);
    return json({ clip: publicClip(clip), clips: clips.map(publicClip) });
  } catch (error) {
    const raw = error instanceof Error ? error.message : "No pude exportar el clip.";
    const message = raw
      .split("\n")
      .map((line) => line.trim())
      .filter(Boolean)
      .slice(-3)
      .join(" ")
      .slice(0, 280);
    if (clipId) {
      await sql("update clips set status = 'error', error = $1 where id = $2", [message.slice(0, 500), clipId]).catch(
        () => undefined,
      );
    }
    return errorJson(`No pude exportar el clip. ${message || "Inténtalo de nuevo."}`.slice(0, 400), 500);
  } finally {
    if (dir) await rm(dir, { recursive: true, force: true }).catch(() => undefined);
  }
}
