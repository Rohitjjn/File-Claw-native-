# Environment Capabilities & Honest Degradation Matrix

Every verification claim in `/docs/polish/` is bounded by the actual tools available in this cloud Android build container. `[VERIFIED: shell probe]`

| Capability | Available? | Evidence / Exact Status | Substitute Used |
|---|---|---|---|
| Kotlin / Gradle JVM compilation & unit tests | **YES** | `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` | Primary verification gate (`671` JUnit tests + APK build). |
| Node.js contract test suite | **YES** | `node --test tools/docx-tests/*.test.cjs` | Verifies DOCX rendering JS contracts (`164/164` tests). |
| Python 3 audit scripts | **YES** | `contrast_check.py`, `check_assets.py` from `/tmp/agent-skills/skills/creative-product-studio/scripts/` | Real WCAG 2.2 AA math + asset reference scanning. |
| SHA-256 / file integrity tools | **YES** | `sha256sum app/src/main/assets/mascot3d/three.module.min.js` | Guards `AGENTS.md` pinned asset integrity. |
| `git` repository (`.git/`) | **NO** | `fatal: not a git repository (or any of the parent directories): .git` | Do NOT run `git init`, do NOT invent commits/branches/PRs. Track changes explicitly in `/docs/polish/progress.md` and `TASK_NOTES.md`. |
| Android Emulator / Device / `adb` | **NO** | No emulator or connected device in container; `adb` usage is forbidden by environment rules. | Visual rendering, gesture feel, WebView JS execution, MediaStore queries on real Android, and TalkBack focus order remain `[UNVERIFIED: no emulator/device]`. |
| Android Lint / JaCoCo combined run | **TIMED OUT** | Combined `./gradlew :app:lintDebug :app:jacocoCoreVerify --console=plain` hit HTTP 504 after 5 min. | `[UNVERIFIED: combined run timed out]`. Tracked honestly; never marked PASS. |
| `rg` (ripgrep) | **NO** | Binary absent. | `grep -rn` and `python3` AST-like scanners. |
| `semgrep` / `ast-grep` | **NO** | `semgrep` absent; `/usr/bin/sg` is Linux `newgrp`, not `ast-grep`. | Targeted `grep` / Python security & anti-pattern sweeps. |
| Playwright / Lighthouse / axe-core | **NO** | Not installed; this is a native Android app, not a web server. | Native Compose static touch-target & contentDescription sweeps + `contrast_check.py`. |

## Honest Boundaries

- No fake screenshots, fake Lighthouse/axe scores, fake branches, fake commits, or fake PR URLs are emitted anywhere in `/docs/polish/`.
- Any runtime-only check (actual rendered pixel spacing on 360dp phones, real TalkBack traversal, real Media3 codec fallback on hardware decoders, real editable CSV toolbar icon display) is labeled `[UNVERIFIED: requires on-device/emulator testing]`.
