# Shipping Nova builds from main

CI is manual-dispatch only (workflow_dispatch). Nothing builds on push.

## Ship a build

1. Merge the integrator branch into main only after:
   - the smoke-gated `Build APK (native TTS trial)` run on the branch is green, and
   - a second agent (scout) has verified the branch artifact: package `com.fathyoman.aiagent`, versionCode, release signature, and non-empty Nabra audio.
2. Dispatch on main: Actions → Build APK (native TTS trial) → Run workflow → branch `main`.
3. Wait for green. The "Nabra audio proof" step is FATAL: it synthesizes plain and tashkeel Arabic on the runner with sherpa-onnx==1.13.8 (the exact bundled engine) and fails the build on empty audio or a non-24000 Hz sample rate.
4. versionCode = workflow run number + 1000. The run number is on the run page ("Build APK (native TTS trial) #NN").
5. Scout re-verifies the main run's `Nova-apk` artifact (package, versionCode, signature, audio) before it is offered to a phone.
6. The in-app updater only sees runs on main. Only green, verified main runs may be offered.

## Invariants (never break)

- applicationId `com.fathyoman.aiagent`; java package `com.builder.htmlapp`
- Release cert CN=Fathy, SHA-256 `89:6F:48:...:68:A7` (permanent; the updater and installs depend on it)
- No APKs, models, or screenshots in git. Binaries ship only as Actions artifacts.
- sherpa-onnx stays pinned to v1.13.8: v2.x removed espeak-ng (PR k2-fsa/sherpa-onnx#4055), and the Nabra Arabic kokoro model needs espeak for G2P. There is no v2.x workaround (no Arabic lexicon in the bundled frontend).
- Keep `extractNativeLibs=true` in the manifest: at minSdk 23 the default flips to false and stores .so uncompressed (APK grows ~42MB to ~111MB).
- Keep the litertlm x86_64 jni excluded in packagingOptions (40.5MB raw .so, unused).

## If the smoke gate fails

Do not merge or offer the build. The failure means the bundled engine produces no audio on a desktop JVM; it cannot work on the phone either. Fix the engine pin or the model assets first.
