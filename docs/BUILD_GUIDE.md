# Build Guide

## Requirements

- **JDK 17**
- **Android SDK** (compileSdk 34, minSdk 26, targetSdk 34) via `ANDROID_SDK_ROOT` / `ANDROID_HOME` (do not add untracked `local.properties` in shared build containers)
- Gradle 8.7 wrapper (`./gradlew`)

## Common Commands

```bash
# Run JVM unit tests and build the debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain

# Check three.js r160 offline bundle SHA-256 (must remain unchanged)
./gradlew :app:fetchThree

# Core coverage report & 80% line verification
./gradlew :app:jacocoCoreVerify

# Lint and static analysis
./gradlew :app:lintDebug :app:detekt
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Offline Asset Integrity

- `app/src/main/assets/mascot3d/three.module.min.js` is pinned to Three.js r160 (`670,681` bytes, `SHA-256: 3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6`).
- The `:app:fetchThree` Gradle task verifies this checksum at build time. Never edit, rename, or replace this file with a CDN load.

## Signing & CI Release Workflow

- Both debug and release builds sign using `debug.keystore.base64` by default unless `FILECLAW_KEYSTORE`, `FILECLAW_STORE_PASSWORD`, `FILECLAW_KEY_ALIAS`, and `FILECLAW_KEY_PASSWORD` environment variables are provided.
- Never replace or delete `debug.keystore.base64`, and never alter `signingConfigs` or `buildTypes` signing assignments in `app/build.gradle.kts`.
- Manual GitHub Actions release builds are defined in `.github/workflows/build-and-release.yml` (`workflow_dispatch`).
