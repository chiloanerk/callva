#!/usr/bin/env python3
import argparse
import os
import subprocess
import sys
import tempfile
from pathlib import Path


def convert_to_wav(input_path: str) -> str:
    in_file = Path(input_path)
    if not in_file.exists() or in_file.stat().st_size == 0:
        raise RuntimeError(f"input audio missing or empty: {input_path}")

    fd, out_path = tempfile.mkstemp(prefix="callva-stt-", suffix=".wav")
    os.close(fd)

    cmd = [
        "ffmpeg",
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        input_path,
        "-ac",
        "1",
        "-ar",
        "16000",
        out_path,
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True)
    if proc.returncode != 0:
        stderr = (proc.stderr or "").strip()
        raise RuntimeError(f"ffmpeg conversion failed: {stderr}")

    if not Path(out_path).exists() or Path(out_path).stat().st_size == 0:
        raise RuntimeError("ffmpeg produced empty wav output")

    return out_path


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    args = parser.parse_args()

    model_name = os.environ.get("STT_MODEL", "small")
    wav_path = None

    try:
        from faster_whisper import WhisperModel
    except Exception as exc:
        sys.stderr.write(
            "faster-whisper is not installed. Install with: pip install faster-whisper\n"
        )
        sys.stderr.write(f"import error: {exc}\n")
        return 2

    try:
        wav_path = convert_to_wav(args.input)
        model = WhisperModel(model_name, device="cpu", compute_type="int8")
        segments, _ = model.transcribe(wav_path, vad_filter=True)
        text = " ".join(seg.text.strip() for seg in segments if seg.text.strip()).strip()
    except Exception as exc:
        sys.stderr.write(f"transcription failed: {exc}\n")
        return 3
    finally:
        if wav_path and Path(wav_path).exists():
            try:
                Path(wav_path).unlink()
            except Exception:
                pass

    if not text:
        sys.stderr.write("transcription produced empty output\n")
        return 4

    sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
