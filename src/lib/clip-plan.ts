import { roundTime, type Cue } from "./subtitles";
import type { SpeechWindow } from "./speech-windows";

export type PlannedClip = {
  start: number;
  end: number;
  overLimit: boolean;
};

const MAX_CLIP = 30;

export function planClips(phrases: SpeechWindow[], duration: number): { clips: PlannedClip[]; note: string } {
  const clean = phrases
    .map((phrase) => ({
      start: roundTime(Math.max(0, phrase.start)),
      end: roundTime(Math.min(duration || phrase.end, Math.max(phrase.end, phrase.start + 0.2))),
    }))
    .filter((phrase) => phrase.end > phrase.start)
    .sort((a, b) => a.start - b.start);

  if (clean.length === 0) {
    const end = roundTime(Math.max(duration, 0.2));
    return {
      clips: [{ start: 0, end, overLimit: end > MAX_CLIP }],
      note: end > MAX_CLIP ? "No encontré silencios claros. Dejé el video en un solo clip." : "",
    };
  }

  const clips: PlannedClip[] = [];
  let current = { start: clean[0].start, end: clean[0].end };
  let over = false;

  const pushCurrent = () => {
    const long = current.end - current.start > MAX_CLIP + 0.05;
    clips.push({ start: roundTime(current.start), end: roundTime(current.end), overLimit: long });
    if (long) over = true;
  };

  for (const phrase of clean.slice(1)) {
    const combined = phrase.end - current.start;
    if (combined <= MAX_CLIP || phrase.start < current.end) {
      current.end = Math.max(current.end, phrase.end);
      continue;
    }
    pushCurrent();
    current = { start: phrase.start, end: phrase.end };
  }
  pushCurrent();

  if (clips.length > 0) {
    clips[0].start = 0;
    clips[clips.length - 1].end = roundTime(Math.max(clips[clips.length - 1].end, duration));
  }

  return {
    clips,
    note: over
      ? "Una frase duraba más de 30 segundos. La dejé entera, así que ese clip pasa un poco de 30 segundos."
      : "",
  };
}

export function phrasesFromCues(cues: Cue[]): SpeechWindow[] {
  const phrases: SpeechWindow[] = [];
  let current: SpeechWindow | null = null;
  for (const cue of cues) {
    if (!current) current = { start: cue.start, end: cue.end };
    else current.end = Math.max(current.end, cue.end);
    if (/[.!?…]$/.test(cue.text.trim())) {
      phrases.push(current);
      current = null;
    }
  }
  if (current) phrases.push(current);
  return phrases;
}
