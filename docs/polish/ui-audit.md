# UI & Accessibility Audit — File Claw Native

Scope: Static Compose / Material 3 token, contrast, touch-target, and asset audit. Rendered pixel layout, TalkBack traversal, and font scaling remain `[UNVERIFIED: no emulator/device]`.

## 1. WCAG 2.2 AA Contrast Audit (`creative-product-studio/scripts/contrast_check.py pair`)

| Pair / Token Role | Foreground | Background | Ratio | AA Normal (4.5:1) | AA Large (3.0:1) | Status |
|---|---|---|---:|---|---|---|
| Light/Dark `onPrimary` on `ClaudeTerracotta` | `#FFFFFF` | `#CC785C` | **3.28:1** | FAIL | pass | **F-001 (Q-001)** |
| Light `primary` text/links on `ClaudeAlabaster` | `#CC785C` | `#FAF9F5` | **3.11:1** | FAIL | pass | **F-001 (Q-001)** |
| Dark `onSecondary` on `ClaudeOrangeAccent` | `#FFFFFF` | `#E8A55A` | **2.11:1** | FAIL | FAIL | **F-001 (Q-001)** |
| Light `onSecondary` on `ClaudeSoftTomato` | `#141413` | `#A9583E` | **3.65:1** | FAIL | pass | **F-001 (Q-001)** |
| Light `onBackground` on `ClaudeAlabaster` | `#141413` | `#FAF9F5` | 17.50:1 | pass | pass | OK (AAA) |
| Dark `onBackground` on `ClaudeCharcoal` | `#F5F4EE` | `#141413` | 16.73:1 | pass | pass | OK (AAA) |
| `AGENTS.md` Cobalt primary button | `#FFFFFF` | `#2563EB` | 5.17:1 | pass | pass | OK (AA) |
| `AGENTS.md` Cobalt link on Alabaster | `#2563EB` | `#FAF9F5` | 4.91:1 | pass | pass | OK (AA) |
| `AGENTS.md` Cobalt dark link on Charcoal | `#60A5FA` | `#141413` | 7.25:1 | pass | pass | OK (AAA) |
| `AGENTS.md` Crimson error on Alabaster | `#C62828` | `#FAF9F5` | 5.34:1 | pass | pass | OK (AA) |
| Video `DangerRed` on `SheetBase` | `#F87171` | `#141923` | 6.36:1 | pass | pass | OK (AA) |
| Video `SheetMuted` on `SheetBase` | `#94A3B8` | `#141923` | 6.86:1 | pass | pass | OK (AA) |
| Video `SheetMuted` on `SheetRaised` | `#94A3B8` | `#1E2533` | 5.99:1 | pass | pass | OK (AA) |
| Video `SheetInk` on `SheetRaised` | `#F1F5F9` | `#1E2533` | 14.02:1 | pass | pass | OK (AAA) |

`[VERIFIED: contrast_check.py pair]` — Notice that migrating the legacy terracotta/orange theme tokens to the `AGENTS.md` Cobalt/Emerald/Crimson palette would simultaneously resolve all 4 AA failures and remove the doc/code conflict, pending user confirmation on `Q-001`.

## 2. Raw Color Literal Drift (`ui/`)

Total occurrences of `Color(0x[0-9A-Fa-f]{6,8})` inside `app/src/main/java/com/example/ui/`: **440**. `[VERIFIED: grep -roh]`

Top 10 files:
1. `CleanVectors.kt`: 68
2. `FileManagerDashboard.kt`: 48
3. `PlayerThemeTokens.kt`: 40
4. `RealisticFileIcon.kt`: 24
5. `MascotView.kt`: 19
6. `Color.kt`: 15 (expected palette source)
7. `PrivateSafePinUi.kt`: 14
8. `FileManagerDialogs.kt`: 13
9. `AppearanceBottomSheet.kt`: 13
10. `PptxNativeDeckViewer.kt`: 12

## 3. Touch Target Audit (`IconButton` with `.size/.width/.height(< 48.dp)`)

Exact parser result: **49** `IconButton`s constrain their outer modifier below `48.dp`. `[VERIFIED: Python paren-balanced parser]`

- Note: `PlayerSheetsAndModals.kt:258, 837, 964` are **already compliant** (unrestricted `IconButton` wrapping a `34.dp` decorative `Box` circle).
- **Safe low-risk subset targeted in this pass** (headers, bottom sheets, search rows with spare space where removing `.size(< 48.dp)` leaves inner `Icon` visually identical):
  - `PreviewFindBar.kt:98, 159, 162` (row has flexible text field / trailing actions)
  - `AppearanceBottomSheet.kt:213` (sheet header close button)
  - `DocumentOutlineBottomSheet.kt:300` (search clear icon inside sheet)
  - `FilePropertiesBottomSheet.kt:415, 680` (copy buttons on path/hash rows)
  - `HomeScreen.kt:1250, 1258` (top header Search & Import icons)
  - `SearchScreen.kt:115, 180` (top bar Back & Clear buttons)
  - `AllFilesScreen.kt:137, 163` (batch delete & close search buttons)
  - `FileManagerDashboard.kt:1541` (storage breakdown modal close button)
- **Deferred / Quarantined** (compact trays, dense tree rows, or large 1,700–3,600 line files where changing heights could clip or wrap on 360dp devices without emulator verification): `PreviewFloatingTray.kt:266`, `AppearanceBottomSheet.kt:336,364,428,453`, `FileTreeComponent.kt:277`, `ArchiveAndImagePreviews.kt:381,559`, remaining dense list/grid icon buttons in `AllFilesScreen.kt`, `HomeScreen.kt`, `SearchScreen.kt`, `RecentHistoryComponents.kt`, `FileManagerDialogs.kt`, `FileManagerBrowserViews.kt`, `FileManagerFolderAndMediaViews.kt`, `FileManagerWorkspace.kt`.

## 4. Typography & Assets

- **Local bundled fonts (`app/src/main/res/font/`)**: `inter.ttf`, `jetbrains_mono.ttf`, `newsreader.ttf`. `[VERIFIED: ls]`
- **Broken asset reference**: `app/src/main/assets/xspreadsheet/xspreadsheet.css:851` references missing `58eaeb4e52248a5c75936c6f4c33a370.svg`. `[VERIFIED: check_assets.py]`
- **Localization (`strings.xml`)**: 1 `<string>` entry (`app_name = 'Files Claw'`). `[VERIFIED: grep]`
- **Decorative images (`contentDescription = null`)**: `PlayerDynamicVisuals.kt:96`, `PlayerSheetsAndModals.kt:453` — both genuinely decorative. `[VERIFIED: view_file]`
- **Long-press copy hint**: `FilePropertiesBottomSheet.kt:611` uses `combinedClickable(onClick = {}, onLongClick = { ... onCopy() })` — functional, though adding a visible copy affordance or accessibility action label is parked in `parking-lot.md`.
