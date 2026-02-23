# Callva MVP

Generic SMB voice-agent prototype with strict KB-grounded responses.

## Stack
- Backend: Scala 3, http4s, doobie, SQLite (`/backend`)
- Frontend: Vite + React (`/frontend`)
- Reasoning: Ollama (`LFM2.5-1.2B-Instruct-GGUF`)
- STT: faster-whisper (Python script invoked by backend)
- Optional speech server: `audio-service` (LFM2.5-Audio over FastAPI)

## Configuration
- Copy defaults from `.env.example`.
- For local development use `.env.local`.
- For deployment use `.env` (or real secret management).
- Environment variables override values loaded from `.env.local` / `.env`.

## Run Backend
```bash
cd /Users/rele/work/projects/callva/backend
sbt run
```

## Run Audio Service (LFM2.5-Audio)
```bash
cd /Users/rele/work/projects/callva/audio-service
uv sync
uv run uvicorn service.server:app --host 0.0.0.0 --port 8090
```

## Run Frontend
```bash
cd /Users/rele/work/projects/callva/frontend
npm install
npm run dev
```

## Health / Debug
```bash
curl -s http://localhost:8080/api/health | jq
curl -s http://localhost:8080/api/debug/ollama/models | jq
curl -s http://localhost:8080/api/debug/ollama/chat-probe | jq
```

## STT Requirements
```bash
brew install ffmpeg
python3 -m pip install faster-whisper
```

## Notes
- Strict KB mode is enabled by design.
- `.env`, `.env.local`, and `PROJECT_PLAN.md` are ignored by git.
