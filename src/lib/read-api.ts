export async function readApiJson<T = Record<string, unknown>>(
  response: Response,
  fallback: string,
): Promise<T> {
  const text = await response.text();
  const trimmed = text.trim();
  if (!trimmed) {
    throw new Error(fallback);
  }
  try {
    return JSON.parse(trimmed) as T;
  } catch {
    if (response.status === 401 || response.status === 403 || /^<!doctype/i.test(trimmed) || trimmed.startsWith("<")) {
      throw new Error("No pude completar la acción. Recarga la página e inténtalo de nuevo.");
    }
    if (response.status === 504 || response.status === 502) {
      throw new Error("El servidor tardó demasiado. Inténtalo de nuevo con un clip más corto.");
    }
    throw new Error(fallback);
  }
}
