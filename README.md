# Wimble AI

**Win your day. In at your own pace.**

Wimble is a chat-first personal AI workspace with a secure server-side model gateway.

## Wimble model identities
- **W Synax** — reasoning and general assistant
- **W Clarix** — writing and analysis
- **W Velocx** — fast multimodal slot
- **W Code** — coding slot (ERGO integration)

These are Wimble-facing labels. Provider names and credentials must remain server-side.

## Structure
- `android/` — Kotlin + Jetpack Compose client
- `backend/` — FastAPI gateway with OpenAI-compatible streaming adapter
- `.github/workflows/` — CI

## Backend setup
```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
uvicorn app.main:app --reload
```

Set `W_*_BASE_URL`, `W_*_API_KEY`, and `W_*_MODEL` in backend `.env`. No API keys are committed or embedded in Android. A model remains unavailable until all three are configured.

## Android
Open `android/` in Android Studio with JDK 17 and Android SDK 35. The emulator gateway URL defaults to `http://10.0.2.2:8000/`. For a physical phone, use a reachable HTTPS backend URL.

## Integrity
No fake model output or pretend integrations. The app must report unavailable model configuration honestly.