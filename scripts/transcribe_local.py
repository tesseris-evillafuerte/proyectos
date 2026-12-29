#!/usr/bin/env python3
"""Transcribe 16 kHz mono WAV with faster-whisper. Prints JSON with word timestamps."""
import sys

from whisper_engine import chosen_model, load_wav, result_json, transcribe_audio


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: transcribe_local.py <wav> [language] [model] [vad|novad]", file=sys.stderr)
        return 2
    audio_path = sys.argv[1]
    language = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else "es"
    model_name = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else chosen_model()
    if model_name not in ("base", "small", "medium"):
        model_name = chosen_model()
    vad = not (len(sys.argv) > 4 and sys.argv[4] == "novad")
    from faster_whisper import WhisperModel

    audio = load_wav(audio_path)
    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    payload = transcribe_audio(model, audio, language, vad)
    print(result_json(payload, model_name))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
