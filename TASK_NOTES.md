# Round 9 — Task Notes

## Task 1 — Fix Clean Screen Opening Crash
- **Files changed:**
  - `app/src/main/java/com/example/ui/mascot/MascotView.kt`: Added `onRenderProcessGone` on `WebViewClient` (cleans up JS bridge, destroys WebView, sets `webGlFailed = true`, returns `true`), wrapped `AndroidView` factory construction, WebView lifecycle pause/resume, and all `evaluateJavascript` calls in `runCatching`, guarded fallback drawable lookup with `ContextCompat.getDrawable`, and sanitized `NaN`/`Infinity`/negative numeric inputs in `CleanMascotStateMachine.evaluate()`.
  - `app/src/main/java/com/example/ui/filemanager/CleanHubScreen.kt`: Wrapped `mascotStateMachine.evaluate(mascotInput)` in `runCatching`, throttled root `pointerInput` so pointer events do not spam recompositions every frame, and passed `fillLevel = usedFraction` to Clean hero illustrations.
  - `app/src/main/java/com/example/FileClawApp.kt`: Added a debug-only (`BuildConfig.DEBUG`) `UncaughtExceptionHandler` guarded by `AtomicBoolean` logging under tag `"CleanCrash"`.
- **Assumptions:** WebGL renderer process crash in WebView on device was killing the app process on API 26+ when `onRenderProcessGone` was unhandled; static Compose Canvas fallback takes over seamlessly if WebGL fails.

## Task 2 — Delete Confirmation Dialog & Selection More Menu
- **Files changed:**
  - `app/src/main/java/com/example/ui/filemanager/FileManagerDialogs.kt`: Removed the destructive red `"Forever"` button in `DeleteConfirmDialog` when `!alreadyInTrashOrSafe` and updated prompt copy to `"Move $itemCount $itemLabel to Recently deleted? You can restore them later."`. Moved `"Open with"` to the top of the Selection `"More"` `DropdownMenu` ahead of `"Copy"`.
- **Assumptions:** Permanent delete (`deleteForever`) remains active inside Recently Deleted / Private Safe where `alreadyInTrashOrSafe == true`.

## Task 3 — Private Safe Clean-Up & Security-Question PIN Recovery
- **Files changed:**
  - `app/src/main/java/com/example/core/filemanager/PrivateVaultSecurity.kt`: Added salted SHA-256 security question storage (`PRESET_SECURITY_QUESTIONS` + custom question support), trimmed case-insensitive verification, and `resetPinWithSecurityAnswer()` with 5-attempt 60-second cooldown while preserving vault encryption keys and existing `verifyPin()` 30s lockout tests.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt`: Added optional `headerTrailingActions` slot to `FileManagerSubHeader`.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt`: Removed the `"Unlocked · AES-256-GCM"` strip, placed Biometric toggle and Lock actions as tonal 48dp icon buttons in the header bar, preserved the final-10s inactivity countdown pill, raised the `"+ Add files"` FAB above the navigation bar, and triggered a one-time migration prompt (`SetSecurityQuestionDialog`) for existing PIN holders lacking a security question.
  - `app/src/main/java/com/example/ui/filemanager/PrivateSafePinUi.kt`: Removed the `"AES-256-GCM File Encryption"` badge, added security-question onboarding (`PinStage.SETUP_SECURITY_QUESTION`) and `"Forgot PIN?"` recovery dialog (`ForgotPinRecoveryDialog`).
- **Assumptions:** Existing encrypted vault entries use AndroidKeyStore-wrapped `AES-256-GCM` DEKs independent of the user PIN, so resetting a forgotten PIN keeps all existing vault files decryptable.

## Task 4 — 3D Module Rework (`smiley` & `bin`)
- **Files changed:**
  - `app/src/main/assets/mascot3d/mascot.js`: Added `'smiley'` scene (single `#FFD966` rounded emoji head only with `#1F2937` eyes/mouth/brows, neutral/typing tracking, `error_shake` frown+shake, `unlocked` `^^` bounce, `sleepy` closed eyelids+head tilt+`Zzz`) and `'bin'` scene (Cobalt Blue + Gunmetal cylindrical dustbin with hinged lid, emerald recycle emblem, 12 crumpled paper balls driven by `fill` `0.0–1.0`, scanning swirl, joyful paper fly-out + lid flip + sparkles, proud open lid + sparkles, worried overflow wobble, sleepy dim + `Zzz`). Kept legacy scenes `'clawy'` and `'guardian'` intact.
  - `app/src/main/java/com/example/ui/mascot/MascotView.kt`: Added `MascotScene.SMILEY` and `MascotScene.BIN`, `fillLevel` query param + `MascotBridge.setFillLevel(...)` bridge sync, mapped `isLockedOut` in `fromSafePinState` to `MascotEmotion.SLEEPY`, and drew orange-free `MascotStaticCanvasFallback` variants for `SMILEY` and `BIN`.
  - `app/src/main/java/com/example/ui/filemanager/CleanVectors.kt`: Switched Clean hero mascot to `MascotScene.BIN` with `fillLevel`, and replaced deprecated `Icons.Outlined.InsertDriveFile` with `Icons.AutoMirrored.Outlined.InsertDriveFile`.
- **Assumptions:** Pinned `three.module.min.js` (r160, 670,681 bytes) and strict offline CSP in `index.html` remain unmodified.

## Repo Hygiene & Tests
- **Files changed / added / removed:**
  - Removed unused AI Studio leftover `public/` directory at repo root.
  - Added `.gitignore` (ignoring `.gradle/` and build outputs; no `.git/` directory exists in this workspace snapshot).
  - Updated `app/src/test/java/com/example/ui/mascot/MascotLogicTest.kt` and `app/src/test/java/com/example/core/filemanager/PrivateVaultSecurityTest.kt` covering `SMILEY`/`BIN` scenes, `SLEEPY` lockout mapping, invalid input resilience, security question setup/normalization, 60s lockout, and post-recovery vault decryption.
