export function json(data: unknown, status = 200): Response {
  return Response.json(data, {
    status,
    headers: { "cache-control": "private, no-store" },
  });
}

export function errorJson(message: string, status = 400): Response {
  return json({ error: message }, status);
}

export function viewerLabel(identity: { kind?: string; name?: string }): string {
  if (identity.kind === "key") return identity.name?.trim() || "Clave de acceso";
  return identity.name?.trim() || "Tú";
}
