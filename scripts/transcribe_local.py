#!/usr/bin/env python3
"""Transcribe 16 kHz mono WAV with faster-whisper. Prints JSON with word timestamps."""
import json
import sys
import wave

import numpy as np


def load_wav(path: str) -> np.ndarray:
    with wave.open(path, "rb") as handle:
        channels = handle.getnchannels()
        width = handle.getsampwidth()
        rate = handle.getframerate()
        frames = handle.readframes(handle.getnframes())
    if width != 2:
        raise RuntimeError("el audio debe ser WAV PCM 16-bit")
    audio = np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0
    if channels > 1:
        audio = audio.reshape(-1, channels).mean(axis=1)
    if rate != 16000:
        raise RuntimeError("el audio debe estar a 16 kHz")
    return audio


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: transcribe_local.py <wav> [language]", file=sys.stderr)
        return 2
    audio_path = sys.argv[1]
    language = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else "es"
    from faster_whisper import WhisperModel

    audio = load_wav(audio_path)
    model = WhisperModel("base", device="cpu", compute_type="int8")
    segments, info = model.transcribe(
        audio,
        language=language or None,
        word_timestamps=True,
        vad_filter=True,
    )
    words = []
    texts = []
    for segment in segments:
        texts.append(segment.text.strip())
        if segment.words:
            for word in segment.words:
                token = (word.word or "").strip()
                if not token:
                    continue
                words.append({
                    "text": token,
                    "start": float(word.start),
                    "end": float(word.end),
                })
        else:
            piece = segment.text.strip()
            if piece:
                words.append({
                    "text": piece,
                    "start": float(segment.start),
                    "end": float(segment.end),
                })
    print(json.dumps({
        "text": " ".join(t for t in texts if t).strip(),
        "language": getattr(info, "language", language),
        "duration": float(getattr(info, "duration", 0) or 0),
        "words": words,
        "engine": "faster-whisper-base",
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
