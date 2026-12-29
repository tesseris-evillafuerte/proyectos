import { requireIdentity } from "../../../lib/auth";
import { json } from "../../../lib/http";
import { transcriptionEngine, transcriptionMode } from "../../../lib/transcribe";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  const identity = await requireIdentity(request);
  if (identity instanceof Response) return identity;
  return json({
    name: identity.kind === "key" ? identity.name || "Clave de acceso" : identity.name || "Tú",
    transcription: transcriptionMode(),
    engine: transcriptionEngine(),
    browserFallback: "whisper-small",
  });
}
