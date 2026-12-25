# Decision Log — File Claw Native Restoration Pass

| Date | Decision | Rationale | Alternative Rejected |
|---|---|---|---|
| 2026-12-25 | Apply `creative-product-studio` in **RESTORATION** mode | User brief explicitly says "COMPLETE, don't scale" and "restorer, not a rebuilder". | Full redesign / re-theming without approval. |
| 2026-12-25 | Gate `Color.kt`/`Theme.kt` changes behind `Q-001` | `AGENTS.md` orange-free rule contradicts current `ClaudeTerracotta` palette; changing global colors silently violates restoration guardrails. | Silently overwriting `Color.kt` to Cobalt. |
| 2026-12-25 | Replace naive regex `IconButton` check (`45` hits) with paren-balanced Python parser (`49` exact hits) | Naive grep flagged 3 compliant `PlayerSheetsAndModals.kt` buttons (`34.dp` inner `Box`) and missed 7 multi-line `IconButton(...)` headers. | Fixing or reporting inaccurate regex counts. |
| 2026-12-25 | Fix only the 14 spacious, low-risk `IconButton` touch-target sites and quarantine 35 dense/crowded sites | Without an emulator, changing `28.dp–40.dp` buttons inside dense list cards, floating pills, or stepper rows risks clipping/overflow. | Blindly editing all 49 sites. |
| 2026-12-25 | Replace `MainViewModel.kt:1540` empty backup `catch` and all 10 `printStackTrace()` calls with structured `Log.w` | Improves observability of backup/index/shortcut/share failures with zero behavioral change. | Swallowing errors or surfacing noisy toast popups for cache misses. |
| 2026-12-25 | Harden `VideoQueueRepository.kt:191` (`cached != null && !shouldProbe(...)`) | Eliminates implicit non-null assumption while keeping exact caching behavior. | Rewriting all 28 Kotlin `!!` sites (higher churn, especially in `PrivateSafePinUi.kt`). |
| 2026-12-25 | Do NOT fabricate a replacement SVG for `xspreadsheet.css:851` | Cannot invent third-party assets or delete editable CSV toolbar without user choice (`Q-002`). | Inserting blank/dummy SVG. |
| 2026-12-25 | Mark combined `lintDebug` + `jacocoCoreVerify` as `[UNVERIFIED: HTTP 504 timeout]` | Never claim a timed-out task passed. | Omitting timeout or assuming green. |
