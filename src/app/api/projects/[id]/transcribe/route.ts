import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { extractAudio } from "../../../../../lib/ffmpeg";
import { errorJson, json } from "../../../../../lib/http";
import { newId } from "../../../../../lib/ids";
import { readMediaObject } from "../../../../../lib/media-store";
import { getOwnedProject, listCues, publicCue, publicProject } from "../../../../../lib/projects";
import { transcribeAudio } from "../../../../../lib/transcribe";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 300;

type Ctx = { params: Promise<{ id: string }> };

export async function POST(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  if (project.status !== "ready" || !project.source_object_id) {
    return errorJson("Primero termina de subir el video.");
  }

  await sql(
    "update projects set transcript_status = 'running', transcript_error = null, updated_at = now() where id = $1",
    [id],
  );

  const dir = await mkdtemp(path.join(tmpdir(), "ve-stt-"));
  const videoPath = path.join(dir, "source.bin");
  const audioPath = path.join(dir, "audio.wav");
  try {
    const bytes = await readMediaObject(project.source_object_id, identity.sub);
    await writeFile(videoPath, bytes);
    await extractAudio(videoPath, audioPath);
    const result = await transcribeAudio(audioPath, project.language || "es");
    await sql("delete from cues where project_id = $1", [id]);
    for (const [index, cue] of result.cues.entries()) {
      await sql(
        "insert into cues (id, project_id, start_sec, end_sec, text, sort_order) values ($1, $2, $3, $4, $5, $6)",
        [newId(), id, cue.start, cue.end, cue.text.slice(0, 280), index],
      );
    }
    await sql(
      `update projects
       set transcript_status = 'ready', transcript_error = null, language = $1, updated_at = now()
       where id = $2`,
      [(result.language || project.language || "es").slice(0, 8), id],
    );
    const [fresh, cues] = await Promise.all([getOwnedProject(id, identity.sub), listCues(id)]);
    return json({
      project: publicProject(fresh!),
      cues: cues.map(publicCue),
      engine: result.engine,
      text: result.text,
    });
  } catch (error) {
    const message = error instanceof Error ? error.message : "No pude transcribir el video.";
    const fallback = error instanceof Error && "fallback" in error ? String((error as { fallback?: string }).fallback ?? "") : "";
    await sql(
      "update projects set transcript_status = 'error', transcript_error = $1, updated_at = now() where id = $2",
      [message.slice(0, 500), id],
    );
    if (fallback === "browser") {
      return json({ error: message, fallback: "browser" }, 503);
    }
    return errorJson(message, 500);
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}
