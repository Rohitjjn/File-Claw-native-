# Parking Lot — Valid Future Improvements (Out of Scope for Restoration)

These items are **not defects** requiring immediate rollback or blocking release, or are too broad for a surgical restoration pass.

1. **Modularize oversized files (`F-008`)**: Top 10 `.kt` files exceed 1,680 lines each (`FileManagerFolderAndMediaViews.kt` = 3,675 lines, `FileManagerRepository.kt` = 3,235, `FileManagerWorkspace.kt` = 3,195, `FileManagerDialogs.kt` = 3,113, `HomeScreen.kt` = 2,350). Splitting cleanly belongs in a dedicated refactoring sprint.
2. **Consolidate raw `Color(0x...)` literals (`F-008`)**: `440` raw color literals in `ui/` (largest non-vector files: `FileManagerDashboard.kt` 48, `PlayerThemeTokens.kt` 40, `PrivateSafePinUi.kt` 14, `FileManagerDialogs.kt` 13, `AppearanceBottomSheet.kt` 13). Best done alongside `Q-001` theme resolution.
3. **Add visible copy affordance / TalkBack action on `FilePropertiesBottomSheet.kt:611`**: `PropertyKeyValueRow` currently copies on `onLongClick` only with empty `onClick = {}`. Adding a custom `onClickLabel` or trailing subtle copy icon improves discoverability.
4. **Extract `strings.xml` (`F-006` / `Q-003`)**: Currently only `app_name` is in `strings.xml`.
5. **Add `xspreadsheet` toolbar regression check (`F-003` / `Q-002`)**: Once the missing sprite or native Compose toolbar choice is finalized, verify editable CSV toolbar icons on device.
6. **Verify `IconButton` touch targets on crowded surfaces (`F-002` quarantined subset)**: Review the remaining 35 `< 48.dp` `IconButton`s with live emulator layout screenshots on a 360dp phone.
7. **Individual CI runs for `lintDebug`, `detekt`, and `jacocoCoreVerify`**: Split heavy Gradle tasks so each completes cleanly inside container/CI budgets (currently `detekt` has `ignoreFailures = true`).
8. **Review remaining guarded `!!` operators (`F-005`)**: Opportunistically replace with `?.let` / local `val` whenever modifying `PrivateSafePinUi.kt`, `FileTransferExecutor.kt`, `FormatDetector.kt`, `PresentationSlideExtractor.kt`, `PlayerController.kt`, `DocxPreviewScreen.kt`, `PlayerDynamicTheme.kt`, `VideoOverlays.kt`, `UniversalViewers.kt`, `FileManagerDialogs.kt`.
