import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { requireIdentity } from "../../../../../lib/auth";
import { planClips, phrasesFromCues } from "../../../../../lib/clip-plan";
import { sql } from "../../../../../lib/db";
import { extractAudio } from "../../../../../lib/ffmpeg";
import { errorJson, json } from "../../../../../lib/http";
import { newId } from "../../../../../lib/ids";
import { readMediaObject } from "../../../../../lib/media-store";
import { getOwnedProject, listClips, listCues, publicClip, publicCue, publicProject } from "../../../../../lib/projects";
import { speechSegments } from "../../../../../lib/speech-windows";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 60;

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
  if (!project.generate_clips) return errorJson("Este video no pidió generar clips.");
  if (project.generate_subtitles && project.transcript_status === "running") {
    return errorJson("Primero termina de generar los subtítulos.");
  }

  const existing = await listClips(id, identity.sub);
  if (existing.length > 0) {
    return json({
      project: publicProject(project),
      clips: existing.map(publicClip),
      cues: (await listCues(id)).map(publicCue),
      note: project.auto_job_note,
    });
  }
  const claimed = await sql<{ id: string }>(
    `update projects
     set auto_job_status = 'clips', updated_at = now()
     where id = $1 and owner = $2 and auto_job_status = 'pending'
     returning id`,
    [id, identity.sub],
  );
  if (!claimed[0]) {
    for (let attempt = 0; attempt < 20; attempt += 1) {
      const again = await listClips(id, identity.sub);
      if (again.length > 0) {
        const fresh = await getOwnedProject(id, identity.sub);
        return json({
          project: publicProject(fresh!),
          clips: again.map(publicClip),
          note: fresh?.auto_job_note ?? null,
        });
      }
      await new Promise((resolve) => setTimeout(resolve, 250));
    }
    const fresh = await getOwnedProject(id, identity.sub);
    return json({
      project: publicProject(fresh!),
      clips: [],
      note: fresh?.auto_job_note ?? null,
    });
  }

  const duration = Number(project.duration_sec ?? 0);
  let phrases = phrasesFromCues(
    (await listCues(id)).map((cue) => ({
      start: Number(cue.start_sec),
      end: Number(cue.end_sec),
      text: cue.text,
    })),
  );

  if (phrases.length === 0) {
    const dir = await mkdtemp(path.join(tmpdir(), "ve-auto-"));
    try {
      const videoPath = path.join(dir, "source.bin");
      const audioPath = path.join(dir, "audio.wav");
      await writeFile(videoPath, await readMediaObject(project.source_object_id, identity.sub));
      await extractAudio(videoPath, audioPath);
      const wav = await readFile(audioPath);
      phrases = speechSegments(wav);
    } finally {
      await rm(dir, { recursive: true, force: true }).catch(() => undefined);
    }
  }

  const planned = planClips(phrases, duration || phrases.at(-1)?.end || 0);
  const burn = Boolean(project.generate_subtitles && phrases.length > 0 && (await listCues(id)).length > 0);
  for (const [index, clip] of planned.clips.entries()) {
    await sql(
      `insert into clips (id, project_id, owner, title, start_sec, end_sec, burn_subtitles, status, updated_at)
       values ($1, $2, $3, $4, $5, $6, $7, 'running', now())`,
      [
        newId(),
        id,
        identity.sub,
        `Clip ${index + 1} · ${clip.start.toFixed(2)}–${clip.end.toFixed(2)}`,
        clip.start,
        clip.end,
        burn,
      ],
    );
  }
  await sql(
    `update projects
     set auto_job_status = 'clips', auto_job_note = $1, updated_at = now()
     where id = $2 and owner = $3`,
    [planned.note || null, id, identity.sub],
  );
  const fresh = await getOwnedProject(id, identity.sub);
  const clips = await listClips(id, identity.sub);
  return json({
    project: publicProject(fresh!),
    clips: clips.map(publicClip),
    note: planned.note,
  });
}
