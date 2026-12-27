# Private Pro Document Scanner (Android) — Master Project Context

> **How to use this document:** Copy this entire file (or place it as `PROJECT_CONTEXT.md` / `AGENTS.md` in your repo root) on your main development machine before starting in Android Studio / Antigravity. It contains the full product specification, anti-blur camera strategy, OpenCV filter pipelines, architecture, Play Store 2026 compliance checklist, and a kickoff prompt.

---

## 1. Product Vision & Goals

Build a **personal, 100% offline, watermark-free CamScanner alternative for Android** optimized for sharp full-page document captures and instant PDF sharing, hosted privately for personal use on **Google Play (Internal Testing Track)**.

### Core Requirements
1. **Zero Watermark & Zero Bloat:** Clean PDF and JPEG exports with no branding, no ads, no forced cloud login, and 100% on-device processing.
2. **Full-Frame Sharpness (Anti-Edge-Blur Engine):** Eliminate the common smartphone issue where the center of a document is sharp while the outer edges/corners appear soft or blurry.
3. **Instant CamScanner-Style Enhancements:** Automatic perspective correction (dewarp) plus instant post-capture filters (`Magic Color`, `Auto Enhance`, `Crisp B&W`, `Grayscale Pro`, `Lighten`, `Original`) and manual sliders.
4. **Fast Batch Scanning & PDF Sharing:** Multi-page scanning, page reordering, quality/size presets, and 1-tap share via Android Sharesheet (WhatsApp, Email, Drive, etc.).
5. **Play Store Ready (2026+):** Compliant with Android 16 (`targetSdk = 36`) and **16 KB memory page size** requirements for native libraries.

---

## 2. Recommended Tech Stack (Best Choice: Native Android)

**Why Native Android (Kotlin + Jetpack Compose) over Flutter / Pure ML Kit:**
- Direct **CameraX / Camera2** hardware control for physical lens selection, smooth `1.5x–2.0x` flat-field zoom, focus lock, and high-FPS YUV `ImageAnalysis` without cross-platform bridge lag.
- Direct **OpenCV** native C++/JNI execution for instant filter rendering, shadow removal, perspective dewarp, and 5-zone corner blur detection.
- Built-in Android `PdfDocument` API + `Room` + `FileProvider` with zero third-party licensing or cross-platform plugin breakage.

### Stack Specification
| Layer | Technology | Notes |
| :--- | :--- | :--- |
| **Language & UI** | Kotlin + Jetpack Compose (Material 3) | Edge-to-edge UI, dark/light theme |
| **SDK Targets** | `compileSdk = 36`, `targetSdk = 36`, `minSdk = 33` | Supports Android 13–16; Google Play requires API 36 (Android 16) as of Aug 31, 2026 |
| **Camera** | Jetpack **CameraX** (`1.6.2+` stable) | `camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-compose` (`CameraXViewfinder`) |
| **Computer Vision** | **OpenCV Android** (`org.opencv:opencv:4.13.0` or latest 4.x) | Maven Central AAR; **must verify 16 KB ELF alignment** (see Section 8) |
| **PDF Engine** | Android native `android.graphics.pdf.PdfDocument` | Watermark-free, full DPI & JPEG compression control |
| **Database & Storage** | **Room** + App-private `filesDir` | Store raw warped image + filter settings separately (non-destructive editing) |
| **Async & DI** | Kotlin Coroutines/Flow + Hilt (or Koin) + Coil 3 | OpenCV on `Dispatchers.Default`, Disk/PDF on `Dispatchers.IO` |
| **Sharing / Saving** | `FileProvider` + Android Sharesheet + `MediaStore` | Scoped Storage compliant; no legacy storage permissions |
| **Optional (Phase 3)** | Google ML Kit Text Recognition v2 | Free offline on-device OCR |

---

## 3. Core Pillar 1: Anti-Edge-Blur Capture Engine

### Why Corners Get Blurry on Smartphones
Modern main phone cameras use large sensors with wide apertures (`f/1.7`–`f/1.9`). Holding the phone close to a sheet creates a shallow depth of field and field curvature: the center is sharp, while the corners fall slightly out of focus. Any tilt amplifies this across one side of the page.

### 4-Layer Software Solution (Must Implement)

