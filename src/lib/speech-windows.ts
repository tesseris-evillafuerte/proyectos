export type SpeechWindow = { start: number; end: number };

type WavLayout = {
  rate: number;
  channels: number;
  bits: number;
  dataStart: number;
  dataBytes: number;
};

export function wavLayout(bytes: Buffer): WavLayout {
  if (bytes.length < 44 || bytes.toString("ascii", 0, 4) !== "RIFF") {
    throw new Error("el audio extraído no es WAV");
  }
  let offset = 12;
  let rate = 16000;
  let channels = 1;
  let bits = 16;
  let dataStart = -1;
  let dataBytes = 0;
  while (offset + 8 <= bytes.length) {
    const id = bytes.toString("ascii", offset, offset + 4);
    const size = bytes.readUInt32LE(offset + 4);
    const start = offset + 8;
    if (id === "fmt ") {
      channels = bytes.readUInt16LE(start + 2);
      rate = bytes.readUInt32LE(start + 4);
      bits = bytes.readUInt16LE(start + 14);
    } else if (id === "data") {
      dataStart = start;
      dataBytes = Math.min(size, bytes.length - start);
      break;
    }
    offset = start + size + (size % 2);
  }
  if (dataStart < 0 || !rate || !channels || !bits) throw new Error("no pude leer el audio WAV");
  return { rate, channels, bits, dataStart, dataBytes };
}

export function wavDuration(bytes: Buffer) {
  const layout = wavLayout(bytes);
  return layout.dataBytes / (layout.rate * layout.channels * (layout.bits / 8));
}

export function sliceWav(bytes: Buffer, startSec: number, endSec: number) {
  const layout = wavLayout(bytes);
  const frame = layout.channels * (layout.bits / 8);
  const startFrame = Math.max(0, Math.floor(startSec * layout.rate));
  const endFrame = Math.max(startFrame + 1, Math.ceil(endSec * layout.rate));
  const from = layout.dataStart + startFrame * frame;
  const to = Math.min(layout.dataStart + layout.dataBytes, layout.dataStart + endFrame * frame);
  const pcm = bytes.subarray(from, Math.max(from, to));
  const out = Buffer.alloc(44 + pcm.length);
  out.write("RIFF", 0);
  out.writeUInt32LE(36 + pcm.length, 4);
  out.write("WAVE", 8);
  out.write("fmt ", 12);
  out.writeUInt32LE(16, 16);
  out.writeUInt16LE(1, 20);
  out.writeUInt16LE(layout.channels, 22);
  out.writeUInt32LE(layout.rate, 24);
  out.writeUInt32LE(layout.rate * frame, 28);
  out.writeUInt16LE(frame, 32);
  out.writeUInt16LE(layout.bits, 34);
  out.write("data", 36);
  out.writeUInt32LE(pcm.length, 40);
  pcm.copy(out, 44);
  return out;
}

function sampleAt(bytes: Buffer, layout: WavLayout, index: number) {
  const frame = layout.channels * (layout.bits / 8);
  const offset = layout.dataStart + index * frame;
  if (layout.bits !== 16 || offset + 1 >= bytes.length) return 0;
  let sum = 0;
  for (let channel = 0; channel < layout.channels; channel += 1) {
    sum += bytes.readInt16LE(offset + channel * 2) / 32768;
  }
  return sum / layout.channels;
}

export function silenceRanges(bytes: Buffer, minSilence = 0.35, threshold = 0.012) {
  const layout = wavLayout(bytes);
  const duration = wavDuration(bytes);
  const frame = Math.max(1, Math.round(layout.rate * 0.03));
  const totalFrames = Math.floor(layout.dataBytes / (layout.channels * (layout.bits / 8)));
  const ranges: Array<{ start: number; end: number }> = [];
  let silentFrom: number | null = null;
  for (let index = 0; index < totalFrames; index += frame) {
    let sum = 0;
    let count = 0;
    const last = Math.min(totalFrames, index + frame);
    for (let sample = index; sample < last; sample += 1) {
      const value = sampleAt(bytes, layout, sample);
      sum += value * value;
      count += 1;
    }
    const rms = count > 0 ? Math.sqrt(sum / count) : 0;
    const time = index / layout.rate;
    if (rms < threshold) {
      if (silentFrom == null) silentFrom = time;
    } else if (silentFrom != null) {
      if (time - silentFrom >= minSilence) ranges.push({ start: silentFrom, end: time });
      silentFrom = null;
    }
  }
  if (silentFrom != null && duration - silentFrom >= minSilence) {
    ranges.push({ start: silentFrom, end: duration });
  }
  return ranges;
}

export function nextSpeechWindow(
  bytes: Buffer,
  fromSec: number,
  maxSec = 18,
  minSec = 10,
): SpeechWindow {
  const duration = wavDuration(bytes);
  const start = Math.max(0, fromSec);
  if (start >= duration - 0.05) return { start: duration, end: duration };
  const limit = Math.min(duration, start + maxSec);
  const silences = silenceRanges(bytes);
  let cut = limit;
  for (const silence of silences) {
    const mid = (silence.start + silence.end) / 2;
    if (mid >= start + minSec && mid <= limit) cut = mid;
  }
  if (duration - cut < 1.2) cut = duration;
  return { start, end: Math.max(start + 0.2, Math.min(duration, cut)) };
}

export function speechSegments(bytes: Buffer) {
  const duration = wavDuration(bytes);
  const silences = silenceRanges(bytes, 0.35, 0.012);
  const segments: SpeechWindow[] = [];
  let cursor = 0;
  for (const silence of silences) {
    if (silence.start - cursor >= 0.25) {
      segments.push({ start: cursor, end: silence.start });
    }
    cursor = Math.max(cursor, silence.end);
  }
  if (duration - cursor >= 0.25) segments.push({ start: cursor, end: duration });
  if (segments.length === 0 && duration > 0) segments.push({ start: 0, end: duration });
  return segments;
}
