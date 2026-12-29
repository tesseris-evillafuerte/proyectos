import { requireIdentity } from "../../../../../lib/auth";
import { advanceClipExport } from "../../../../../lib/export-clip";
import { errorJson, json } from "../../../../../lib/http";
import { isUuid } from "../../../../../lib/ids";
import { publicClip, type ClipRow } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 60;

type Ctx = { params: Promise<{ id: string }> };

export async function POST(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  if (!isUuid(id)) return errorJson("Clip inválido.", 404);
  const result = await advanceClipExport(id, identity.sub);
  if (!result.clip) return errorJson("No encontré ese clip.", 404);
  return json({
    busy: result.busy,
    clip: publicClip(result.clip as ClipRow),
  });
}
