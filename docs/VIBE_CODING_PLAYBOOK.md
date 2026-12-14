# Vibe Coding Playbook — File Claw Native

Practical rules learned across Rounds 1–13 for shipping fast without breaking a complex Android + Compose codebase.

## 1. Keep Deterministic Logic in Pure Kotlin
- Put state machines (`CleanMascotStateMachine`, `TrashShatterStateMachine`), sort/grouping rules (`RecentDeviceFilesHelper`), icon registries (`FileTypeIconPaletteRegistry`), and policies (`PermanentDeleteDialogPolicy`, `SystemAppsPolicy`) in pure Kotlin objects/classes with zero Android framework calls.
- Pass `elapsedMs` or fake clocks rather than calling `SystemClock` inside animation math so JVM tests verify every frame/phase deterministically.

## 2. Inspect Actual Source Before Touching Files
- Never guess file locations or UI states from prompts or old docs (e.g., `PhotoAlbumsView` lives in `FileManagerBrowserViews.kt`, not `FileManagerFolderAndMediaViews.kt`).
- Check every call site (`grep`) before deleting or renaming helpers, especially shared dialogs and `MainViewModel` actions.

## 3. Reuse Before Creating New Modals
- Shared workflows (`FolderDestinationPickerDialog`, `ArchiveExtractionProgressDialog`) keep UX consistent and prevent diverging SAF/permission/error paths. Prefer extending an existing picker with a context-aware quick root (`"Parent folder"`) over introducing a second bespoke bottom sheet.

## 4. Respect Non-Negotiable Visual & Asset Guardrails
- Enforce the orange-free palette (`Cobalt`, `Emerald`, `Crimson`, neutral slate/gunmetal) across custom Canvas artwork, file badges, and Material 3 surfaces; verify via `grep` and contrast scripts.
- Never alter `three.module.min.js`, `index.html` CSP, `signingConfigs`, or unrelated viewers while working in another module.

## 5. Run Repo Hygiene & Full Verification Every Round
- Delete temporary clones/artifacts/build logs (`public/`, `build.log`, `.agents/` temp skills) before committing.
- Verify offline asset SHA-256 (`fetchThree`), full JVM unit tests (`:app:testDebugUnitTest`), and APK compilation (`:app:assembleDebug`).
- Record honestly in `TASK_NOTES.md` what ran on JVM vs what still requires physical-device/emulator inspection.
