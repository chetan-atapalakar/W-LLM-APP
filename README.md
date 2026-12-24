# Wimble AI

**Win your day. In at your own pace.**

Wimble is a chat-first personal AI workspace. This repository contains the Android client and a server-side gateway for Wimble's model identities.

## Wimble model identities

| Wimble name | Intended role |
|---|---|
| **W Synax** | Reasoning and general assistant |
| **W Clarix** | Writing, synthesis and analysis |
| **W Velocx** | Fast model slot |
| **W Code** | Coding model slot (ERGO integration) |

These are Wimble-facing product names. Provider/model mapping is configured on the backend. They do not imply that a provider has already been connected.

## Project structure

- android/ — Kotlin + Jetpack Compose Android application
- backend/ — FastAPI gateway and streaming provider adapter
- .github/workflows/ — automated backend tests and Android build

## Backend setup

From the repository root:

~~~bash
cd backend
python -m venv .venv
# Windows: .venv\\Scripts\\activate
# macOS/Linux: source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
~~~

Add your API configuration to backend/.env:

- W_SYANX_BASE_URL, W_SYANX_API_KEY, W_SYANX_MODEL
- W_CLARIX_BASE_URL, W_CLARIX_API_KEY, W_CLARIX_MODEL
- W_VELOCX_BASE_URL, W_VELOCX_API_KEY, W_VELOCX_MODEL
- W_CODE_BASE_URL, W_CODE_API_KEY, W_CODE_MODEL

The current adapter expects an OpenAI-compatible endpoint shaped as BASE_URL + /chat/completions. BASE_URL should include any required API version prefix, such as /v1. Streaming responses must contain SSE data chunks with choices[0].delta.content. APIs using another schema need a dedicated adapter. Keep real keys only in the backend environment; never commit .env or place keys in Android.

An unconfigured model returns HTTP 503 instead of a fabricated answer.

- GET /health — gateway health
- GET /v1/models — Wimble model registry
- POST /v1/chat/completions — streamed chat

## Android setup

Open the android/ folder in Android Studio. Use JDK 17 and Android SDK 35.

The app's top-right menu contains API connection settings. For the Android emulator, the default gateway address is http://10.0.2.2:8000/. For a physical phone, use your computer's LAN IP while both devices share a network, or a deployed HTTPS address. Ensure the backend is reachable from the phone.

## Current scope

Implemented: chat-first screen, Wimble model selector, streamed chat client, editable gateway URL, bottom navigation, and a local Room database for saved conversations and their messages. The Library supports full-text search, rename, pinning and plain-text export. The Room migration and persistence rules have automated Android instrumentation tests against an Android emulator. Existing Room databases migrate to the new schema without dropping saved history. The Library is currently device-local, not cloud-synced.

Not yet implemented: cloud-synced accounts/history, file upload and parsing, voice capture, web search, deep research, calendar, document/image tools, and executable W Code. These should be added as real integrations, not visual-only promises.


## Gateway security

For production, set `APP_ENV=production` and configure a strong `WIMBLE_GATEWAY_TOKEN` in the backend environment. Enter the same token in the Android app's API connection settings. The app stores this gateway token encrypted using Android Keystore. This is distinct from provider API keys, which remain only on the backend. Generate a strong token with `python -c "import secrets; print(secrets.token_urlsafe(32))"`, set it as `WIMBLE_GATEWAY_TOKEN` in the backend environment, and paste the same value into the app. A blank token is rejected by default in development and production. Only set `ALLOW_UNAUTHENTICATED_DEVELOPMENT=true` for isolated local development; never use that override on a network-accessible server.