1. **Flat-Field Smart Zoom (`1.5x` Default / `2x` Option):**
   - On camera startup, default zoom ratio to `1.5x` (configurable toggle `1.0x | 1.5x | 2.0x`, or select physical telephoto lens via Camera2 interop only if its minimum focus distance supports ≤ 25 cm).
   - Slight zoom forces a natural shooting distance of ~35–45 cm from an A4 sheet, dramatically expanding depth of field and using the optically sharpest central glass of the lens.
   - Lock continuous auto-focus (`CONTROL_AF_MODE_CONTINUOUS_PICTURE`) and support tap-to-focus + exposure slider.

2. **Gyroscope/Gravity Flatness Level Indicator (`TiltLevelMonitor`):**
   - Use `Sensor.TYPE_ROTATION_VECTOR` (fallback: `Sensor.TYPE_GRAVITY`) to compute device pitch & roll relative to horizontal/table plane.
   - Render a subtle dual-reticle level bubble in the viewfinder center.
   - Turn green when phone tilt is within `±4°` of parallel to the document plane (can be bypassed when scanning vertical boards/screens).

3. **5-Zone Real-Time Sharpness Check (`BlurAnalyzer` via CameraX `ImageAnalysis`):**
   - Run on the Y (luma) plane of preview frames (throttled to ~6–10 FPS to save battery).
   - Inside the detected document quad (or central 80% frame if no quad yet), sample **5 patches**: `Center`, `Top-Left`, `Top-Right`, `Bottom-Left`, `Bottom-Right`.
   - Compute **Laplacian Variance** (`Imgproc.Laplacian` → `Core.meanStdDev` → `stddev^2`) per zone.
   - Track:
     - `centerSharpness`
     - `minCornerSharpness`
     - `cornerRatio = minCornerSharpness / max(centerSharpness, 1.0)`
   - Live HUD status pill:
     - `Hold steady` (motion / overall blur)
     - `Step slightly back for sharper edges` (when `centerSharpness` is high but `cornerRatio < 0.45`)
     - `Sharp & Ready` (green indicator)
   - **Auto-Capture Toggle:** Automatically snaps when quad is stable for `600ms`, tilt ≤ `5°` (if flat mode), and all 5 zones meet sharpness thresholds.

4. **Post-Capture Edge-Aware Sharpening:**
   - After perspective warp, apply mild noise-safe unsharp masking (`GaussianBlur` + `addWeighted`) calibrated to crisp up fine text strokes without creating white halos. If pre-capture `cornerRatio` indicated softer edges, apply a gentle radial weighting mask so outer margins get a small extra sharpness boost.

---

## 4. Core Pillar 2: Live Edge Detection & Perspective Correction

### Real-Time Quad Detection (`DocumentQuadDetector`)
Run on downscaled frames (~640px max side) in `ImageAnalysis`:
1. Convert to grayscale → light `GaussianBlur(5x5)` or `bilateralFilter`.
2. **Morphological Close** (`MORPH_CLOSE` with rectangular kernel, 2–3 iterations) to erase internal text lines so only page borders remain strong.
3. Run `Canny` edge detection (auto thresholds from median luma) + `dilate` slightly to bridge broken borders.
4. `findContours` (`RETR_EXTERNAL`, `CHAIN_APPROX_SIMPLE`), sort by contour area descending, inspect top 5.
5. Approximate polygon with `approxPolyDP(0.02 * arcLength)`:
   - Accept if `vertices == 4`, `isContourConvex == true`, area ≥ `15%` of frame, and aspect ratio is plausible (`0.4` to `2.5`).
6. **Temporal Smoothing:** Apply Exponential Moving Average (EMA, α ≈ 0.35) to the 4 corner points across consecutive frames so the green overlay polygon glides smoothly without jitter.

### Manual 4-Corner Fine-Tune Screen (`CropCornerScreen`)
- Always allow instant review/adjustment (or skip automatically in batch mode when confidence is high).
- Display 4 draggable corner handles + 4 midpoint edge handles.
- Show a **circular magnifier loupe** offset above the user's thumb while dragging a corner for pixel-accurate alignment.
- Action bar: `Auto Detect`, `Full Image`, `Rotate 90°`, `Confirm`.

