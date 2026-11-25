# Skill: Build and release

## How a build happens

`.github/workflows/build.yml` builds the APK/AAB on every push to `main` and on
manual dispatch (Actions - Build APK - Run workflow).

Dispatch inputs:

| Input | Default | Effect |
|---|---|---|
| `app_name` | `App Factory` | App label shown on the phone. Arabic works fine typed here at dispatch time. |
| `package_name` | `com.fathyoman.appfactory` | Android application ID. |

The workflow:
1. Copies `app-content/` into `app/src/main/assets/www/` (that is why the page is `file:///android_asset/www/index.html`).
2. Substitutes `__APP_NAME__` in the manifest and `__PACKAGE_NAME__` in `app/build.gradle`.
3. Sets `versionCode` = GitHub run number (always increasing, so updates install over older builds).
4. If `app-content/icon.png` exists, it becomes the launcher icon.
5. Builds release APK + AAB with Gradle 8.7 (pinned) and signs both with the keystore from Secrets.

## Secrets (repo Settings - Secrets and variables - Actions)

`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
The keystore is the same one signing the production `html2apk` apps, so factory builds
install as updates over them when the package name matches.

## Artifacts

Each run uploads `app-apk` (install directly on a phone) and `app-aab` (for Play Console).
Download from the run page - Artifacts section. Install the APK, allow unknown sources if asked.

## Rules

- Never commit the keystore or passwords to the repo.
- A red run is normal while a feature batch is mid-commit; only the run on the LAST commit matters.
- If GitHub ever throttles or challenges the account, stop and report - account safety first.
