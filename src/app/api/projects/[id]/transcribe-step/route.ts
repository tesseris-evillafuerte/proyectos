import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { errorJson, json } from "../../../../../lib/http";
import { getOwnedProject, listCues, publicCue, publicProject } from "../../../../../lib/projects";
import { advanceTranscription } from "../../../../../lib/transcribe";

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

  try {
    const result = await advanceTranscription(id, identity.sub);
    if (!result.project) return errorJson("No encontré ese proyecto.", 404);
    const cues = result.project.transcript_status === "ready" ? await listCues(id) : [];
    return json({
      busy: result.busy,
      project: publicProject(result.project),
      cues: cues.map(publicCue),
      engine: result.project.transcript_engine ?? null,
    });
  } catch (error) {
    const message = error instanceof Error ? error.message : "No pude transcribir el video.";
    if (message.includes("tardó demasiado")) {
      return json({ error: message, retry: true }, 503);
    }
    const fallback = error instanceof Error && "fallback" in error ? String((error as { fallback?: string }).fallback ?? "") : "";
    await sql(
      "update projects set transcript_status = 'error', transcript_error = $1, updated_at = now() where id = $2",
      [message.slice(0, 500), id],
    ).catch(() => undefined);
    if (fallback === "browser") {
      return json({ error: message, fallback: "browser" }, 503);
    }
    return errorJson(message, 500);
  }
}
