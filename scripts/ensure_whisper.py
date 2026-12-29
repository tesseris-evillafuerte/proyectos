#!/usr/bin/env python3
"""Install faster-whisper if needed and cache the local model used by the editor."""
import subprocess
import sys


def main() -> int:
    try:
        import faster_whisper  # noqa: F401
    except ImportError:
        subprocess.check_call([sys.executable, "-m", "pip", "install", "--user", "faster-whisper", "numpy"])
    from faster_whisper import WhisperModel

    WhisperModel("small", device="cpu", compute_type="int8")
    print("whisper-small listo")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
