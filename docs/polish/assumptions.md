# Assumptions — File Claw Native Restoration Pass

| ID | Assumption | Basis / Evidence | Impact If Wrong |
|---|---|---|---|
| `A-001` | This restoration pass operates in **RESTORATION** mode (no unapproved rebrand, no new dependencies, no architecture rewrite). | User brief `<mission>` + `AGENTS.md` | N/A — explicitly mandated. |
| `A-002` | Removing `.size(< 48.dp)` on `IconButton` modifiers in spacious headers, modal headers, and flexible `Row` search bars will not clip on phones, while preserving the inner `Icon` visual size. | `[VERIFIED: view_file]` on each edited site; `[UNVERIFIED: pixel layout without emulator]` | Minor extra horizontal/vertical padding around those icons; verify on device. |
| `A-003` | Replacing `e.printStackTrace()` and silent backup `catch (_: Exception) {}` with `android.util.Log.w` preserves all runtime control flow while improving crash/failure observability. | `[VERIFIED: view_file]` — no return value or thrown exception changes. | None expected; `unitTests.isReturnDefaultValues = true` handles `android.util.Log` on JVM unit tests. |
| `A-004` | `versionName = "1.5.0"` from Round 31 should remain untouched so the installed APK remains distinguishable on device. | `[VERIFIED: app/build.gradle.kts:48]` | N/A. |
| `A-005` | Missing `.git` in the container is an environment artifact; `git init` must NOT be run automatically. | Environment probe + safe restoration posture | N/A. |
