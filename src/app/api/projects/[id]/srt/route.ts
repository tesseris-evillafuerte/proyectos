import { requireIdentity } from "../../../../../lib/auth";
import { errorJson } from "../../../../../lib/http";
import { getOwnedProject, listCues } from "../../../../../lib/projects";
import { toSrt } from "../../../../../lib/subtitles";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

export async function GET(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  const cues = await listCues(id);
  const srt = toSrt(cues.map((c) => ({ start: Number(c.start_sec), end: Number(c.end_sec), text: c.text })));
  const filename = `${project.title.replace(/[^\w\-]+/g, "_") || "subtitulos"}.srt`;
  return new Response(srt, {
    headers: {
      "content-type": "application/x-subrip; charset=utf-8",
      "content-disposition": `attachment; filename="${filename}"`,
      "cache-control": "private, no-store",
    },
  });
}
