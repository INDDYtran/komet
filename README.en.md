# Komet

An Android chat app that runs the language model on the device itself — offline, no account, no backend. Built for a Galaxy S24, runs on any device with Android 9+, arm64 and at least 8 GB of RAM.

## Status

- Debug and release builds pass (`./gradlew :app:assembleDebug`, `:app:assembleRelease` with R8), six unit tests are green.
- **Not yet verified on real hardware.** Decode speed, camera/gallery/PDF rendering, vision, speech in/out and the background service are untested. The app measures them itself: drawer → Diagnostics → self test.
- **No screenshots yet** — they can only be taken on the device. A mockup would be a claim about a UI nobody has seen.

## Features

- **Three local models**: Turbo (Qwen3 0.6B, 614 MB), Fast (Gemma 4 E2B, 2.6 GB), Strong (Gemma 4 E4B, 3.7 GB). Fast and Strong accept images, Turbo does not.
- **Catalog in the market**: six more LiteRT-LM bundles (Qwen3.5 0.8B and 0.8B-VL, Qwen2.5 1.5B, LFM 2.5, LFM3 VL, DeepSeek R1 1.5B) with size and SHA-256, installable and then selectable in the mode chip. Gated repos (Gemma 3 270M, Llama 3.2 1B/3B) are only mentioned — they answer with HTTP 401.
- **Image input** from the camera, the gallery (up to three images) and PDF pages, which are rendered to images and handed to the vision model — no OCR detour.
- **Voice**: on-device speech recognition (offline preferred) and system text-to-speech.
- **Chat**: Markdown with code blocks and a copy button, streaming, stop, "continue" for truncated answers, regenerate, collapsible reasoning, live tok/s.
- **Answers survive the background**: a foreground service keeps the process alive, partial answers are checkpointed every 1.2 s and marked "interrupted" after a crash instead of vanishing.
- **Managed context window**: 4096 tokens, oldest turns are dropped before the model overflows, and a banner says how many messages stayed out.
- **Share target**: send text and photos to Komet from any app, plus "select text → Komet" in any text field.
- **Connection market**: arbitrary OpenAI-compatible endpoints (xAI, OpenRouter, Ollama, LM Studio) alongside the local models, with a test button.
- **Downloads** run in a foreground service, resume over HTTP range, verify size and SHA-256, and can be re-verified later.
- **Your data**: export a chat as Markdown, export all chats as JSON and import them again, delete with undo.
- **App lock** via fingerprint or device credential on launch.

## Build

Requires JDK 17 and Android SDK 35. Gradle does not need to be installed — the included wrapper fetches Gradle 8.11.1 (about 130 MB on first run).

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
```

APKs are split per ABI: `app-arm64-v8a-debug.apk` (~42 MB) for the phone, `app-x86_64-debug.apk` for emulators, `app-universal-debug.apk` (~53 MB) if you want one file. A minified release build is ~14 MB for arm64.

## Models

Bundles are downloaded in the app and checked against the SHA-256 in `ModelCatalog.kt`; nothing is committed to this repository. All three upstream repositories are public — the `litert-community` Gemma 3 bundles are gated behind a Hugging Face login and therefore unusable as defaults.

## Privacy

Everything stays on the device: no analytics, no crash reporting, no account. API keys for remote endpoints are AES-GCM encrypted behind an Android Keystore key. The chat database and attachments are plain files in app storage, which is what the app lock is for. `allowBackup=false`, so moving devices requires an export.

## License

MIT for the code, see [`LICENSE`](LICENSE). Gemma models are subject to Google's terms, Qwen3 is Apache 2.0.

Deutsche Fassung: [`README.md`](README.md)
