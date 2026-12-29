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
JetBrains markdown (Apache-2.0) · AndroidPdfViewer / pdfium-android (Apache-2.0) ·
Media3 ExoPlayer / Session / UI `1.3.1` (Apache-2.0) ·
**`com.github.anilbeesetti.nextlib:nextlib-media3ext:0.7.1` (GPL-3.0 — FFmpeg audio & video decoders for Media3 1.3.1: H.264, HEVC, VP8, VP9, AC3, EAC3, DTS/DCA, TrueHD, MLP, FLAC, Opus, Vorbis, ALAC, MP3, AAC, AMR, PCM; replaced `org.jellyfin.media3:media3-ffmpeg-decoder`)** ·
`org.videolan.android:libvlc-all:3.6.5` (LGPL-2.1-or-later / GPL components depending on bundled codecs).
Verify each license against the resolved versions before a store release.

Removed in 1.1.0: pdfbox-android, kotlin-csv, fastexcel (writer), kotlinx-serialization.
