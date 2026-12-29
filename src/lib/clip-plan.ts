import { roundTime, type Cue } from "./subtitles";
import type { SpeechWindow } from "./speech-windows";

export type PlannedClip = {
  start: number;
  end: number;
  overLimit: boolean;
};

const TARGET = 30;
const MIN_CLIP = 18;
const SOFT_MAX = 42;
const HARD_MAX = 55;

function durationOf(clip: { start: number; end: number }) {
  return clip.end - clip.start;
}

function evenClips(duration: number): PlannedClip[] {
  const end = roundTime(Math.max(duration, 0.2));
  if (end <= SOFT_MAX) {
    return [{ start: 0, end, overLimit: end > TARGET + 0.05 }];
  }
  let count = Math.max(2, Math.round(end / TARGET));
  while (end / count > SOFT_MAX) count += 1;
  while (count > 2 && end / count < MIN_CLIP) count -= 1;
  const clips: PlannedClip[] = [];
  for (let index = 0; index < count; index += 1) {
    const start = roundTime((end * index) / count);
    const stop = index === count - 1 ? end : roundTime((end * (index + 1)) / count);
    clips.push({ start, end: stop, overLimit: stop - start > TARGET + 0.05 });
  }
  return clips;
}

function normalizePhrases(phrases: SpeechWindow[], duration: number) {
  return phrases
    .map((phrase) => ({
      start: roundTime(Math.max(0, phrase.start)),
      end: roundTime(Math.min(duration || phrase.end, Math.max(phrase.end, phrase.start + 0.2))),
    }))
    .filter((phrase) => phrase.end > phrase.start)
    .sort((a, b) => a.start - b.start);
}

function splitLongPhrases(phrases: SpeechWindow[], duration: number) {
  const split: SpeechWindow[] = [];
  for (const phrase of phrases) {
    if (durationOf(phrase) <= SOFT_MAX) {
      split.push(phrase);
      continue;
    }
    const parts = evenClips(durationOf(phrase));
    for (const part of parts) {
      split.push({
        start: roundTime(phrase.start + part.start),
        end: roundTime(Math.min(duration, phrase.start + part.end)),
      });
    }
  }
  return split;
}

function cutCandidates(phrases: SpeechWindow[]) {
  const points = new Set<number>();
  for (let index = 0; index < phrases.length; index += 1) {
    const phrase = phrases[index];
    points.add(phrase.end);
    const next = phrases[index + 1];
    if (next && next.start > phrase.end + 0.05) {
      points.add(roundTime((phrase.end + next.start) / 2));
    }
  }
  return [...points].sort((a, b) => a - b);
}

function pickCut(candidates: number[], cursor: number, duration: number) {
  const ideal = cursor + TARGET;
  const minCut = cursor + MIN_CLIP;
  const maxCut = Math.min(duration - 0.2, cursor + SOFT_MAX);
  const nearby = candidates.filter((point) => point >= minCut && point <= maxCut && point < duration - 0.05);
  if (nearby.length > 0) {
    return nearby.reduce((best, point) => (Math.abs(point - ideal) < Math.abs(best - ideal) ? point : best));
  }
  const hard = Math.min(duration, cursor + TARGET);
  if (duration - hard < MIN_CLIP && duration - cursor <= SOFT_MAX) return duration;
  return hard;
}

function rebalanceTail(clips: PlannedClip[], candidates: number[], duration: number) {
  if (clips.length === 0) return clips;
  const last = clips[clips.length - 1];
  if (durationOf(last) >= MIN_CLIP || clips.length === 1) {
    last.end = roundTime(duration);
    return clips;
  }
  const previous = clips[clips.length - 2];
  const combined = duration - previous.start;
  if (combined <= 36) {
    previous.end = roundTime(duration);
    previous.overLimit = durationOf(previous) > TARGET + 0.05;
    clips.pop();
    return clips;
  }
  const mid = previous.start + combined / 2;
  const minCut = previous.start + MIN_CLIP;
  const maxCut = duration - MIN_CLIP;
  const nearby = candidates.filter((point) => point >= minCut && point <= maxCut);
  const cut = nearby.length
    ? nearby.reduce((best, point) => (Math.abs(point - mid) < Math.abs(best - mid) ? point : best))
    : roundTime(mid);
  previous.end = roundTime(cut);
  previous.overLimit = durationOf(previous) > TARGET + 0.05;
  last.start = roundTime(cut);
  last.end = roundTime(duration);
  last.overLimit = durationOf(last) > TARGET + 0.05;
  return clips;
}

export function planClips(phrases: SpeechWindow[], duration: number): { clips: PlannedClip[]; note: string } {
  const total = roundTime(Math.max(duration, 0.2));
  const clean = splitLongPhrases(normalizePhrases(phrases, total), total);

  if (clean.length === 0 || (clean.length === 1 && durationOf(clean[0]) >= total - 0.4 && total > SOFT_MAX)) {
    const clips = evenClips(total);
    return {
      clips,
      note: total > SOFT_MAX ? "No encontré silencios claros. Partí el video en tramos de unos 30 segundos." : "",
    };
  }

  const candidates = cutCandidates(clean);
  const clips: PlannedClip[] = [];
  let cursor = 0;
  while (total - cursor > SOFT_MAX) {
    const cut = roundTime(pickCut(candidates, cursor, total));
    if (cut <= cursor + 0.2) break;
    clips.push({
      start: roundTime(cursor),
      end: cut,
      overLimit: cut - cursor > TARGET + 0.05,
    });
    cursor = cut;
  }
  if (total - cursor > 0.05) {
    clips.push({
      start: roundTime(cursor),
      end: total,
      overLimit: total - cursor > TARGET + 0.05,
    });
  }

  const balanced = rebalanceTail(clips, candidates, total).filter((clip) => clip.end - clip.start > 0.15);
  if (balanced.length === 0) return { clips: evenClips(total), note: "" };

  balanced[0].start = 0;
  for (let index = 1; index < balanced.length; index += 1) {
    balanced[index].start = balanced[index - 1].end;
  }
  balanced[balanced.length - 1].end = total;

  const tooLong = balanced.some((clip) => clip.end - clip.start > HARD_MAX);
  const stretched = balanced.some((clip) => clip.overLimit);
  return {
    clips: tooLong ? evenClips(total) : balanced,
    note: tooLong
      ? "No pude cortar cerca de los silencios. Partí el video en tramos de unos 30 segundos."
      : stretched
        ? "Un clip pasa un poco de 30 segundos para no partir una frase."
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
