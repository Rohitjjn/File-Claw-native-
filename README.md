# File Claw Native

Offline-first Android file manager and universal document viewer built with Kotlin, Jetpack Compose, Material 3, and Room.

## Features

- **Universal Offline Viewer**: Supports PDF (bundled PDF.js), DOCX, PPTX, CSV/TSV/XLS/XLSX spreadsheets, Markdown, HTML, code/text, EPUB, RTF/ODF, SVG, SQLite, fonts, 3D meshes (`STL`/`OBJ`), images (deep zoom), and archives (`ZIP`/`7Z`/`TAR`).
- **File Manager**: Browse internal storage and SD cards, 6 media/document categories (Images, Videos, Audio, Documents, APKs, Archives), search index, batch copy/move/extract/compress/share, Recently Deleted (Trash) with restore, and Private Safe (AES-256-GCM vault with PIN + biometric + security-question recovery).
- **Clean Hub**: Smart storage sweep (APKs, large files, duplicates, downloads, empty folders, cache) with an offline 3D mascot (`three.js` r160 over `WebViewAssetLoader` + Canvas fallback).

## Documentation

- [`AGENTS.md`](AGENTS.md) — Engineering workflow and project constraints
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Package layout, opener pipeline, and safety boundaries
- [`docs/BUILD_GUIDE.md`](docs/BUILD_GUIDE.md) — Build, verification, signing, and CI release workflow
- [`docs/TESTING_STRATEGY.md`](docs/TESTING_STRATEGY.md) — Test layers, evidence rules, and regression policy
- [`docs/SECURITY_AUDIT.md`](docs/SECURITY_AUDIT.md) — Security controls and static review status
- [`docs/CHANGELOG.md`](docs/CHANGELOG.md) — Release and round change history
- [`docs/VIBE_CODING_PLAYBOOK.md`](docs/VIBE_CODING_PLAYBOOK.md) — AI-assisted engineering playbook for this repo
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — Bundled JS/font/library notices

## Build & Verify

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
```

See [`docs/BUILD_GUIDE.md`](docs/BUILD_GUIDE.md) for signing configuration (`debug.keystore.base64` / `FILECLAW_*`), JaCoCo core coverage verification, and GitHub Actions release builds.
