import { groupWords, roundTime, sortCues, type Cue, type Word } from "./subtitles";

type ProgressFn = (message: string) => void;

async function decodeToMono16k(buffer: ArrayBuffer): Promise<Float32Array> {
  const context = new AudioContext();
  const decoded = await context.decodeAudioData(buffer.slice(0));
  await context.close();
  const channels = decoded.numberOfChannels;
  const length = decoded.length;
  const mixed = new Float32Array(length);
  for (let c = 0; c < channels; c += 1) {
    const data = decoded.getChannelData(c);
    for (let i = 0; i < length; i += 1) mixed[i] += data[i] / channels;
  }
  if (decoded.sampleRate === 16000) return mixed;
  const ratio = decoded.sampleRate / 16000;
  const outLength = Math.max(1, Math.round(mixed.length / ratio));
  const resampled = new Float32Array(outLength);
  for (let i = 0; i < outLength; i += 1) {
    const src = i * ratio;
    const left = Math.floor(src);
    const right = Math.min(mixed.length - 1, left + 1);
    const frac = src - left;
    resampled[i] = mixed[left] * (1 - frac) + mixed[right] * frac;
  }
  return resampled;
}

export async function transcribeInBrowser(
  mediaUrl: string,
  language: string,
  onProgress?: ProgressFn,
): Promise<{ cues: Cue[]; text: string; engine: string }> {
  onProgress?.("El servidor no pudo usar Whisper small. Voy a transcribir en tu navegador con Whisper small…");
  const transformers = await import("@huggingface/transformers");
  const { pipeline, env } = transformers;
  env.allowLocalModels = false;
  const device = typeof navigator !== "undefined" && "gpu" in navigator ? "webgpu" : "wasm";
  let engine = "whisper-small-navegador";
  let transcriber;
  try {
    transcriber = await pipeline("automatic-speech-recognition", "Xenova/whisper-small", {
      device,
      dtype: device === "webgpu" ? "fp32" : "q8",
      progress_callback: (item: { status?: string; file?: string; progress?: number }) => {
        if (item.status === "progress" && item.file) {
          onProgress?.(`Descargando Whisper small: ${item.file}… ${Math.round(item.progress ?? 0)}%`);
        }
      },
    });
  } catch {
    onProgress?.("No pude cargar Whisper small en el navegador. Voy a usar Whisper base y te lo indico al terminar.");
    transcriber = await pipeline("automatic-speech-recognition", "Xenova/whisper-base", {
      device,
      dtype: device === "webgpu" ? "fp32" : "q8",
      progress_callback: (item: { status?: string; file?: string; progress?: number }) => {
        if (item.status === "progress" && item.file) {
          onProgress?.(`Descargando Whisper base: ${item.file}… ${Math.round(item.progress ?? 0)}%`);
        }
      },
    });
    engine = "whisper-base-navegador";
  }

  onProgress?.("Leyendo el audio del video…");
  const response = await fetch(mediaUrl);
  if (!response.ok) throw new Error("No pude leer el video para transcribirlo.");
  const audio = await decodeToMono16k(await response.arrayBuffer());

  onProgress?.("Transcribiendo con Whisper en tu navegador…");
  const result = (await transcriber(audio, {
    language: language || "spanish",
    task: "transcribe",
    return_timestamps: "word",
    chunk_length_s: 29,
    stride_length_s: 5,
  })) as {
    text?: string;
    chunks?: Array<{ text?: string; timestamp?: [number, number | null] }>;
  };

  const words: Word[] = [];
  for (const chunk of result.chunks ?? []) {
    const text = String(chunk.text ?? "").trim();
    const start = Number(chunk.timestamp?.[0] ?? 0);
    const end = Number(chunk.timestamp?.[1] ?? start + 0.4);
    if (!text) continue;
    words.push({ text, start: roundTime(start), end: roundTime(Math.max(end, start + 0.04)) });
  }
  const cues = words.length > 0 ? sortCues(groupWords(words)) : [];
  return {
    cues,
    text: String(result.text ?? "").trim(),
    engine,
  };
}