### High-Res Perspective Warp (`PerspectiveWarper`)
- Order points deterministically: `[TopLeft, TopRight, BottomRight, BottomLeft]`.
- Calculate target width = `max(dist(TL, TR), dist(BL, BR))` and target height = `max(dist(TL, BL), dist(TR, BR))` (with optional aspect-ratio correction for angled shots).
- Apply `Imgproc.getPerspectiveTransform` + `Imgproc.warpPerspective` with `Imgproc.INTER_CUBIC` on the **full-resolution captured image** (capped at ~3200px long edge to keep memory & PDF size optimal while preserving >250 DPI A4 print sharpness).

---

## 5. Core Pillar 3: CamScanner-Style Instant Enhancement Filters

> **Non-Destructive Rule:** Always persist `warped_raw.jpg` (post-crop, pre-filter) alongside `rendered.jpg` and the filter configuration (`filterType`, `brightness`, `contrast`, `sharpness`). Users can switch filters or tweak sliders at any time without losing quality.

### OpenCV Filter Presets (`DocumentFilters`)

1. **`Original`**
   - Pure dewarped full-color image (no tone changes).

2. **`Auto Enhance` (Recommended Default)**
   - **Illumination Normalization (Shadow Removal):** Split channels or extract L-channel in LAB → apply large-kernel morphological dilation (`dilate` with ~25–35px elliptical kernel, or downscaled `medianBlur` upscaled back) to estimate background lighting → `255 - absdiff(channel, bg)` or `divide(channel, bg, scale=255.0)`.
   - Mild **CLAHE** (`clipLimit = 2.0`, `tileGridSize = 8x8`) on L-channel.
   - Subtle unsharp mask (`amount = 0.5`, `sigma = 1.0`) for razor-sharp letters.

3. **`Magic Color` (CamScanner Signature Look)**
   - Step 1: Run illumination normalization (removes uneven shadows & warm yellow tint).
   - Step 2: Background whitening — stretch upper luminance percentile (e.g., top 15% brightest pixels) cleanly to pure white (`255`) while keeping dark text deep black.
   - Step 3: Boost saturation (`+15–20%` in HSV/LAB) so colored stamps, blue pen signatures, highlights, and logos pop vividly on white paper.
   - Step 4: Crisp unsharp mask (`amount = 0.75`).

4. **`Crisp B&W` (Photocopy / Print Ready)**
   - Step 1: Illumination normalization → Grayscale.
   - Step 2: `Imgproc.adaptiveThreshold` (`ADAPTIVE_THRESH_GAUSSIAN_C`, `blockSize = 21–31`, `C = 10–14`).
   - Step 3: Mild morphological opening/median denoise (3x3) if needed to strip background speckles without breaking thin font strokes.

5. **`Grayscale Pro`**
   - Illumination normalization → Grayscale → CLAHE contrast stretch → light sharpening. Best for documents with grayscale charts, seals, or ID photos.

6. **`Lighten`**
   - Gamma lift (`γ ≈ 0.75`) + gentle shadow lift + auto white balance. Useful for dim lighting or glossy receipts.

### Fine-Tune Controls
- Sliders in bottom sheet: **Brightness** (`-50..+50`), **Contrast** (`0.5..2.0`), **Sharpness** (`0..100`).
- **`Apply to All Pages`** toggle for multi-page batch scans.

> **OpenCV Native Memory Discipline:** Always release every intermediate `Mat` explicitly using a Kotlin `inline fun <T> Mat.use(block: (Mat) -> T): T` helper (wrapping `try/finally { release() }`) to prevent native heap OOM crashes on batch scans.

---

## 6. Core Pillar 4: Multi-Page PDF Engine & Document Manager

### Watermark-Free PDF Generator (`PdfExporter`)
- Built directly with Android's `android.graphics.pdf.PdfDocument`.
- **Zero watermarks, zero footers, zero metadata branding.**
- Configuration options in Export Bottom Sheet:
  - **Page Size:** `A4` (default, 595×842 pt @ 72 DPI, rendered onto high-res canvas or scaled cleanly), `Letter`, or `Fit to Image` (preserves exact aspect ratio of receipts/IDs).
  - **Margins:** `None` (full bleed) or `Small (12pt)`.
  - **Quality / Compression Presets:**
    - `HD (Print)` — ~300 DPI / JPEG quality 92
    - `Balanced (Default)` — ~200 DPI / JPEG quality 82 (crisp text, compact file size)
    - `Compact (Email/WhatsApp)` — ~150 DPI / JPEG quality 68
  - Show **estimated file size** before exporting/sharing.
