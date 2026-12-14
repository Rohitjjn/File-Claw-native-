# Security Audit & Boundaries

## Implemented Controls

1. **Archive Safety (`ArchiveLimits`, `ArchivePaths`, `ArchiveActionHelper`, `PathGuard`):**
   - Bounded entry counts, per-entry inflated byte caps, compression-ratio guards against zip bombs, traversal (`..` / absolute path) rejection, and collision-safe unique output naming.
2. **Atomic File Writes (`AtomicFileWriter`):**
   - Editable text/CSV/ZIP entry updates write to a temporary file, flush/fsync, and atomically rename, refusing truncated/converted read-only views.
3. **Private Safe Vault (`PrivateVaultSecurity`):**
   - Per-file AES-256-GCM encryption via AndroidKeyStore-wrapped DEKs, salted SHA-256 PIN + security-question recovery hashes, and enforced attempt cooldowns (`30s` on PIN lockout, `60s` on security-question recovery lockout).
4. **WebView & Network Isolation:**
   - App manifest declares no `INTERNET` permission.
   - Local viewers (`PDF.js`, `DOCX`, `Markdown`, `HTML`, `Mascot 3D`) load bundled assets strictly via `WebViewAssetLoader` with restricted navigation, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`, and strict offline CSP (`connect-src 'none'`, `base-uri 'none'`, `form-action 'none'` in `mascot3d/index.html`).
5. **External Intake & Sharing:**
   - `allowBackup = false`; `FileProvider` exposes scoped directories only (no `<root-path>`).
   - System APK sharing copies APKs to scoped `cacheDir/shared_apks` before `FileProvider` URI grant (`FLAG_GRANT_READ_URI_PERMISSION`); no `QUERY_ALL_PACKAGES` permission is requested.
6. **Offline Asset Integrity:**
   - `:app:fetchThree` verifies `three.module.min.js` against its pinned SHA-256 checksum at build time.
7. **SQLite & XML Hardening:**
   - Untrusted SQLite databases open read-only with quoted identifiers (`SqlIdentifier`) and generated `SELECT` queries only. XML parsers for ODF/EPUB/DOCX disable DTDs and external entities.

## Open / Device-Dependent Notes

- `MANAGE_EXTERNAL_STORAGE` remains optional for `"Open with"` and used for full-storage browsing/search.
- Dynamic fuzzing, heap profiling on hostile archives/documents, and runtime WebView boundary checks require a physical device or emulator.
