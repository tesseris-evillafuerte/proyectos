import { requireIdentity } from "../../../../../lib/auth";
import { sql } from "../../../../../lib/db";
import { errorJson, json } from "../../../../../lib/http";
import { getOwnedProject, publicProject } from "../../../../../lib/projects";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Ctx = { params: Promise<{ id: string }> };

export async function POST(request: Request, ctx: Ctx) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  const { id } = await ctx.params;
  const project = await getOwnedProject(id, identity.sub);
  if (!project) return errorJson("No encontré ese proyecto.", 404);
  const body = (await request.json().catch(() => null)) as { status?: string; note?: string } | null;
  const status = String(body?.status ?? "").trim();
  if (!["pending", "clips", "done", "error", "idle"].includes(status)) {
    return errorJson("Estado de carga inválido.");
  }
  await sql(
    `update projects
     set auto_job_status = $1, auto_job_note = $2, updated_at = now()
     where id = $3 and owner = $4`,
    [status, body?.note ? String(body.note).slice(0, 400) : project.auto_job_note, id, identity.sub],
  );
  const fresh = await getOwnedProject(id, identity.sub);
  return json({ project: publicProject(fresh!) });
}
