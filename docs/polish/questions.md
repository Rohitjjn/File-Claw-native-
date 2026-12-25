# Decision Cards — Questions Awaiting User Approval

Low-risk, unambiguous fixes proceeded immediately; items below require product/policy choice before editing.

---

### `Q-001` — Global Theme Palette Conflict & 4 WCAG 2.2 AA Contrast Failures (`F-001`)
- **Context**: `AGENTS.md` specifies an **orange-free palette** (`Cobalt #2563EB/#60A5FA`, `Emerald #2E7D5B/#4ADE80`, `Crimson #C62828/#F87171`), and every Cobalt/Crimson/Slate token we tested **passes WCAG AA** (`4.91:1`–`14.02:1`). However, `Color.kt`/`Theme.kt` still default to legacy `ClaudeTerracotta` / `ClaudeSoftTomato` / `ClaudeOrangeAccent`, which **fail AA contrast on 4 pairs** (`2.11:1` to `3.65:1`).
- **Options**:
  - **A (Recommended)**: Switch `Color.kt`/`Theme.kt` defaults to the `AGENTS.md` Cobalt / Emerald / Crimson palette (resolves all 4 AA failures + aligns code with project rules).
  - **B**: Keep the warm terracotta brand identity, and darken only the failing foreground/background pairs so all 4 pass `≥ 4.5:1`.
  - **C**: Leave `Color.kt`/`Theme.kt` unchanged for now.

---

### `Q-002` — Missing `xspreadsheet` Toolbar Icon Sprite in Editable CSV Mode (`F-003`)
- **Context**: `app/src/main/assets/xspreadsheet/xspreadsheet.css:851` references `58eaeb4e52248a5c75936c6f4c33a370.svg`, which is missing from `assets/xspreadsheet/`. `CsvPreview` enables `showToolbar: true` when `editable == true`, so toolbar icons render blank/missing.
- **Options**:
  - **A (Recommended)**: Obtain and vendor the original matching `xspreadsheet` SVG sprite into `app/src/main/assets/xspreadsheet/` (with license notice).
  - **B**: Disable `showToolbar` in `CsvPreview` and provide crisp native Compose undo/redo/save actions above the WebView.
  - **C**: Leave `xspreadsheet` untouched (CSV editing remains cell-tap only with invisible toolbar glyphs).

---

### `Q-003` — UI String Localization Extraction Scope (`F-006`)
- **Context**: `app/src/main/res/values/strings.xml` contains only `app_name` (`Files Claw`). All other UI copy is hardcoded English in Kotlin.
- **Options**:
  - **A (Recommended for now)**: Keep hardcoded English strings (as required by project ground rules: "UI copy must remain English") and plan `strings.xml` extraction as a dedicated future phase if multi-language support is planned.
  - **B**: Approve a phased extraction of `strings.xml` starting with shared chrome and error messages.

---

### `Q-004` — Storage Permissions & Google Play Distribution Target (`F-007`)
- **Context**: `AndroidManifest.xml` declares `MANAGE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_AUDIO`, and `READ_EXTERNAL_STORAGE`. This is standard for a sideloaded all-files manager, but Google Play restricts `MANAGE_EXTERNAL_STORAGE` and broad media permissions unless justified under core-functionality policy.
- **Options**:
  - **A (Recommended for sideloaded / APK distribution)**: Keep current permissions intact; prepare a Play Core Functionality declaration only if publishing to Google Play.
  - **B**: Scope media flows to Android Photo Picker / SAF (changes product UX for browsing all device files).

---

### `Q-005` — Workspace Version Control (No `.git` Directory) (`F-009`)
- **Context**: This container snapshot has no `.git/` directory (`fatal: not a git repository`). No commits, branches, or PR URLs exist or were created.
- **Options**:
  - **A**: Keep working as a snapshot workspace and sync changes via project export / GitHub push outside this turn.
  - **B**: Explicitly instruct us to run `git init` and initialize a baseline commit locally.
