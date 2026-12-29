import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { errorJson, json } from "../../../../../lib/http";
import { ALLOWED_OVERLAY_MIME, MAX_CHUNK_BYTES, MAX_OVERLAY_BYTES } from "../../../../../lib/limits";
import { appendMediaBytes, createMediaObject, deleteMediaObject, readMediaRange } from "../../../../../lib/media-store";
import { getOwnedProject, publicProject } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

function overlayKind(mime: string): "image" | "video" | null {
  if (mime.startsWith("image/")) return "image";
  if (mime.startsWith("video/")) return "video";
  return null;
}

function guessOverlayMime(name: string, fallback: string) {
  const lower = name.toLowerCase();
  if (lower.endsWith(".png")) return "image/png";
  if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
  if (lower.endsWith(".webp")) return "image/webp";
  if (lower.endsWith(".webm")) return "video/webm";
  if (lower.endsWith(".mov")) return "video/quicktime";
  if (lower.endsWith(".mp4")) return "video/mp4";
  return fallback;
}

export async function POST(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  const body = (await request.json().catch(() => null)) as
    | { fileName?: string; mime?: string; sizeBytes?: number }
    | null;
  if (!body) return errorJson("No se pudo leer la solicitud.");
  const fileName = String(body.fileName ?? "lienzo");
  const mime = guessOverlayMime(fileName, String(body.mime ?? ""));
  const sizeBytes = Number(body.sizeBytes ?? 0);
  const kind = overlayKind(mime);
  if (!kind || !ALLOWED_OVERLAY_MIME.has(mime)) {
    return errorJson("Sube una imagen PNG, JPG o WebP, o un video MP4, WebM o MOV.");
  }
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) return errorJson("El archivo está vacío.");
  if (sizeBytes > MAX_OVERLAY_BYTES) return errorJson("El archivo del lienzo supera 20 MB.");
  if (project.overlay_object_id) await deleteMediaObject(project.overlay_object_id, identity.sub);
  const objectId = await createMediaObject({
    owner: identity.sub,
    projectId: id,
    kind: "overlay",
    mime,
  });
  await sql(
    `update projects
     set overlay_object_id = $1, overlay_kind = $2, overlay_mime = $3, overlay_name = $4, updated_at = now()
     where id = $5 and owner = $6`,
    [objectId, kind, mime, fileName.slice(0, 240), id, identity.sub],
  );
  return json({ objectId, chunkBytes: MAX_CHUNK_BYTES });
}

export async function PUT(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project?.overlay_object_id) return errorJson("Primero elige la imagen o el video del lienzo.");
  const bytes = Buffer.from(await request.arrayBuffer());
  if (bytes.length === 0) return errorJson("El fragmento llegó vacío.");
  if (bytes.length > MAX_CHUNK_BYTES) return errorJson("El fragmento es demasiado grande.");
  const received = await appendMediaBytes(project.overlay_object_id, identity.sub, bytes);
  if (received > MAX_OVERLAY_BYTES) return errorJson("El archivo del lienzo supera 20 MB.");
  return json({ received });
}

export async function DELETE(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  if (project.overlay_object_id) await deleteMediaObject(project.overlay_object_id, identity.sub);
  await sql(
    `update projects
     set overlay_object_id = null, overlay_kind = null, overlay_mime = null, overlay_name = null, updated_at = now()
     where id = $1 and owner = $2`,
    [id, identity.sub],
  );
  const fresh = await getOwnedProject(id, identity.sub);
  return json({ project: publicProject(fresh!) });
}

export async function GET(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project?.overlay_object_id) return errorJson("No hay nada incrustado en el lienzo.", 404);
  const head = await readMediaRange(project.overlay_object_id, identity.sub, 0, 0);
  if (head.size <= 0) return errorJson("El archivo del lienzo todavía no está listo.", 404);
  const { buffer, mime } = await readMediaRange(project.overlay_object_id, identity.sub, 0, head.size - 1);
  return new Response(new Uint8Array(buffer), {
    headers: {
      "content-type": mime || project.overlay_mime || "application/octet-stream",
      "cache-control": "private, no-store",
      "content-length": String(buffer.length),
    },
  });
}
