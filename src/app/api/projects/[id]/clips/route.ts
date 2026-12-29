import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { startClipExport } from "../../../../../lib/export-clip";
import { errorJson, json } from "../../../../../lib/http";
import { newId } from "../../../../../lib/ids";
import { MAX_CLIP_SEC } from "../../../../../lib/limits";
import { getOwnedProject, listClips, publicClip } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 60;

type Ctx = { params: Promise<{ id: string }> };

export async function POST(request: Request, ctx: Ctx) {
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

    const clipId = newId();
    const title =
      String(body.title ?? "").trim().slice(0, 160) ||
      `Clip ${start.toFixed(1)}–${clippedEnd.toFixed(1)}`;
    const burn = Boolean(body.burnSubtitles);
    await sql(
      `insert into clips (id, project_id, owner, title, start_sec, end_sec, burn_subtitles, status, updated_at)
       values ($1, $2, $3, $4, $5, $6, $7, 'running', now())`,
      [clipId, id, identity.sub, title, start, clippedEnd, burn],
    );
    startClipExport(clipId, identity.sub);
    const clips = await listClips(id, identity.sub);
    const clip = clips.find((c) => c.id === clipId);
    if (!clip) return errorJson("Empecé a exportar el clip, pero no pude leerlo.", 500);
    return json({ clip: publicClip(clip), clips: clips.map(publicClip) }, 202);
  } catch (error) {
    const raw = error instanceof Error ? error.message : "No pude exportar el clip.";
    return errorJson(`No pude exportar el clip. ${raw}`.slice(0, 400), 500);
  }
}
