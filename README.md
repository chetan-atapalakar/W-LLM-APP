# Wimble AI

**Win your day. In at your own pace.**

Wimble is a chat-first personal AI workspace. This repository contains the Android client and a secure backend gateway for Wimble's model identities.

## Wimble model identities

| Wimble name | Provider adapter | Purpose |
|---|---|---|
| **W Synax** | OpenAI-compatible Chat Completions | Reasoning and general assistance |
| **W Clarix** | Native Anthropic Messages API | Writing and analysis |
| **W Velocx** | Gemini OpenAI-compatible endpoint | Fast model slot |
| **W Code** | Pending ERGO contract | Coding workspace |

Provider brands and credentials remain server-side. Model names are Wimble-facing identities; set the actual provider model IDs in the backend environment.

## Repository structure

- android/ — Kotlin + Jetpack Compose Android application
- backend/ — FastAPI gateway and provider-specific streaming adapters
- .github/workflows/ — backend, APK and Android database checks

## 1. Configure the backend

From the repository root:

~~~bash
cd backend
python -m venv .venv
# Windows: .venv\\Scripts\\activate
# macOS/Linux: source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
~~~

You have three provider keys. Put each key in the matching private backend variable:

~~~env
# W Synax — OpenAI
W_SYNAX_API_KEY=
W_SYNAX_MODEL=

# W Clarix — Anthropic Claude
W_CLARIX_API_KEY=
W_CLARIX_MODEL=

# W Velocx — Google Gemini
W_VELOCX_API_KEY=
W_VELOCX_MODEL=
~~~

The official base URLs and protocol adapters are already configured as defaults. You normally only need to enter the API keys first; do not change the base URLs unless you are intentionally using a provider proxy.

Generate a separate Wimble gateway token:

~~~bash
python -c "import secrets; print(secrets.token_urlsafe(32))"
~~~

Set it as `WIMBLE_GATEWAY_TOKEN` in the backend environment. Enter the same token in the Android app's API connection screen. This is not an AI-provider key.

Set `APP_ENV=production` for a public deployment. Keep `ALLOW_UNAUTHENTICATED_DEVELOPMENT=false`. Never commit `.env`, paste keys into GitHub, or put provider keys in Android.

## 2. Discover real model IDs

The backend exposes a protected provider catalogue endpoint. After setting each API key and the gateway token, start the backend:

~~~bash
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
~~~

Then query these endpoints with your Wimble gateway token:

~~~bash
curl http://127.0.0.1:8000/v1/providers/W%20Synax/models -H "Authorization: Bearer YOUR_WIMBLE_GATEWAY_TOKEN"
curl http://127.0.0.1:8000/v1/providers/W%20Clarix/models -H "Authorization: Bearer YOUR_WIMBLE_GATEWAY_TOKEN"
curl http://127.0.0.1:8000/v1/providers/W%20Velocx/models -H "Authorization: Bearer YOUR_WIMBLE_GATEWAY_TOKEN"
~~~

Each endpoint returns model IDs accessible to that API key. Choose one suitable text/chat model per provider and put its exact ID into the corresponding `W_*_MODEL` variable. The catalogue call validates provider authentication without generating a billable chat completion. Keep the returned IDs private to your configuration if needed; they are not credentials.

## 3. Provider protocols implemented

- **W Synax:** `POST {W_SYNAX_BASE_URL}/chat/completions`, Bearer API key, OpenAI-compatible SSE.
- **W Clarix:** native `POST {W_CLARIX_BASE_URL}/messages`, `x-api-key`, `anthropic-version`, Claude Messages SSE. System messages are mapped to Anthropic's top-level system field; only user/assistant messages are sent as conversation turns.
- **W Velocx:** Gemini's documented OpenAI-compatible endpoint, `POST {W_VELOCX_BASE_URL}/chat/completions`, Bearer API key, OpenAI-compatible SSE.
- **W Code:** left unavailable until the ERGO API's actual request/response contract is supplied.

The gateway normalizes provider text deltas into one Wimble SSE contract. It verifies the provider-specific terminal event before marking a stream complete. It deliberately omits temperature unless a client explicitly supplies it, because some reasoning models reject that parameter.

## 4. Test the backend

~~~bash
cd backend
PYTHONPATH=. pytest -q
~~~

The test suite uses mock HTTP transports. It verifies each provider's URL, authentication header, request schema, stream parsing, incomplete-stream handling, and model catalogue parsing without using your real keys or making billable provider calls.

## 5. Android connection

Open the `android/` folder in Android Studio. Use JDK 17 and Android SDK 35.

The app's top-right menu contains API connection settings. For the Android emulator, the default gateway address is `http://10.0.2.2:8000/`. For a physical phone, use your computer's LAN IP while both devices share a network, or a deployed HTTPS address. Set the Wimble gateway token in the app; provider keys never go into Android.

## Current scope

Implemented: chat-first screen, model selector, provider-specific backend streaming adapters, protected model-catalogue endpoint, local Room conversation history, Library search, rename, pinning and plain-text export.

Not yet implemented: cloud-synced accounts/history, file upload and parsing, voice capture, web search, deep research, calendar, document/image tools, and executable W Code. These should be added as real integrations, not visual-only promises.
