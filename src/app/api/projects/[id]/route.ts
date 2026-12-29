import { requireIdentity } from "../../../../lib/auth";
import { sql } from "../../../../lib/db";
import { errorJson, json } from "../../../../lib/http";
import { parseEditorSettings } from "../../../../lib/editor-settings";
import { deleteClipExportParts, recoverRunningClips } from "../../../../lib/export-clip";
import { MAX_CUE_CHARS, MAX_CUES } from "../../../../lib/limits";
import { sortCues } from "../../../../lib/subtitles";
import { newId } from "../../../../lib/ids";
import { deleteMediaObject } from "../../../../lib/media-store";
import {
  getOwnedProject,
  listClips,
  listCues,
  publicClip,
  publicCue,
  publicProject,
  touchProject,
} from "../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

export async function GET(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  await recoverRunningClips(id, identity.sub);
  const [cues, clips] = await Promise.all([listCues(id), listClips(id, identity.sub)]);
  return json({
    project: publicProject(project),
    cues: cues.map(publicCue),
    clips: clips.map(publicClip),
  });
}

export async function PATCH(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  const body = (await request.json().catch(() => null)) as
    | {
        title?: string;
        language?: string;
        cues?: Array<{ id?: string; start: number; end: number; text: string }>;
        editorSettings?: unknown;
        transcriptEngine?: string;
      }
    | null;
  if (!body) return errorJson("No se pudo leer la solicitud.");

  if (typeof body.title === "string") {
    const title = body.title.trim().slice(0, 160);
    if (!title) return errorJson("El título no puede quedar vacío.");
    await sql("update projects set title = $1, updated_at = now() where id = $2 and owner = $3", [
      title,
      id,
      identity.sub,
    ]);
  }
  if (typeof body.language === "string") {
    await sql("update projects set language = $1, updated_at = now() where id = $2 and owner = $3", [
      body.language.trim().slice(0, 8) || "es",
      id,
      identity.sub,
    ]);
  }
  if (body.editorSettings !== undefined) {
    const settings = parseEditorSettings(body.editorSettings);
    await sql("update projects set editor_settings = $1, updated_at = now() where id = $2 and owner = $3", [
      JSON.stringify(settings),
      id,
      identity.sub,
    ]);
  }
  if (typeof body.transcriptEngine === "string" && body.transcriptEngine.trim()) {
    await sql(
      "update projects set transcript_engine = $1, transcript_status = 'ready', transcript_error = null, updated_at = now() where id = $2 and owner = $3",
      [body.transcriptEngine.trim().slice(0, 80), id, identity.sub],
    );
  }
  if (Array.isArray(body.cues)) {
    if (body.cues.length > MAX_CUES) return errorJson("Hay demasiados subtítulos.");
    const cleaned = [];
    for (const cue of body.cues) {
      const start = Math.round(Number(cue.start) * 100) / 100;
      const end = Math.round(Number(cue.end) * 100) / 100;
      const text = String(cue.text ?? "").trim().slice(0, MAX_CUE_CHARS);
      if (!text) continue;
      if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) {
        return errorJson("Revisa los tiempos de los subtítulos.");
      }
      cleaned.push({ start, end, text });
    }
    const ordered = sortCues(cleaned);
    await sql("delete from cues where project_id = $1", [id]);
    for (const [index, cue] of ordered.entries()) {
      await sql(
        "insert into cues (id, project_id, start_sec, end_sec, text, sort_order) values ($1, $2, $3, $4, $5, $6)",
        [newId(), id, cue.start, cue.end, cue.text, index],
      );
    }
    await sql(
      "update projects set transcript_status = $1, transcript_error = null, updated_at = now() where id = $2",
      [cleaned.length > 0 ? "ready" : "idle", id],
    );
  } else {
    await touchProject(id);
  }
  const [fresh, cues, clips] = await Promise.all([
    getOwnedProject(id, identity.sub),
    listCues(id),
    listClips(id, identity.sub),
  ]);
  return json({
    project: publicProject(fresh!),
    cues: cues.map(publicCue),
    clips: clips.map(publicClip),
  });
}

export async function DELETE(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  const clips = await listClips(id, identity.sub);
  if (project.source_object_id) await deleteMediaObject(project.source_object_id, identity.sub);
  if (project.overlay_object_id) await deleteMediaObject(project.overlay_object_id, identity.sub);
  for (const clip of clips) {
    if (clip.object_id) await deleteMediaObject(clip.object_id, identity.sub);
    await deleteClipExportParts(clip.id, identity.sub);
  }
  await sql("delete from projects where id = $1 and owner = $2", [id, identity.sub]);
  return json({ ok: true });
}
