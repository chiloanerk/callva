# Callva Audio Service (LFM2.5-Audio)

This folder contains a minimal HTTP wrapper around `liquid-audio` for Callva.

## Endpoints
- `GET /health`
- `POST /asr` (multipart field: `audio`)
- `POST /tts` (form fields: `text`, optional `voice_prompt`)

## Run
```bash
cd /Users/rele/work/projects/callva/audio-service
uv sync
TOKENIZERS_PARALLELISM=false uv run uvicorn service.server:app --host 0.0.0.0 --port 8090 --ws none
```

## Environment Variables
- `LIQUID_AUDIO_MODEL` (default `LiquidAI/LFM2.5-Audio-1.5B`)
- `LIQUID_AUDIO_DEVICE` (default `cpu`)
- `AUDIO_OUT_DIR` (default `./generated-audio`)

## Notes
- First request can be slow due to model loading.
- CPU-only on M1 may be slow for full TTS; this is expected for prototype stage.
