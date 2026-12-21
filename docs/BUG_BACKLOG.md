# File Claw Native — Pending Bug Backlog (Deferred Fixes)

> Status date: 2026-12-19 | Baseline commit: `0b43b31` (`feat(presentation,media): enhance presentation table parsing and media thumbnail fallbacks`)
>
> **Decision:** Music player rebuild (Rounds 19–20) proceeds first; these items are deferred to a dedicated stability round immediately after Round 20. Do **not** silently fix or regress any item below during music player rounds.

## Bug Status Table

| # | Bug (user-reported) | Fix attempt (`0b43b31`) | Status |
|---|---|---|---|
| 1 | TXT/MD files preview blank (print/edit fine) | `TextDocumentPreviews.kt` +228 lines, `DocumentPreviewSupport.kt` +22 lines, md-txt contract updated | Fix pushed — **on-device verify pending** |
| 2 | PPT file preview broken | `PresentationSlideExtractor.kt` +470 lines (table parsing), `PptxSlideCanvas` / `SlideGraphicsPainter` updates, `PptxPrintAndSlideshowTest` | Fix pushed — **on-device verify pending** |
| 3 | Heavy scanned PDF (`CET 1st shift Paper.pdf`) load/scroll slow (target: page paint `< 0.5s`) | `PdfFastPathPolicy.kt` (178 lines), `PdfDiskPageCache.kt` (105 lines), `NativePdfFallbackView` +257 lines | Fix pushed — **on-device speed verify pending** |
| 4 | Coil thumbnails fail in file lists | `MediaThumbnailOrIcon.kt` +166 lines, `CoilThumbnailFetchers.kt`, `ThumbnailFallbackPolicyTest` (139 lines) | Fix pushed — **on-device verify pending** |
| 5 | Contract test debt (failing subtests) | All 3 contract `.cjs` files updated (16/16 files, 67/67 subtests passing) | Fix pushed — keep 100% green |
| 6 | Audio Round 21 defects (EQ-back reset, exit pause, session prefs, media notification w/ artwork, device-wide smart queue, artwork-driven UI) | Round 21 (`PlayerEntryPolicy`, `PlaybackNotificationProvider`, `DeviceQueueOrderPolicy`, `PlayerDynamicTheme`/`Visuals`) | Round 22 hotfix applied — **on-device verify pending** |
| 7 | Round 21-defects (POST_NOTIFICATIONS at playback start, FGS stop crash, system-back pause, mid-play replaceMediaItem stutter, tmp junk) | Round 22 (`NotificationPermissionPolicy`, `ACTION_STOP_SERVICE`, unconditional `BackHandler`, pre-prepare artwork attach) | Fix pushed — **on-device verify pending** |
| 8 | Video Player Part 2 (deep PiP background polish, PiP RemoteAction transport controls, codec/buffer optimization, extended container metadata in Properties) | Round 23 Part 1 shipped `EditorialVideoPlayerScreen` + basic `enterPictureInPictureMode` + lightweight Properties dialog | Round 24 Part 2 shipped — **on-device verify pending** |
| 9 | Deferred video enhancements (subtitle charset/encoding fallback selector, live playback stats/codec HUD overlay, PiP double-tap expand tuning) | Intentionally out of Round 24 final video scope | Deferred to future backlog |

## Re-test Checklist (Stability Round, On-Device QA)

1. Open `.txt` and `.md` files → styled preview renders immediately (headings, code, lists); print output intact.
2. Open `.ppt` / `.pptx` (standard, code-generated, table slides) → real slide visuals, not a text dump.
3. Open `CET 1st shift Paper.pdf` → fast first-page paint, smooth scroll (`< 0.5s` feel per page), faster second open via disk cache.
4. Scroll Photo/Video grids and albums → thumbnails never stay blank or stuck; instant after app restart.
5. Verify Round 18/19 `TASK_NOTES.md` verification counts (JVM unit tests + Node contract suites green).

## Carried-Over Items

- PPTX Present mode: verify auto-advance default `5s` behavior and `SENSOR_LANDSCAPE` rotation state preservation on device.
- On-device visual QA of Round 16–18 features (autoplay countdown, rotate lock, visual print output).
- Capture `PDF_PERF`, `TXT_PREVIEW`, and `THUMB_DEBUG` logcat traces on device to tune speed.

## Guardrails Going Forward

- Every round runs a mandatory regression sweep so existing features do not break.
- During Music Player Rounds 19–20, do **not** modify these backlog items — only keep them green.
- After Round 20, execute a dedicated stability round: re-test bugs 1–5 on device and root-cause fix any failure.
