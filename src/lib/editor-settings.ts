export const SUBTITLE_FONTS = [
  { id: "dejavu-sans", label: "DejaVu Sans", family: "DejaVu Sans", file: "DejaVuSans.ttf", boldFile: "DejaVuSans-Bold.ttf" },
  { id: "dejavu-serif", label: "DejaVu Serif", family: "DejaVu Serif", file: "DejaVuSerif.ttf", boldFile: "DejaVuSerif-Bold.ttf" },
  { id: "liberation-sans", label: "Liberation Sans", family: "Liberation Sans", file: "LiberationSans-Regular.ttf", boldFile: "LiberationSans-Bold.ttf" },
  { id: "liberation-serif", label: "Liberation Serif", family: "Liberation Serif", file: "LiberationSerif-Regular.ttf", boldFile: "LiberationSerif-Bold.ttf" },
  { id: "liberation-mono", label: "Liberation Mono", family: "Liberation Mono", file: "LiberationMono-Regular.ttf", boldFile: "LiberationMono-Bold.ttf" },
  { id: "noto-sans", label: "Noto Sans", family: "Noto Sans", file: "NotoSans-Regular.ttf", boldFile: "NotoSans-Bold.ttf" },
  { id: "noto-serif", label: "Noto Serif", family: "Noto Serif", file: "NotoSerif-Regular.ttf", boldFile: "NotoSerif-Bold.ttf" },
  { id: "arimo", label: "Arimo", family: "Arimo", file: "Arimo-Regular.ttf", boldFile: "Arimo-Bold.ttf" },
  { id: "tinos", label: "Tinos", family: "Tinos", file: "Tinos-Regular.ttf", boldFile: "Tinos-Bold.ttf" },
  { id: "cousine", label: "Cousine", family: "Cousine", file: "Cousine-Regular.ttf", boldFile: "Cousine-Bold.ttf" },
] as const;

export type SubtitleFontId = (typeof SUBTITLE_FONTS)[number]["id"];

export const CANVAS_PRESETS = [
  { id: "1:1", label: "1:1", width: 1080, height: 1080 },
  { id: "3:2", label: "3:2", width: 1080, height: 720 },
  { id: "2:3", label: "2:3", width: 720, height: 1080 },
  { id: "4:3", label: "4:3", width: 1440, height: 1080 },
  { id: "3:4", label: "3:4", width: 1080, height: 1440 },
  { id: "16:9", label: "16:9", width: 1920, height: 1080 },
  { id: "9:16", label: "9:16", width: 1080, height: 1920 },
] as const;

export type CanvasPresetId = (typeof CANVAS_PRESETS)[number]["id"] | "custom";

export const MIN_VIDEO_SIZE = 0.12;
export const MAX_VIDEO_SIZE = 4;
export const MIN_CROP_SIZE = 0.1;

export function presetForCanvas(width: number, height: number): CanvasPresetId {
  if (width < 2 || height < 2) return "16:9";
  const ratio = width / height;
  const match = CANVAS_PRESETS.find((preset) => Math.abs(preset.width / preset.height - ratio) < 0.02);
  return match?.id ?? "custom";
}

export type EditorSettings = {
  canvasWidth: number;
  canvasHeight: number;
  canvasPreset: CanvasPresetId;
  cropX: number;
  cropY: number;
  cropW: number;
  cropH: number;
  videoX: number;
  videoY: number;
  videoW: number;
  videoH: number;
  subtitleFont: SubtitleFontId;
  subtitleSize: number;
  subtitleBold: boolean;
  subtitleColor: string;
  subtitleX: number;
  subtitleY: number;
  subtitleW: number;
  subtitleH: number;
  overlayX: number;
  overlayY: number;
  overlayW: number;
  background: string;
};

export const DEFAULT_EDITOR_SETTINGS: EditorSettings = {
  canvasWidth: 0,
  canvasHeight: 0,
  canvasPreset: "16:9",
  cropX: 0,
  cropY: 0,
  cropW: 1,
  cropH: 1,
  videoX: 0,
  videoY: 0,
  videoW: 0,
  videoH: 0,
  subtitleFont: "dejavu-sans",
  subtitleSize: 28,
  subtitleBold: false,
  subtitleColor: "#ffffff",
  subtitleX: 0.08,
  subtitleY: 0.74,
  subtitleW: 0.84,
  subtitleH: 0.24,
  overlayX: 0.04,
  overlayY: 0.04,
  overlayW: 0.22,
  background: "#10141c",
};

