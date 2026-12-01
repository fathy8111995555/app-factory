# Libraries for Nova

Source of the vetting: docs/engineers/scout.md (shallow clone, LICENSE read, pattern scan for telemetry; nothing built or run). Rules: free and open source only, license kept when bundled, pinned to the commit below, no telemetry, main stays green. Models are downloaded inside the app from their official release pages, not committed to git (GitHub file limit is 100 MB per file).

| Library | License | Pinned commit | Purpose | Status on main |
|---|---|---|---|---|
| Tesseract4Android | Apache-2.0 | 15c534717b1c | Offline OCR, Arabic with ara.traineddata (tessdata_fast, Apache-2.0) | On branch integrator/ocr (integrator owns it). Not duplicated here. Needs android.useAndroidX=true. |
| llama.cpp | MIT | 616c931e4b6e | On-device GGUF model | Not added. Needs an NDK/CMake build and a model download flow. Use only the core library, never its curl-pipe-sh installer. Until then Ollama is the local model. |
| whisper.cpp | MIT | b028db2ee0a4 | Offline speech to text, Arabic | Not added. Same native build need. Model download in-app. |
| sherpa-onnx | Apache-2.0 | 073310f639f5 | Offline speech, VAD, keyword spotting, TTS | Not added. Check each model's license (especially Arabic) first. |
| vosk-api | Apache-2.0 | 784245015dcb | Light offline speech to text | Not added. Arabic model licenses are not all confirmed and accuracy for Egyptian Arabic is weak. Whisper or sherpa-onnx come first. |

Not approved: droidrun (telemetry code), MediaPipe LLM (no vetted Android sample).

Each native library will be added on its own branch with a green CI run and an emulator check before it is merged. Nothing here has been tested on a phone.
