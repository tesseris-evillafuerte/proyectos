import { requireIdentity } from "../../../lib/auth";
import { sql } from "../../../lib/db";
import { errorJson, json } from "../../../lib/http";
import { newId } from "../../../lib/ids";
import { ALLOWED_MIME, MAX_UPLOAD_BYTES, guessMime } from "../../../lib/limits";
import { createMediaObject } from "../../../lib/media-store";
import { listProjects, publicProject } from "../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const rows = await listProjects(identity.sub);
  return json({ projects: rows.map(publicProject) });
}

export async function POST(request: Request) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const body = (await request.json().catch(() => null)) as
    | {
        title?: string;
        fileName?: string;
        mime?: string;
        sizeBytes?: number;
        language?: string;
        generateSubtitles?: boolean;
        generateClips?: boolean;
      }
    | null;
  if (!body) return errorJson("No se pudo leer la solicitud.");
  const fileName = String(body.fileName ?? "").trim();
  const sizeBytes = Number(body.sizeBytes ?? 0);
  if (!fileName) return errorJson("Falta el nombre del archivo.");
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) return errorJson("El archivo está vacío.");
  if (sizeBytes > MAX_UPLOAD_BYTES) {
    return errorJson("El video supera el límite de 200 MB.");
  }
  const mime = ALLOWED_MIME.has(String(body.mime ?? ""))
    ? String(body.mime)
    : guessMime(fileName, String(body.mime ?? "video/mp4"));
  if (![...ALLOWED_MIME].some((allowed) => mime === allowed || mime.startsWith("video/"))) {
    return errorJson("Sube un video MP4, WebM, MOV o MKV.");
  }
  const id = newId();
  const title = String(body.title ?? "").trim() || fileName.replace(/\.[^.]+$/, "") || "Video sin título";
  const language = String(body.language ?? "es").slice(0, 8) || "es";
  const generateSubtitles = body.generateSubtitles !== false;
  const generateClips = body.generateClips !== false;
  const objectId = await createMediaObject({
    owner: identity.sub,
    projectId: id,
    kind: "source",
    mime,
  });
  await sql(
    `insert into projects
      (id, owner, title, status, source_name, mime, size_bytes, language, source_object_id,
       generate_subtitles, generate_clips, auto_job_status)
     values ($1, $2, $3, 'uploading', $4, $5, $6, $7, $8, $9, $10, $11)`,
    [
      id,
      identity.sub,
      title.slice(0, 160),
      fileName.slice(0, 240),
      mime,
      sizeBytes,
      language,
      objectId,
      generateSubtitles,
      generateClips,
      generateSubtitles || generateClips ? "pending" : "idle",
    ],
  );
  return json({ id, objectId, chunkBytes: 1024 * 1024 });
}
