import { mkdtemp, writeFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { probeMedia } from "../../../../../lib/ffmpeg";
import { errorJson, json } from "../../../../../lib/http";
import { MAX_CHUNK_BYTES, MAX_DURATION_SEC, MAX_UPLOAD_BYTES } from "../../../../../lib/limits";
import { appendMediaBytes, readMediaObject } from "../../../../../lib/media-store";
import { getOwnedProject, publicProject } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

export async function PUT(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  if (!project.source_object_id) return errorJson("Este proyecto no tiene archivo de origen.");
  if (project.status !== "uploading") return errorJson("Este video ya se subió.");

  const bytes = Buffer.from(await request.arrayBuffer());
  if (bytes.length === 0) return errorJson("El fragmento llegó vacío.");
  if (bytes.length > MAX_CHUNK_BYTES) return errorJson("El fragmento es demasiado grande.");

  const received = await appendMediaBytes(project.source_object_id, identity.sub, bytes);
  if (received > MAX_UPLOAD_BYTES) return errorJson("El video supera el límite de 200 MB.");
  await sql("update projects set updated_at = now() where id = $1", [id]);
  return json({ received, expected: Number(project.size_bytes ?? 0) });
}

export async function POST(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  if (!project.source_object_id) return errorJson("Este proyecto no tiene archivo de origen.");

  const file = await readMediaObject(project.source_object_id, identity.sub);
  if (file.length === 0) return errorJson("Todavía no llegó el video.");
  if (file.length > MAX_UPLOAD_BYTES) return errorJson("El video supera el límite de 200 MB.");

  const dir = await mkdtemp(path.join(tmpdir(), "ve-probe-"));
  const input = path.join(dir, "source.bin");
  try {
    await writeFile(input, file);
    const info = await probeMedia(input);
    if (!Number.isFinite(info.duration) || info.duration <= 0) {
      return errorJson("No pude leer la duración del video.");
    }
    if (info.duration > MAX_DURATION_SEC) {
      return errorJson("Por ahora el editor acepta videos de hasta 15 minutos.");
    }
    await sql(
      `update projects
       set status = 'ready', duration_sec = $1, width = $2, height = $3, size_bytes = $4, updated_at = now()
       where id = $5 and owner = $6`,
      [info.duration, info.width, info.height, file.length, id, identity.sub],
    );
    const fresh = await getOwnedProject(id, identity.sub);
    return json({ project: publicProject(fresh!) });
  } catch (error) {
    const message = error instanceof Error ? error.message : "No pude leer el video.";
    await sql(
      "update projects set status = 'error', transcript_error = $1, updated_at = now() where id = $2",
      [message.slice(0, 400), id],
    );
    return errorJson("No pude leer el video. Prueba con un MP4.");
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}
