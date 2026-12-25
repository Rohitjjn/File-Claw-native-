# Do-Not-Touch Guardrails — File Claw Native

These boundaries are preserved untouched during this restoration pass unless the user explicitly approves a change via Decision Card.

| Asset / Contract | Location / Value | Reason | Verification |
|---|---|---|---|
| `three.module.min.js` integrity | `app/src/main/assets/mascot3d/three.module.min.js` (`SHA-256: 3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6`) | Pinned integrity rule in `AGENTS.md` | `[VERIFIED: sha256sum matches exactly]` |
| Signing configs & keystore | `debug.keystore`, `debug.keystore.base64`, `signingConfigs` in `app/build.gradle.kts` | Breaking signing breaks updates & compatibility | Untouched |
| App version & identity | `applicationId = "com.aistudio.filesclaw.apxqzy"`, `versionName = "1.5.0"`, `app_name = "Files Claw"` | Round 31 release marker & platform sync rule | `[VERIFIED: app/build.gradle.kts:42,48]` |
| Media3 version & player architecture | Media3 `1.3.1`, raw `ExoPlayer` + `MediaSessionService` | Explicit project rule (Rounds 29–31); no `MediaController` refactor | Untouched |
| Private Safe vault crypto & lock logic | `PrivateSafeVault*`, `PrivateSafePinUi.kt` security logic | High-risk security boundary; avoid regressions | Untouched (read-only audit) |
| TrashVaultPolicy & Clean module | `TrashVaultPolicy`, clean utilities | Explicit project boundary | Untouched |
| Room database schema & migrations | `AppDatabase` (existing schema + Round 30/31 sort migration v31) | Prevent data loss on upgrade | Untouched |
| Global color palette & theme tokens | `ui/theme/Color.kt`, `ui/theme/Theme.kt` | Conflict between `AGENTS.md` orange-free rule and legacy `ClaudeTerracotta` palette — gated by Decision Card `Q-001` | Untouched pending `Q-001` |
| Manifest storage permissions | `AndroidManifest.xml` (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_*`, `MANAGE_EXTERNAL_STORAGE`) | Core offline file-manager contract; Play-policy nuance logged in `Q-004` | Untouched pending `Q-004` |
| Existing `testTag` values & tests | All `Modifier.testTag(...)` strings and all 117 JUnit + 164 Node tests | Never weaken or break existing automated contracts | Preserved |
| `xspreadsheet` bundled vendor files | `app/src/main/assets/xspreadsheet/xspreadsheet.{js,css}` | Third-party bundle; missing sprite logged in `F-003` / `Q-002` | Untouched pending `Q-002` |
