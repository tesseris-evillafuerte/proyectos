export type Word = { text: string; start: number; end: number };
export type Cue = { id?: string; start: number; end: number; text: string };

export function roundTime(value: number) {
  if (!Number.isFinite(value)) return 0;
  return Math.round(value * 100) / 100;
}

export function sortCues<T extends { start: number; end: number }>(cues: T[]): T[] {
  return cues
    .map((cue, index) => ({ cue, index }))
    .sort((a, b) => a.cue.start - b.cue.start || a.cue.end - b.cue.end || a.index - b.index)
    .map((item) => item.cue);
}

export function uniqueCues<T extends { start: number; end: number; text: string }>(cues: T[]): T[] {
  const seen = new Set<string>();
  const unique: T[] = [];
  for (const cue of sortCues(cues)) {
    const text = cue.text.trim();
    if (!text) continue;
    const key = `${roundTime(cue.start)}|${roundTime(cue.end)}|${text}`;
    if (seen.has(key)) continue;
    seen.add(key);
    unique.push(cue);
  }
  return unique;
}

const MAX_CHARS = 42;
const MAX_DUR = 5.2;
const MIN_DUR = 0.8;

export function groupWords(words: Word[]): Cue[] {
  const cues: Cue[] = [];
  let current: Word[] = [];

  const flush = () => {
    if (current.length === 0) return;
    const text = current.map((w) => w.text).join(" ").replace(/\s+/g, " ").trim();
    if (!text) {
      current = [];
      return;
    }
    const start = roundTime(current[0].start);
    let end = roundTime(current[current.length - 1].end);
    if (end - start < MIN_DUR) end = roundTime(start + MIN_DUR);
    cues.push({ start, end, text });
    current = [];
  };

  const ordered = [...words].sort((a, b) => a.start - b.start || a.end - b.end);
  for (const word of ordered) {
    if (!word.text.trim()) continue;
    if (current.length === 0) {
      current.push(word);
      continue;
    }
    const nextText = [...current, word].map((w) => w.text).join(" ");
    const duration = word.end - current[0].start;
    const gap = word.start - current[current.length - 1].end;
    const endsSentence = /[.!?…]$/.test(current[current.length - 1].text);
    if (nextText.length > MAX_CHARS || duration > MAX_DUR || gap > 0.7 || endsSentence) {
      flush();
    }
    current.push(word);
  }
  flush();
  return sortCues(cues);
}

export function cuesFromPlainText(text: string, duration: number): Cue[] {
  const clean = text.replace(/\s+/g, " ").trim();
  if (!clean) return [];
  const parts = clean.split(/(?<=[.!?…])\s+/).filter(Boolean);
  const total = Math.max(duration, parts.length * MIN_DUR);
  const slice = total / parts.length;
  return parts.map((part, i) => ({
    start: roundTime(i * slice),
    end: roundTime(Math.min(total, (i + 1) * slice)),
    text: part.slice(0, 280),
  }));
}

function stamp(seconds: number, comma: boolean): string {
  const clamped = Math.max(0, seconds);
  const h = Math.floor(clamped / 3600);
  const m = Math.floor((clamped % 3600) / 60);
  const s = Math.floor(clamped % 60);
  const ms = Math.round((clamped - Math.floor(clamped)) * 1000);
  const sep = comma ? "," : ".";
  return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}${sep}${String(ms).padStart(3, "0")}`;
}

export function toSrt(cues: Cue[], shift = 0): string {
  return sortCues(cues)
    .map((cue, i) => {
      const start = Math.max(0, cue.start - shift);
      const end = Math.max(start + 0.04, cue.end - shift);
      return `${i + 1}\n${stamp(start, true)} --> ${stamp(end, true)}\n${cue.text.trim()}\n`;
    })
    .join("\n");
}

function assStamp(seconds: number): string {
  const clamped = Math.max(0, seconds);
  const h = Math.floor(clamped / 3600);
  const m = Math.floor((clamped % 3600) / 60);
  const s = Math.floor(clamped % 60);
  const cs = Math.round((clamped - Math.floor(clamped)) * 100);
  return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}.${String(cs).padStart(2, "0")}`;
}

function assText(text: string) {
  return text.replace(/\\/g, "\\\\").replace(/\{/g, "\\{").replace(/\}/g, "\\}").replace(/\n/g, "\\N");
}

function assColor(color: string) {
  const hex = /^#[0-9a-fA-F]{6}$/.test(color) ? color.slice(1) : "ffffff";
  const red = hex.slice(0, 2);
  const green = hex.slice(2, 4);
  const blue = hex.slice(4, 6);
  return `&H00${blue}${green}${red}`.toUpperCase();
}

export function toAss(
  cues: Cue[],
  input: {
    canvasWidth: number;
    canvasHeight: number;
    fontName: string;
    fontSize: number;
    bold?: boolean;
    color?: string;
    x: number;
    y: number;
    w: number;
    h: number;
  },
  shift = 0,
): string {
  const width = Math.max(2, Math.round(input.canvasWidth));
  const height = Math.max(2, Math.round(input.canvasHeight));
  const marginL = Math.max(0, Math.round(input.x * width));
  const marginR = Math.max(0, Math.round((1 - input.x - input.w) * width));
  const padTop = Math.max(4, Math.round(height * 0.012));
  const marginV = Math.max(0, Math.round(input.y * height) + padTop);
  const fontSize = Math.max(12, Math.round(input.fontSize));
  const bold = input.bold ? -1 : 0;
  const color = assColor(input.color ?? "#ffffff");
  const events = cues
    .map((cue) => {
      const start = Math.max(0, cue.start - shift);
      const end = Math.max(start + 0.04, cue.end - shift);
      return `Dialogue: 0,${assStamp(start)},${assStamp(end)},Default,,0,0,0,,${assText(cue.text.trim())}`;
    })
    .join("\n");
  return `[Script Info]
ScriptType: v4.00+
PlayResX: ${width}
PlayResY: ${height}
WrapStyle: 0
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,${input.fontName},${fontSize},${color},&H000000FF,&H00000000,&H64000000,${bold},0,0,0,100,100,0,0,1,2,0,8,${marginL},${marginR},${marginV},1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
${events}
`;
}

export function cuesForRange(cues: Cue[], start: number, end: number): Cue[] {
  return cues
    .filter((cue) => cue.end > start && cue.start < end)
    .map((cue) => ({
      ...cue,
      start: Math.max(cue.start, start),
      end: Math.min(cue.end, end),
    }));
}

export function formatTime(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds < 0) return "00:00.0";
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${String(m).padStart(2, "0")}:${s.toFixed(1).padStart(4, "0")}`;
}
