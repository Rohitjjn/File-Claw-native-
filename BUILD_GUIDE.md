# Build guide

## Requirements
JDK 17 · Android SDK (platform 34, build-tools 34) via Android Studio or `sdkmanager` · internet access for the first Gradle sync.
Set `ANDROID_HOME` (or `local.properties` → `sdk.dir=...`).

## One command
The Gradle wrapper is executable in the repository:
```
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`. Both debug and release builds sign using `debug.keystore.base64` (unless `FILECLAW_*` signing environment variables are provided). The default `versionCode` automatically increments using minutes since the Unix epoch so updates never conflict with downgrade errors.

## Quality Gate (run this first on a new machine)
```
bash ./gradlew build                     # compile + configured checks
bash ./gradlew testDebugUnitTest         # unit tests
bash ./gradlew jacocoCoreVerify          # fails below 80 % line coverage of com.example.core
bash ./gradlew lintDebug detekt          # lint must have 0 errors; detekt is advisory for now
bash ./gradlew assembleDebug
```
Test counts in older guides/changelogs are historical and not a substitute for test output. If a build fails, record the actual failure and see `docs/PROJECT_STATUS.md` and `docs/TODO.md`.

## Verify the core without Gradle
The script is also tracked without its executable bit; invoke it through Bash when its Java/Kotlin requirements are installed:
```
KOTLINC=/path/to/kotlinc/bin/kotlinc JACOCO_DIR=/path/to/jacoco bash ./tools/local-verify/verify-core.sh
```

## Release build & Permanent Signing Key
```
export FILECLAW_KEYSTORE=/path/to/release.jks FILECLAW_STORE_PASSWORD=... FILECLAW_KEY_ALIAS=... FILECLAW_KEY_PASSWORD=...
./gradlew assembleRelease
```
- **Key permanence**: Every local, AI Studio, and GitHub Actions build signs with `debug.keystore.base64` unless `FILECLAW_KEYSTORE` / `FILECLAW_KEYSTORE_BASE64` secrets are set. Never regenerate, rename, or replace `debug.keystore.base64` once adopted, or Android will reject in-place updates (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
- **Upgrading from older differently-signed builds**: If an older build on your device was signed with a per-machine/CI fallback key, perform a **one-time uninstall** of that older build before installing the permanently-signed APK. All subsequent updates signed with the permanent key will install smoothly in place.

## Automated GitHub Actions Release Workflow
A manual GitHub Actions workflow is provided in `.github/workflows/build-and-release.yml`.

### How to run:
1. Go to your repository on GitHub.
2. Click on the **Actions** tab.
3. In the left sidebar, select **Build and Release Android App**.
4. Click **Run workflow**:
   - **App Version Name**: Enter your release version (e.g., `1.2.0` or `2.0.0`).
   - **App Version Code**: Enter the numeric version code, or leave blank to auto-generate from minutes since Unix epoch.
   - **Build Type**: Choose `release` (default) or `debug`.
   - **Build Bundle**: Check to also generate `.aab` (Android App Bundle).
   - **Release Title & Notes**: Optionally add custom title and changelog notes.
5. Click the green **Run workflow** button.

### What happens:
- GitHub Actions compiles the Android app targeting all modern architectures (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`).
- It generates the universal Release APK (`FileClaw-v<version>-release.apk`) and Android App Bundle (`FileClaw-v<version>.aab`).
- It verifies the APK certificate with `apksigner verify --print-certs` and computes SHA-256 checksums.
- It automatically creates a new **GitHub Release** tagged `v<version>` and uploads all artifacts directly to the Release section.
- If optional signing secrets (`FILECLAW_KEYSTORE_BASE64`, `FILECLAW_STORE_PASSWORD`, etc.) are configured in repository Settings → Secrets, it uses them; otherwise, it signs using the repository's permanent `debug.keystore.base64`.

## Benchmarks / generated docs
`tools/bench/CoreBench.kt` (old vs new algorithms) · `tools/GenFormatDocs.kt` (regenerates the format matrix). Both compile against `com.example.core` with `kotlinc`.