- **Export Actions:**
  - `Share PDF` (`FileProvider` + `Intent.ACTION_SEND`, MIME `application/pdf`)
  - `Share Images` (`Intent.ACTION_SEND_MULTIPLE`, `image/jpeg`)
  - `Save to Downloads` (`MediaStore.Downloads` — Scoped Storage compliant)

### Local Library & Organization (`HomeScreen` & `DocumentDetailScreen`)
- **Room Database Entities:**
  - `FolderEntity(id, name, createdAt)`
  - `DocumentEntity(id, title, folderId, createdAt, updatedAt, pageCount, coverPath)`
  - `PageEntity(id, documentId, pageOrder, rawPath, warpedPath, renderedPath, cropPointsJson, rotationDeg, filterType, brightness, contrast, sharpness)`
- **Features:** Search by title, filter by folder, rename document, drag-and-drop page reorder, add page from camera or gallery, delete/retake single page, merge documents.

---

## 7. Recommended Package Architecture (MVVM + Clean Modules)

```text
app/src/main/java/com/<yourname>/docscan/
├── DocScanApp.kt                  # Initializes OpenCVLoader.initLocal() & Hilt
├── MainActivity.kt                # Single-activity Compose host
├── camera/
│   ├── CameraController.kt        # CameraX binding, 1.5x/2x zoom, torch, tap-to-focus
│   ├── TiltLevelMonitor.kt        # Gyroscope/Gravity pitch & roll Flow
│   └── DocumentFrameAnalyzer.kt   # ImageAnalysis: Quad detection + 5-zone blur scoring
├── cv/
│   ├── MatExtensions.kt           # Mat.use {} safe disposal + Bitmap <-> Mat helpers
│   ├── DocumentQuadDetector.kt    # Contour detection + EMA corner smoothing
│   ├── PerspectiveWarper.kt       # 4-point ordering + high-res warpPerspective
│   ├── BlurDetector.kt            # 5-zone Laplacian variance & cornerRatio scoring
│   └── DocumentFilters.kt         # Original, Auto, Magic Color, Crisp B&W, Grayscale, Lighten
├── pdf/
│   ├── PdfExporter.kt             # Watermark-free PdfDocument generator + presets
│   └── ShareHelper.kt             # FileProvider & MediaStore Downloads exporter
├── data/
│   ├── db/                        # Room DB, Entities, DAOs
│   ├── storage/                   # FileStorageManager (internal filesDir layout)
│   └── repository/                # DocumentRepository
└── ui/
    ├── navigation/                # NavHost routes
    ├── home/                      # Library grid/list, search, folders, FAB
    ├── scan/                      # Live viewfinder, quad overlay, tilt level, sharpness pill, batch tray
    ├── crop/                      # 4-corner draggable crop + magnifier loupe
    ├── enhance/                   # Filter carousel, before/after press-hold, sliders
    └── detail/                    # Page grid, drag reorder, PDF export/share sheet
```

---

## 8. Google Play 2026 Compliance & Private Hosting Checklist

