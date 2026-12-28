export const SUBTITLE_FONTS = [
  { id: "dejavu-sans", label: "DejaVu Sans", family: "DejaVu Sans", file: "DejaVuSans.ttf" },
  { id: "dejavu-serif", label: "DejaVu Serif", family: "DejaVu Serif", file: "DejaVuSerif.ttf" },
  { id: "liberation-sans", label: "Liberation Sans", family: "Liberation Sans", file: "LiberationSans-Regular.ttf" },
  { id: "liberation-serif", label: "Liberation Serif", family: "Liberation Serif", file: "LiberationSerif-Regular.ttf" },
  { id: "liberation-mono", label: "Liberation Mono", family: "Liberation Mono", file: "LiberationMono-Regular.ttf" },
] as const;

export type SubtitleFontId = (typeof SUBTITLE_FONTS)[number]["id"];

export type EditorSettings = {
  canvasWidth: number;
  canvasHeight: number;
  cropX: number;
  cropY: number;
  cropW: number;
  cropH: number;
  subtitleFont: SubtitleFontId;
  subtitleSize: number;
  overlayX: number;
  overlayY: number;
  overlayW: number;
  background: string;
};

export const DEFAULT_EDITOR_SETTINGS: EditorSettings = {
  canvasWidth: 0,
  canvasHeight: 0,
  cropX: 0,
  cropY: 0,
  cropW: 1,
  cropH: 1,
  subtitleFont: "dejavu-sans",
  subtitleSize: 28,
  overlayX: 0.04,
  overlayY: 0.04,
  overlayW: 0.22,
  background: "#10141c",
};

function clamp(value: number, min: number, max: number) {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, value));
}

export function fontById(id: string) {
  return SUBTITLE_FONTS.find((font) => font.id === id) ?? SUBTITLE_FONTS[0];
}

export function parseEditorSettings(raw: unknown): EditorSettings {
  let data: Record<string, unknown> = {};
  if (typeof raw === "string" && raw.trim()) {
    try {
      data = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      data = {};
    }
  } else if (raw && typeof raw === "object") {
    data = raw as Record<string, unknown>;
  }
  const cropW = clamp(Number(data.cropW ?? 1), 0.1, 1);
  const cropH = clamp(Number(data.cropH ?? 1), 0.1, 1);
  const font = fontById(String(data.subtitleFont ?? "dejavu-sans")).id;
  const background = String(data.background ?? "#10141c");
  return {
    canvasWidth: Math.round(clamp(Number(data.canvasWidth ?? 0), 0, 1920)),
    canvasHeight: Math.round(clamp(Number(data.canvasHeight ?? 0), 0, 1920)),
    cropX: clamp(Number(data.cropX ?? 0), 0, 1 - cropW),
    cropY: clamp(Number(data.cropY ?? 0), 0, 1 - cropH),
    cropW,
    cropH,
    subtitleFont: font,
    subtitleSize: Math.round(clamp(Number(data.subtitleSize ?? 28), 14, 72)),
    overlayX: clamp(Number(data.overlayX ?? 0.04), 0, 0.95),
    overlayY: clamp(Number(data.overlayY ?? 0.04), 0, 0.95),
    overlayW: clamp(Number(data.overlayW ?? 0.22), 0.08, 0.8),
    background: /^#[0-9a-fA-F]{6}$/.test(background) ? background : "#10141c",
  };
}

export function even(value: number) {
  const rounded = Math.max(2, Math.round(value));
  return rounded % 2 === 0 ? rounded : rounded - 1;
}

export function evenOffset(value: number) {
  const rounded = Math.max(0, Math.round(value));
  return rounded % 2 === 0 ? rounded : rounded - 1;
}
