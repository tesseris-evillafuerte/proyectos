export const MAX_UPLOAD_BYTES = 200 * 1024 * 1024;
export const MAX_CHUNK_BYTES = 1024 * 1024;
export const STORE_CHUNK_BYTES = 256 * 1024;
export const MAX_DURATION_SEC = 15 * 60;
export const MAX_CLIP_SEC = 10 * 60;
export const MAX_CUES = 2000;
export const MAX_CUE_CHARS = 280;
export const MAX_OVERLAY_BYTES = 20 * 1024 * 1024;
export const ALLOWED_OVERLAY_MIME = new Set([
  "image/png",
  "image/jpeg",
  "image/webp",
  "video/mp4",
  "video/webm",
  "video/quicktime",
]);
export const ALLOWED_MIME = new Set([
  "video/mp4",
  "video/webm",
  "video/quicktime",
  "video/x-matroska",
  "video/x-msvideo",
]);

export function guessMime(name: string, fallback = "video/mp4"): string {
  const lower = name.toLowerCase();
  if (lower.endsWith(".webm")) return "video/webm";
  if (lower.endsWith(".mov")) return "video/quicktime";
  if (lower.endsWith(".mkv")) return "video/x-matroska";
  if (lower.endsWith(".avi")) return "video/x-msvideo";
  if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) return "video/mp4";
  return fallback;
}
