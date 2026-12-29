"""Shared faster-whisper helpers for the local editor."""
from __future__ import annotations

import json
import os
import re
import wave

import numpy as np

ALLOWED_MODELS = ("base", "small", "medium")
CREDIT_RE = re.compile(
    r"(amara\.org|subt[ií]tulos?\s+(por|realizados?\s+por)\s+la\s+comunidad|"
    r"suscr[ií]b|pr[oó]ximo\s+v[ií]deo|hasta\s+la\s+pr[oó]xima)",
    re.IGNORECASE,
)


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


def chosen_model() -> str:
    raw = (os.environ.get("WHISPER_MODEL") or "small").strip().lower()
    return raw if raw in ALLOWED_MODELS else "small"


def speech_rms(audio: np.ndarray) -> float:
    if audio.size == 0:
        return 0.0
    return float(np.sqrt(np.mean(np.square(audio))))


def collapse_repeats(text: str) -> str:
    tokens = text.split()
    if len(tokens) < 8:
        return text
    collapsed = []
    run = 1
    for index, token in enumerate(tokens):
        if index > 0 and token.lower() == tokens[index - 1].lower():
            run += 1
            if run >= 4:
                continue
        else:
            run = 1
        collapsed.append(token)
    return " ".join(collapsed)


def clean_text(text: str) -> str:
    piece = collapse_repeats((text or "").strip())
    if not piece or CREDIT_RE.search(piece):
        return ""
    if any("\u4e00" <= char <= "\u9fff" for char in piece):
        return ""
    return piece


def transcribe_audio(model, audio: np.ndarray, language: str, vad: bool) -> dict:
    segments, info = model.transcribe(
        audio,
        language=language or "es",
        task="transcribe",
        beam_size=5,
        temperature=0.0,
        word_timestamps=True,
        vad_filter=vad,
        vad_parameters={"min_silence_duration_ms": 350},
        condition_on_previous_text=False,
        hallucination_silence_threshold=2.0,
        no_speech_threshold=0.6,
    )
    words = []
    texts = []
    for segment in segments:
        piece = clean_text(segment.text)
        if piece:
            texts.append(piece)
        if segment.words:
            for word in segment.words:
                token = clean_text(word.word or "")
                if not token:
                    continue
                words.append({
                    "text": token,
                    "start": float(word.start),
                    "end": float(word.end),
                })
        elif piece:
            words.append({
                "text": piece,
                "start": float(segment.start),
                "end": float(segment.end),
            })
    text = " ".join(texts).strip()
    if not text and vad and speech_rms(audio) >= 0.012:
        return transcribe_audio(model, audio, language, False)
    return {
        "text": text,
        "language": getattr(info, "language", language),
        "duration": float(getattr(info, "duration", 0) or 0),
        "words": words,
    }


def result_json(payload: dict, model_name: str) -> str:
    payload = dict(payload)
    payload["engine"] = f"faster-whisper-{model_name}"
    payload["model"] = model_name
    return json.dumps(payload, ensure_ascii=False)
