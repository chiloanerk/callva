from __future__ import annotations

import os
import subprocess
import tempfile
import warnings
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse
import torch
import torchaudio

from liquid_audio import ChatState, LFM2AudioModel, LFM2AudioProcessor

os.environ.setdefault("TOKENIZERS_PARALLELISM", "false")
warnings.filterwarnings("ignore", message=r"In 2\.9, this function's implementation will be changed.*")


HF_REPO = os.environ.get("LIQUID_AUDIO_MODEL", "LiquidAI/LFM2.5-Audio-1.5B")
DEVICE = os.environ.get("LIQUID_AUDIO_DEVICE", "auto")
AUDIO_OUT_DIR = Path(os.environ.get("AUDIO_OUT_DIR", "./generated-audio"))
AUDIO_OUT_DIR.mkdir(parents=True, exist_ok=True)

TTS_MAX_NEW_TOKENS = int(os.environ.get("TTS_MAX_NEW_TOKENS", "220"))
TTS_AUDIO_TOP_K = int(os.environ.get("TTS_AUDIO_TOP_K", "24"))
TTS_AUDIO_TEMPERATURE = float(os.environ.get("TTS_AUDIO_TEMPERATURE", "0.7"))
TTS_MAX_INPUT_CHARS = int(os.environ.get("TTS_MAX_INPUT_CHARS", "280"))


def resolve_device() -> str:
    if DEVICE == "auto":
        if torch.backends.mps.is_available():
            return "mps"
        return "cpu"
    return DEVICE


RUNTIME_DEVICE = resolve_device()
CHAT_DTYPE = torch.float32 if str(RUNTIME_DEVICE).startswith("cpu") else torch.float16

app = FastAPI(title="Callva Audio Service", version="0.1.0")

_processor = None
_model = None


def get_model():
    global _processor, _model
    if _processor is None or _model is None:
        model_dtype = torch.float32 if str(RUNTIME_DEVICE).startswith("cpu") else torch.float16
        _processor = LFM2AudioProcessor.from_pretrained(HF_REPO, device=RUNTIME_DEVICE).eval()
        _model = LFM2AudioModel.from_pretrained(HF_REPO, device=RUNTIME_DEVICE, dtype=model_dtype).eval()
    return _processor, _model


@app.get("/health")
def health():
    return {
        "status": "ok",
        "model": HF_REPO,
        "device": RUNTIME_DEVICE,
        "tts_max_new_tokens": TTS_MAX_NEW_TOKENS,
        "tts_audio_top_k": TTS_AUDIO_TOP_K,
        "tts_audio_temperature": TTS_AUDIO_TEMPERATURE,
    }


@app.post("/asr")
async def asr(audio: UploadFile = File(...)):
    processor, model = get_model()

    suffix = Path(audio.filename or "input.wav").suffix or ".wav"
    with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tmp:
        tmp_path = Path(tmp.name)
        content = await audio.read()
        tmp.write(content)
    wav_path = None

    try:
        with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as wav_tmp:
            wav_path = Path(wav_tmp.name)
        ffmpeg_cmd = [
            "ffmpeg",
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(tmp_path),
            "-ac",
            "1",
            "-ar",
            "16000",
            str(wav_path),
        ]
        ffmpeg_proc = subprocess.run(ffmpeg_cmd, capture_output=True, text=True)
        if ffmpeg_proc.returncode != 0:
            raise RuntimeError(f"ffmpeg conversion failed: {(ffmpeg_proc.stderr or '').strip()}")

        wav, sr = torchaudio.load(str(wav_path))
        chat = ChatState(processor, dtype=CHAT_DTYPE)

        chat.new_turn("system")
        chat.add_text("Perform ASR.")
        chat.end_turn()

        chat.new_turn("user")
        chat.add_audio(wav, sr)
        chat.end_turn()

        chat.new_turn("assistant")

        parts = []
        for t in model.generate_sequential(**chat, max_new_tokens=256):
            if t.numel() == 1:
                parts.append(processor.text.decode(t))

        text = "".join(parts).replace("<|im_end|>", "").strip()
        if not text:
            raise HTTPException(status_code=500, detail="Model returned empty transcript")

        return {"transcript": text}
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"ASR failed: {exc}") from exc
    finally:
        try:
            tmp_path.unlink(missing_ok=True)
        except Exception:
            pass
        try:
            if wav_path is not None:
                wav_path.unlink(missing_ok=True)
        except Exception:
            pass


@app.post("/tts")
def tts(
    text: str = Form(...),
    voice_prompt: str = Form("Perform TTS. Use the US female voice."),
):
    processor, model = get_model()

    try:
        chat = ChatState(processor, dtype=CHAT_DTYPE)
        chat.new_turn("system")
        chat.add_text(voice_prompt)
        chat.end_turn()

        tts_text = (text or "").strip()
        if len(tts_text) > TTS_MAX_INPUT_CHARS:
            tts_text = tts_text[:TTS_MAX_INPUT_CHARS].rsplit(" ", 1)[0]
        chat.new_turn("user")
        chat.add_text(tts_text)
        chat.end_turn()

        chat.new_turn("assistant")

        audio_out = []
        for t in model.generate_sequential(
            **chat,
            max_new_tokens=TTS_MAX_NEW_TOKENS,
            audio_temperature=TTS_AUDIO_TEMPERATURE,
            audio_top_k=TTS_AUDIO_TOP_K,
        ):
            if t.numel() > 1:
                audio_out.append(t)

        if len(audio_out) < 2:
            raise HTTPException(status_code=500, detail="Model returned empty audio")

        audio_codes = torch.stack(audio_out[:-1], 1).unsqueeze(0)
        waveform = processor.decode(audio_codes)

        out_path = AUDIO_OUT_DIR / f"tts-{os.urandom(4).hex()}.wav"
        torchaudio.save(str(out_path), waveform.cpu(), 24_000)
        return FileResponse(str(out_path), media_type="audio/wav", filename=out_path.name)
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"TTS failed: {exc}") from exc