### Mandatory Build & Policy Checks
1. **Target API 36 (Android 16):** Required for all new Google Play submissions since August 31, 2026 (`compileSdk = 36`, `targetSdk = 36`).
2. **16 KB Memory Page Size Alignment (Mandatory by Feb 1, 2027):**
   - Because OpenCV bundles native `.so` libraries (`libopencv_java4.so`, `libc++_shared.so`), verify 16 KB alignment on `arm64-v8a` and `x86_64` before uploading:
     - Use AGP `8.5.1+` (recommended latest stable AGP 8.7+/8.8+ & NDK r28+).
     - Use `org.opencv:opencv:4.13.0` (or latest 4.x stable).
     - Inspect the built APK/AAB in **Android Studio → Build → Analyze APK** (`lib/` alignment column) and run:
       ```bash
       zipalign -c -P 16 -v 4 app-release.apk
       ```
     - Confirm no `UNALIGNED` warning on `arm64-v8a` or `x86_64` (including `libc++_shared.so`; if an upstream AAR ships an older unaligned `libc++_shared.so`, override it with NDK r28's 16 KB-aligned `libc++_shared.so` via `packaging.jniLibs.pickFirsts`).
3. **ProGuard / R8 Rules (`proguard-rules.pro`):**
   ```proguard
   -keep class org.opencv.** { *; }
   -dontwarn org.opencv.**
   ```
4. **Permissions (Minimal & Privacy-First):**
   - Only `android.permission.CAMERA` (no `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` needed — use Photo Picker for gallery import and `MediaStore` for saving PDFs).

### Private Hosting on Google Play (For Personal Use Only)
- **Developer Account:** One-time \$25 USD fee on Google Play Console.
- **Skip the 12-Tester / 14-Day Public Rule:** For personal/private use (up to 100 people), upload your signed `.aab` (`./gradlew bundleRelease`) to the **Internal Testing Track** (NOT Production).
- Add your personal Gmail address to the Internal Testing email list → open the opt-in link on your phone → install and receive updates directly through Google Play Store within minutes, with no 12-tester closed-testing delay.
- *(Zero-cost alternative: Install the signed release `.apk` directly on your phone without Play Console.)*

---

## 9. Phased Implementation Plan

- **Phase 1 — Core Working Scanner (MVP):**
  - Gradle + Compose + CameraX + OpenCV setup (API 36, 16 KB check).
  - Live camera screen with `1.5x` default zoom, torch, tilt level indicator, live quad overlay, and manual capture.
  - 4-corner crop screen with magnifier loupe + `PerspectiveWarper`.
  - Core filters (`Original`, `Auto Enhance`, `Magic Color`, `Crisp B&W`) + non-destructive Room storage.
  - Multi-page batch capture + watermark-free `PdfExporter` + Android Sharesheet & Save to Downloads.
- **Phase 2 — Anti-Blur Pro & Full Polish:**
  - 5-zone Laplacian corner blur analyzer + live HUD guidance + Auto-Capture gate.
  - Edge-aware radial sharpening + `Grayscale Pro` & `Lighten` filters + Brightness/Contrast/Sharpness sliders + `Apply to All`.
  - Document library: folders, search, rename, drag-to-reorder pages, gallery import.
- **Phase 3 — Optional Power Features:**
  - ID Card Mode (capture Front + Back → auto-place centered on a single A4 PDF page).
  - Offline OCR via ML Kit Text Recognition (copy text or generate searchable PDF).
  - Biometric app lock & optional Google Drive backup.
- **Phase 4 — Release & Internal Play Store Hosting:**
  - Release signing keystore, R8 shrink/obfuscation, 16 KB verification, real-device lighting/corner-blur tuning, upload `.aab` to Play Console Internal Testing.

---

## 10. Copy-Paste Kickoff Prompt (For Your Main Platform)

Use the prompt below alongside this context document when starting on your PC:

```text
You are building a native Android document scanner app in Kotlin + Jetpack Compose based on the attached PROJECT_CONTEXT.md specification.

App goals:
- 100% offline, zero-watermark CamScanner alternative for personal use (Play Store Internal Testing ready).
- Target Android 16 (compileSdk = 36, targetSdk = 36, minSdk = 33) and verify 16 KB page-size alignment for all native .so libraries.
- Core differentiator: Anti-Edge-Blur capture system (default 1.5x zoom with 1x/1.5x/2x toggle, gyroscope tilt-level guide, 5-zone center+corners Laplacian sharpness check, and subtle post-warp edge sharpening).
- OpenCV document edge detection + manual 4-corner crop with magnifier loupe + high-res perspective dewarp.
- Non-destructive CamScanner-style filters: Original, Auto Enhance (shadow removal), Magic Color (pure white paper + vivid inks), Crisp B&W (adaptive threshold), Grayscale Pro, and Lighten.
- Multi-page batch scanning and watermark-free PDF export using Android's native PdfDocument API with A4/Auto sizing, compression presets, Sharesheet sharing, and MediaStore Downloads saving.

Let's execute Phase 1 (MVP) first:
1. Confirm the app name and package ID with me, then scaffold the clean Gradle + Kotlin + Jetpack Compose + CameraX + OpenCV + Room project.
2. Implement the camera capture screen with 1.5x default zoom, tilt indicator, and live OpenCV quad overlay.
3. Implement the 4-corner crop screen, perspective warper, core filters (Original, Auto Enhance, Magic Color, Crisp B&W), and Mat memory-safe helpers.
4. Implement multi-page Room storage, watermark-free PDF exporter, and Share/Save actions.
5. Verify a clean debug build and document any device testing steps.
```
