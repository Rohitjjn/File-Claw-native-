# Testing Strategy & Verification Rules

## Evidence Labels

Every handoff uses status labels tied strictly to executed commands:

- **PASS** — command exited `0` and output confirmed all assertions/builds completed.
- **FAIL** — command reported compilation or test failures.
- **NOT RUN** — toolchain or physical device/emulator unavailable in container (`DEVICE REQUIRED` for GPU WebGL, MediaStore live observers, SAF `OpenDocumentTree`, `PackageManager` intents, runtime Compose visuals).

Never cite cached `build.log` entries or historical test counts as current verification.

## Test Layers

1. **JVM Unit & Policy Tests (`./gradlew :app:testDebugUnitTest --console=plain`):**
   - Pure-Kotlin format sniffing, archive limits/traversal guards, vault crypto/PIN lockouts, Paging 3 query/sort/day-grouping logic, video thumbnail cache keys, file-type icon extension mapping, System Apps selection policy, and deterministic Trash shatter/Mascot animation state machines.
2. **Compilation & APK Assembly (`./gradlew :app:assembleDebug --console=plain`):**
   - Verifies Kotlin/Compose compilation, KSP Room schema generation, resource merging, and `:app:fetchThree` Three.js r160 SHA-256 verification.
3. **Coverage & Static Analysis:**
   - `:app:jacocoCoreVerify` enforces >= 80% line coverage on `com.example.core`.
   - `:app:lintDebug` checks Android lint rules (`:app:detekt` is configured advisory).
4. **Device / Streaming Emulator Verification:**
   - Required for real `MediaStore` content observers, WebGL `MascotView` shaders, Coil video frame decoding, light/dark theme contrast on screen, Trash shatter animation cadence, and APK installer / SAF pickers.

## Bug-to-Test Policy

- Every new UI/domain policy (`*Policy`, `*StateMachine`, registry/formatter) must expose pure-Kotlin helpers verified by deterministic JVM unit tests (using fake clocks/inputs where animations or timestamps are involved).
- Never delete or weaken existing tests to force green builds.