function clamp(value: number, min: number, max: number) {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, value));
}

function parseCanvasPreset(raw: unknown, width: number, height: number): CanvasPresetId {
  if (raw === "custom") return "custom";
  if (width > 1 && height > 1) return presetForCanvas(width, height);
  if (CANVAS_PRESETS.some((preset) => preset.id === raw)) return raw as CanvasPresetId;
  return presetForCanvas(width, height);
}

export function fontById(id: string) {
  return SUBTITLE_FONTS.find((font) => font.id === id) ?? SUBTITLE_FONTS[0];
}

export function fitVideoBox(srcW: number, srcH: number, canvasW: number, canvasH: number) {
  const safeSrcW = Math.max(1, srcW);
  const safeSrcH = Math.max(1, srcH);
  const safeCanvasW = Math.max(1, canvasW);
  const safeCanvasH = Math.max(1, canvasH);
  const scale = Math.min(safeCanvasW / safeSrcW, safeCanvasH / safeSrcH);
  const videoW = (safeSrcW * scale) / safeCanvasW;
  const videoH = (safeSrcH * scale) / safeCanvasH;
  return {
    videoX: (1 - videoW) / 2,
    videoY: (1 - videoH) / 2,
    videoW,
    videoH,
  };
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
  const cropW = clamp(Number(data.cropW ?? 1), MIN_CROP_SIZE, 1);
  const cropH = clamp(Number(data.cropH ?? 1), MIN_CROP_SIZE, 1);
  const font = fontById(String(data.subtitleFont ?? "dejavu-sans")).id;
  const background = String(data.background ?? "#10141c");
  const videoW = Number(data.videoW ?? 0);
  const videoH = Number(data.videoH ?? 0);
  const hasVideoBox = videoW > 0 && videoH > 0;
  const subtitleW = clamp(Number(data.subtitleW ?? 0.84), 0.18, 1);
  const subtitleH = clamp(Number(data.subtitleH ?? 0.24), 0.1, 0.45);
  return {
    canvasWidth: Math.round(clamp(Number(data.canvasWidth ?? 0), 0, 1920)),
    canvasHeight: Math.round(clamp(Number(data.canvasHeight ?? 0), 0, 1920)),
    canvasPreset: parseCanvasPreset(data.canvasPreset, Number(data.canvasWidth ?? 0), Number(data.canvasHeight ?? 0)),
    cropX: clamp(Number(data.cropX ?? 0), 0, 1 - cropW),
    cropY: clamp(Number(data.cropY ?? 0), 0, 1 - cropH),
    cropW,
    cropH,
    videoX: hasVideoBox ? clamp(Number(data.videoX ?? 0), 1 - MAX_VIDEO_SIZE, 1 - MIN_VIDEO_SIZE) : 0,
    videoY: hasVideoBox ? clamp(Number(data.videoY ?? 0), 1 - MAX_VIDEO_SIZE, 1 - MIN_VIDEO_SIZE) : 0,
    videoW: hasVideoBox ? clamp(videoW, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE) : 0,
    videoH: hasVideoBox ? clamp(videoH, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE) : 0,
    subtitleFont: font,
    subtitleSize: Math.round(clamp(Number(data.subtitleSize ?? 28), 14, 120)),
    subtitleBold: Boolean(data.subtitleBold),
    subtitleColor: /^#[0-9a-fA-F]{6}$/.test(String(data.subtitleColor ?? ""))
      ? String(data.subtitleColor).toLowerCase()
      : "#ffffff",
    subtitleX: clamp(Number(data.subtitleX ?? 0.08), 0, 1 - subtitleW),
    subtitleY: clamp(Number(data.subtitleY ?? 0.74), 0, 1 - subtitleH),
    subtitleW,
    subtitleH,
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
