#!/usr/bin/env python3
"""Install faster-whisper if needed and cache the local model used by the editor."""
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKAGES = ROOT / ".python-packages"


def use_local_packages() -> None:
    path = str(PACKAGES)
    if PACKAGES.is_dir() and path not in sys.path:
        sys.path.insert(0, path)


def install() -> None:
    PACKAGES.mkdir(parents=True, exist_ok=True)
    command = [
        sys.executable,
        "-m",
        "pip",
        "install",
        "--target",
        str(PACKAGES),
        "faster-whisper",
        "numpy",
    ]
    try:
        subprocess.check_call(command)
    except subprocess.CalledProcessError:
        subprocess.check_call([*command, "--break-system-packages"])


def main() -> int:
    use_local_packages()
    try:
        import faster_whisper  # noqa: F401
    except ImportError:
        install()
        use_local_packages()
    from faster_whisper import WhisperModel

    WhisperModel("small", device="cpu", compute_type="int8")
    print("whisper-small listo")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
