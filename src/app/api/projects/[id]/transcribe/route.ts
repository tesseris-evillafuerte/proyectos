import { requireIdentity } from "../../../../../lib/auth";
import { errorJson, json } from "../../../../../lib/http";
import { getOwnedProject, publicProject } from "../../../../../lib/projects";
import { startTranscription } from "../../../../../lib/transcribe";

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

  try {
    await startTranscription(id, identity.sub);
    const fresh = await getOwnedProject(id, identity.sub);
    return json({ project: publicProject(fresh!), nextSec: 0 }, 202);
  } catch (error) {
    const message = error instanceof Error ? error.message : "No pude preparar la transcripción.";
    return errorJson(message, 500);
  }
}
