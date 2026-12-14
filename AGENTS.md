# File Claw Native — Project Instructions

Offline-first Android application (`minSdk = 26`, `targetSdk = 34`, Kotlin + Jetpack Compose + Material 3). Stabilization, security boundaries, and verified tests take priority over speculative changes.

## Engineering posture

Follow four core principles: think before coding and surface assumptions; choose the smallest adequate solution; make surgical changes; define success criteria and verify them cleanly.

## Required workflow

1. Read `docs/ARCHITECTURE.md`, `docs/TESTING_STRATEGY.md`, and `TASK_NOTES.md` before modifying non-trivial subsystems.
2. Inspect exact call paths before editing. Never rely on stale logs as test evidence.
3. Keep changes strictly within scope. Do not alter unrelated formats, database migrations, release signing configs, CI workflows, or `three.module.min.js` integrity (`SHA-256: 3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6`).
4. Respect the orange-free palette (`Cobalt #2563EB/#60A5FA`, `Emerald #2E7D5B/#4ADE80`, `Crimson #C62828/#F87171`, plus slate/gunmetal neutrals; `#25D366` allowed only for the WhatsApp quick glyph and `#FFD966` only for the mascot head).
5. Add unit tests for every new or changed deterministic policy/state machine and keep `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` passing.
6. Keep `.gitignore` clean (never commit `.gradle/`, `build.log`, `public/`, or multi-MB temporary blobs) and keep root Markdown files consolidated (`README.md`, `AGENTS.md`, `TASK_NOTES.md`, `THIRD_PARTY_NOTICES.md`).
7. Update `TASK_NOTES.md` with files changed, assumptions, test results, and what still requires on-device verification.

## Source of truth

- `docs/ARCHITECTURE.md` — package map and safety invariants
- `docs/BUILD_GUIDE.md` — Gradle, signing, and CI setup
- `docs/TESTING_STRATEGY.md` — verification rules
- `docs/SECURITY_AUDIT.md` — security controls and known static bounds
- `TASK_NOTES.md` — round-by-round implementation log and pending device verification
