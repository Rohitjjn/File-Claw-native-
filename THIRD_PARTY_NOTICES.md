# Third-party notices

## Bundled in `app/src/main/assets/`
| Library | Version | License | Verified from |
|---|---|---|---|
| JSZip | 3.10.2 | MIT **or** GPLv3-or-later (dual) | `app/src/main/assets/docx_viewer/JSZIP_LICENSE` |
| docx-preview | 0.4.1 | Apache-2.0 | `app/src/main/assets/docx_viewer/DOCX_PREVIEW_LICENSE` |
| pptx-preview | not stated in file | upstream: MIT (**verify**) | no license text shipped in the bundle |
| x-spreadsheet | not stated in file | upstream: MIT (**verify**) | no license text shipped in the bundle |
| PDF.js | 4.10.38 | Apache-2.0 | `app/src/main/assets/pdfjs/LICENSE` |
| Adobe CMaps | bundled with PDF.js 4.10.38 | BSD-style license in the bundle | `app/src/main/assets/pdfjs/cmaps/LICENSE` |
| PDFium/Foxit standard fonts | bundled with PDF.js 4.10.38 | BSD-style license in the bundle | `app/src/main/assets/pdfjs/standard_fonts/LICENSE_FOXIT` |
| Liberation Sans fonts | bundled with PDF.js 4.10.38 | SIL Open Font License 1.1 | `app/src/main/assets/pdfjs/standard_fonts/LICENSE_LIBERATION` |

## Gradle dependencies (see `gradle/libs.versions.toml`)
AndroidX / Jetpack Compose / Room / WorkManager / Navigation / WebKit `androidx.webkit:webkit:1.12.1` (Apache-2.0) · Coil (Apache-2.0) · telephoto (Apache-2.0) ·
Apache Commons Compress (Apache-2.0) · XZ for Java (public domain / 0BSD) · zip4j (Apache-2.0) · fastexcel (Apache-2.0) ·
JetBrains markdown (Apache-2.0) · AndroidPdfViewer / pdfium-android (Apache-2.0).
Verify each license against the resolved versions before a store release.

Removed in 1.1.0: pdfbox-android, kotlin-csv, fastexcel (writer), kotlinx-serialization.

## Offline-rendered 3D assets (`app/src/main/res/drawable-nodpi/clean_3d_*`, `safe_3d_guardian*`)

The Clean and Private Safe 3D illustration assets were rendered offline during development (not bundled as runtime 3D/WebView dependencies in the APK).
The source scenes were authored for this project and rendered with:

| Tool | Version | License | Source |
|---|---|---|---|
| three (Three.js) | 0.170.0 | MIT | https://github.com/mrdoob/three.js (npm package `three@0.170.0`) |
| @napi-rs/canvas | 0.1.65 | MIT | https://github.com/Brooooooklyn/canvas (npm package `@napi-rs/canvas@0.1.65`) |

No Kenney/Poly Haven/Poly Pizza/third-party 3D model files were bundled; the shipped WebP frames/posters are project-generated renders.
