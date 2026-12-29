#!/usr/bin/env python3
"""Keep Whisper loaded and transcribe one WAV per JSON line."""
import json
import sys

from whisper_engine import chosen_model, load_wav, result_json, transcribe_audio


def main() -> int:
    model_name = sys.argv[1] if len(sys.argv) > 1 and sys.argv[1] else chosen_model()
    if model_name not in ("base", "small", "medium"):
        model_name = chosen_model()
    from faster_whisper import WhisperModel

    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    print(json.dumps({"ready": True, "model": model_name}), flush=True)
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            request = json.loads(line)
            audio = load_wav(str(request.get("audio") or ""))
            language = str(request.get("language") or "es")
            vad = bool(request.get("vad", True))
            payload = transcribe_audio(model, audio, language, vad)
            print(result_json(payload, model_name), flush=True)
        except Exception as error:  # noqa: BLE001
            print(json.dumps({"error": str(error)}, ensure_ascii=False), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
