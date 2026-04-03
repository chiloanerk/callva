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

### Faster TTS on Apple Silicon (recommended)
```bash
LIQUID_AUDIO_DEVICE=auto \
TTS_MAX_NEW_TOKENS=180 \
TTS_AUDIO_TOP_K=20 \
TTS_AUDIO_TEMPERATURE=0.6 \
TOKENIZERS_PARALLELISM=false \
uv run uvicorn service.server:app --host 0.0.0.0 --port 8090 --ws none
```

## Environment Variables
- `LIQUID_AUDIO_MODEL` (default `LiquidAI/LFM2.5-Audio-1.5B`)
- `LIQUID_AUDIO_DEVICE` (default `auto`, prefers MPS then CPU)
- `AUDIO_OUT_DIR` (default `./generated-audio`)
- `TTS_MAX_NEW_TOKENS` (default `220`)
- `TTS_AUDIO_TOP_K` (default `24`)
- `TTS_AUDIO_TEMPERATURE` (default `0.7`)
- `TTS_MAX_INPUT_CHARS` (default `280`)

## Notes
- First request can be slow due to model loading.
- CPU-only on M1 may be slow for full TTS; this is expected for prototype stage.
