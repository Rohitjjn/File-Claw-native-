# Skills Inventory — File Claw Native Restoration Pass

Source library cloned to `/tmp/agent-skills` from `https://github.com/Rohitjjn/agent-skills.git` (kept outside the Android workspace; not committed). `[VERIFIED: ls /tmp/agent-skills/skills]`

## Active Skills Loaded for This Pass

| Skill | Origin | Mode / Role | Status |
|---|---|---|---|
| `creative-product-studio` | `/tmp/agent-skills/skills/creative-product-studio` | Primary QA & Polish methodology in **RESTORATION** mode (no brand invention/redesign without Decision Card approval). Scripts used: `contrast_check.py`, `check_assets.py`. | `[VERIFIED: read SKILL.md + ran scripts]` |
| `design-guidelines` | `/skills/system_skills/design_guidelines` | Jetpack Compose / Material 3 UI consistency, 48.dp touch targets, adaptive layouts. | `[VERIFIED: read SKILL.md]` |
| `securecoder-persona` | `/skills/system_skills/securecoder_persona` | Baseline security hygiene (WebView JS bridges, path safety, secret hygiene, exception handling). | `[VERIFIED: read SKILL.md]` |

## Full External Skill Library Inventory (22 skills in `/tmp/agent-skills/skills/`)

| # | Skill | Relevant to This Pass? | Rationale |
|---|---|---|---|
| 1 | `academy-guide` | No | Learning guide authoring, unrelated to Android restoration. |
| 2 | `algorithmic-art` | No | Generative canvas art, not requested. |
| 3 | `brand-guidelines` | Deferred | Restoration mode forbids rebranding; relevant only if user requests a brand refresh after `Q-001`. |
| 4 | `canvas-design` | No | Static poster/graphic design, not requested. |
| 5 | `claude-api` | No | App is offline-first with no LLM/API features (`AndroidManifest.xml` has no `INTERNET` permission). |
| 6 | `creative-product-studio` | **Yes (Primary)** | Applied in Restoration mode; contrast and asset scripts actively executed. |
| 7 | `discernment-nudge` | Advisory | Reinforces honest, evidence-labeled reporting without false certainty. |
| 8 | `doc-coauthoring` | No | General doc collaboration workflow, not needed here. |
| 9 | `docx` | Advisory | App includes a DOCX viewer (`tools/docx-tests/`); existing Node contract tests remain authoritative. |
| 10 | `exact-direction-roadmap` | No | Product roadmap creation, out of scope for restoration. |
| 11 | `frontend-design` | No | Web frontend design; this is native Android/Compose. |
| 12 | `internal-comms` | No | Internal comms templates, not applicable. |
| 13 | `mcp-builder` | No | MCP server construction, not applicable. |
| 14 | `pdf` | Advisory | App includes offline PDF viewer/search/print; existing tests verify contracts. |
| 15 | `pptx` | Advisory | App includes native PPTX deck viewer; not modified in this pass. |
| 16 | `skill-creator` | No | Skill authoring tool, not applicable. |
| 17 | `slack-gif-creator` | No | GIF asset generation, not applicable. |
| 18 | `theme-factory` | No | Theme presets; changing global theme requires `Q-001` approval first. |
| 19 | `unicode-art-creator` | No | Decorative ASCII/Unicode art, not applicable. |
| 20 | `web-artifacts-builder` | No | Web React artifacts, not applicable. |
| 21 | `webapp-testing` | No | Playwright web testing; no web runtime or Playwright available. |
| 22 | `xlsx` | Advisory | App includes CSV/spreadsheet preview via `xspreadsheet` (`F-003` / `Q-002`). |

## Pre-existing Workspace Skills (`.agents/skills/`)

23 pre-existing skill directories were detected in `.agents/skills/` (including `karpathy-guidelines`, Compose guidelines, `systematic-debugging`, `test-driven-development`, and `verification-before-completion`). `[VERIFIED: prior directory listing]`
