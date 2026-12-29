import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { errorJson } from "../../../../../lib/http";
import { isUuid } from "../../../../../lib/ids";
import { readMediaRange } from "../../../../../lib/media-store";
import type { ClipRow } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

function parseRange(header: string | null, size: number): { start: number; end: number } | null {
  if (!header) return null;
  const match = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!match) return null;
  const start = match[1] === "" ? Math.max(0, size - Number(match[2] || 0)) : Number(match[1]);
  const end = match[2] === "" ? size - 1 : Number(match[2]);
  if (!Number.isFinite(start) || !Number.isFinite(end) || start > end || start >= size) return null;
  return { start, end: Math.min(end, size - 1) };
}

export async function GET(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  if (!isUuid(id)) return errorJson("Clip inválido.", 404);
  const rows = await sql<ClipRow>("select * from clips where id = $1 and owner = $2", [id, identity.sub]);
  const clip = rows[0];
  if (!clip?.object_id || clip.status !== "ready") return errorJson("No encontré ese clip.", 404);

  const head = await readMediaRange(clip.object_id, identity.sub, 0, 0);
  const size = head.size;
  if (size <= 0) return errorJson("El clip todavía no está listo.", 404);
  const range = parseRange(request.headers.get("range"), size);
  const start = range?.start ?? 0;
  const end = range?.end ?? size - 1;
  const { buffer, mime } = await readMediaRange(clip.object_id, identity.sub, start, end);
  const download = new URL(request.url).searchParams.get("download") === "1";
  const headers = new Headers({
    "content-type": mime || "video/mp4",
    "accept-ranges": "bytes",
    "cache-control": "private, no-store",
    "content-length": String(buffer.length),
  });
  if (download) {
    const filename = `${clip.title.replace(/[^\w\-]+/g, "_") || "clip"}.mp4`;
    headers.set("content-disposition", `attachment; filename="${filename}"`);
  }
  if (range) {
    headers.set("content-range", `bytes ${start}-${end}/${size}`);
    return new Response(new Uint8Array(buffer), { status: 206, headers });
  }
  return new Response(new Uint8Array(buffer), { status: 200, headers });
}
