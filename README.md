<div align="center">

<img src="./docs/assets/skanner-banner.svg" alt="sKanner — 100% Offline, Watermark-Free Android Document & ID Scanner" width="100%" />

<p>
  <a href="https://github.com/kamru1i/sKanner/actions/workflows/release.yml">
    <img src="https://github.com/kamru1i/sKanner/actions/workflows/release.yml/badge.svg" alt="CI Build & Release" />
  </a>
  <a href="https://github.com/kamru1i/sKanner/releases">
    <img src="https://img.shields.io/github/v/release/kamru1i/sKanner?label=Release&color=10B981" alt="Latest Release" />
  </a>
  <a href="./LICENSE">
    <img src="https://img.shields.io/badge/License-Apache--2.0-006A60.svg" alt="Apache-2.0 License" />
  </a>
  <img src="https://img.shields.io/badge/Android-13--16%20(API%2033--36)-3DDC84?logo=android&logoColor=white" alt="Android 13-16" />
  <img src="https://img.shields.io/badge/Native%20Libs-16%20KB%20Page--Size%20Aligned-10B981" alt="16 KB Page-Size Aligned" />
  <img src="https://img.shields.io/badge/Stack-Kotlin%20%7C%20Compose%20%7C%20OpenCV%204.14-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Compose OpenCV" />
</p>

**A privacy-first, 100% offline, zero-watermark CamScanner alternative for Android** — engineered for razor-sharp full-page scans, vivid shadow-free color filters, searchable OCR PDFs, and zero-cost personal cloud backups.

[Features](#-core-features) · [Download & Updates](#-download--auto-update) · [Architecture](#-architecture--tech-stack) · [Build From Source](#-build-from-source) · [Privacy](#-privacy--permissions) · [Contributing](#-contributing)

</div>

---

## ✨ Why `sKanner`?

Most mobile document scanners lock sharp exports behind subscriptions, stamp watermarks onto PDFs, bombard users with ads, or upload private ID cards and contracts to third-party servers. **`sKanner` gives you pro-grade scanning hardware control and OpenCV image processing — completely free, open-source, and 100% on-device.**

- **Zero Watermarks & Zero Ads:** Clean PDF and JPEG exports with no branding footers or paywalls.
- **Zero Forced Accounts:** Works completely offline right after install.
- **Edge-to-Edge Sharpness:** Built specifically to solve smartphone corner/edge blur on A4 pages and ID cards.
- **Your Cloud, Your Rules:** Optional zero-cost auto-backup straight to your own Google Drive, OneDrive, Nextcloud, or local folder.

---

## 🚀 Core Features

### 1. 4-Layer Anti-Edge-Blur Capture Engine
Smartphone cameras use large wide-aperture lenses (`f/1.7–f/1.9`), which leave the center of a document crisp while outer edges fall soft. `sKanner` tackles this in real time:
- **Flat-Field Smart Zoom (`1.5x` default):** Quick `1.0x | 1.5x | 2.0x` pills encourage a natural shooting distance and use the sharpest central optics.
- **Dual-Reticle Gyroscope Level Bubble:** Uses `TYPE_ROTATION_VECTOR` (with `TYPE_GRAVITY` fallback) and turns emerald green within `±4°` of parallel to the page.
- **5-Zone Live Laplacian Sharpness HUD:** Continuously inspects **Center + all 4 inset corners** inside the detected document quad (`Sharp & Ready` / `Step slightly back for sharper edges` / `Hold steady`).
- **Auto-Capture Gate & Post-Warp Edge Sharpening:** Automatically snaps once the quad is stable for `600ms`, level, and sharp across all 5 zones — plus gentle radial unsharp boosting after perspective correction.

### 2. LAB Multi-Channel Edge Detection & 3D Homography Dewarp
- **White-Paper-on-White-Desk Detection:** Combines Canny/Sobel gradients across `L`, `A`, and `B` color channels so pale paper stays detectable even on light surfaces.
- **EMA Temporal Smoothing:** Smoothly glides the green corner polygon without jitter.
- **Pixel-Accurate Manual Crop:** 4 draggable corners + 4 edge midpoints with a **circular `2.5x` Magnifier Loupe** that flips position automatically near screen edges.
- **True Aspect-Ratio Recovery:** Uses pinhole camera orthogonality (Zhang vanishing-point formula) with presets (`True Ratio`, `A4`, `ID Card`, `Free`) so angled shots never look vertically squashed.

### 3. Seven Non-Destructive Flatbed-Grade Filters
Raw captures (`raw.jpg`), dewarped bases (`warped.jpg`), and filtered renders (`rendered.jpg`) are stored separately so you can re-crop, switch filters, or adjust sliders at any time without losing fidelity.

| Filter | Best For | Pipeline |
| :--- | :--- | :--- |
| **`True Scan`** *(default)* | Flatbed-scanner look, deep phone/hand shadows | Edge-preserving median L-channel surface norm + local LAB A/B chroma neutralization + smooth Hermite S-curve + `#FFFFFF` paper gate |
| **`Magic Color`** | Everyday docs, blue signatures, red stamps | Edge-preserving shadow wipe + neutral paper gate + vivid `+20%` ink/stamp chroma boost |
| **`Auto Enhance`** | Balanced shadow removal | Median L-channel norm + chroma neutralization + gentle CLAHE (`1.8`) |
| **`Crisp B&W`** | Photocopy / print-ready scans | Median L-channel norm + median denoise + Gaussian adaptive threshold |
| **`Grayscale Pro`** | Seals, monochrome charts, ID prints | Median L-channel norm + smooth S-curve grayscale |
| **`Lighten`** | Dim lighting or glossy receipts | Median L-channel norm + `γ = 0.72` luminance lift |
| **`Original`** | Unaltered color fidelity | Pure dewarped image |

Includes **`Shadow Clean`** (`0..100%`), **Brightness** (`-50..+50`), **Contrast** (`0.5..2.0x`), **Sharpness** (`0..100`), **press-and-hold Original compare**, and **`Apply to All Pages`**.

### 4. ID Card 2-in-1 A4 Mode & Triple-Engine OCR Studio (`বাংলা + EN`)
- **ID Card Mode (Front → Back):** Captures both sides at ISO ID-1 proportions and places them neatly centered on a single **A4 PDF page**.
- **Watermark-Free `PdfDocument` Engine:** Choose `A4`, `Letter`, `Fit Image`, or `ID Card 2-in-1`, margins (`None` / `Small`), and presets (`HD Print ~300 DPI`, `Balanced ~200 DPI`, `Compact ~150 DPI`) with live **estimated file size**.
- **Triple-Engine OCR Studio (Shadow-Stripped Pre-Pass):**
  - **`বাংলা + EN (Offline)` *(default)*:** Bundled **Tesseract `5.5.1` OpenMP** (`ben+eng` `tessdata_fast` models) for 100% offline mixed Bangla + English recognition.
  - **`Fast EN (Offline)`:** Google ML Kit Text Recognition v2 with reading-order line sorting.
  - **`✨ AI Ultra` (Optional):** Direct **Gemini `2.5` Flash Vision** mode using your own free Google AI Studio key for handwriting, complex deeds, NID cards, and tables.
  - Editable **OCR Studio** bottom sheet with **Full Doc OCR**, `Copy`, `Save Edits`, `Share`, smart Bangla/English auto-titling, content search, and invisible searchable PDF text layer.

### 5. Document Library & Zero-Cost Personal Cloud Sync
- **Library Management:** Folders (`ID Cards`, `Receipts`, `Official`, + custom), search by title or OCR content, rename, move, reorder pages, merge documents, and gallery import via Android Photo Picker.
- **SAF Persistable Cloud Folder Sync (Zero OAuth):** Pick any Google Drive, OneDrive, Nextcloud, or local synced folder once via Android's `OpenDocumentTree` — every exported PDF auto-backs up with zero server cost.
- **Optional Direct Google Drive REST API v3 Client:** Supports bearer-token multipart uploads straight to `/sKanner Backups/` (`drive.file` scope).

---

## 📥 Download & Auto-Update

### Option 1: GitHub Releases (Direct APK)
Download the latest signed, 16 KB-aligned `app-release.apk` from the [**Releases Page**](https://github.com/kamru1i/sKanner/releases).
> Requires **Android 13 (API 33) or higher** (targets Android 16 / API 36).

### Option 2: Automatic Updates with Obtainium (Recommended)
Add this repository URL in [**Obtainium**](https://github.com/ImranR98/Obtainium) for Play-Store-like background updates:
```text
https://github.com/kamru1i/sKanner
```

### Option 3: Built-In In-App Updater
Open **`sKanner` → Settings → Free App Updates → Check for Updates**. It checks `kamru1i/sKanner` GitHub Releases directly and offers a 1-tap APK download when a newer version ships.

### Option 4: Private Friend-Circle Hosting & Free Cloud Guide
See [`FREE_HOSTING_AND_CLOUD_GUIDE.md`](./FREE_HOSTING_AND_CLOUD_GUIDE.md) *(Bangla + English)* for step-by-step instructions on **Google Firebase App Distribution (Free Spark Plan)**, **Google Play Internal Testing Track** (`.aab`), and **free 15 GB Google Drive auto-backup**.

---

## 🏗 Architecture & Tech Stack

```mermaid
flowchart LR
    Cam["CameraX 1.6.2<br/>1.5x Smart Zoom · Gyro · YUV"] --> Analyzer["DocumentFrameAnalyzer<br/>LAB Quad + 5-Zone Blur"]
    Analyzer --> UI["Jetpack Compose UI<br/>Scan · Crop Loupe · Enhance"]
    UI --> CV["OpenCV 4.14.0 Engine<br/>3D Dewarp · 6 LAB Filters"]
    CV --> Store["Room DB + filesDir<br/>Raw / Warped / Rendered"]
    Store --> OCR["ML Kit OCR v2<br/>Offline Text + Line Boxes"]
    OCR --> PDF["Native PdfDocument<br/>Searchable · ID 2-in-1 A4"]
    PDF --> Out["Sharesheet · Downloads<br/>SAF / Drive Auto-Backup"]
```

### Package Layout (`app/src/main/kotlin/me/kamrulislam/skanner/`)
```text
├── SkannerApp.kt            # OpenCVLoader.initLocal() & AppContainer init
├── AppContainer.kt          # Lightweight manual DI container
├── MainActivity.kt          # Edge-to-edge single-activity host
├── Navigation.kt / Keys.kt  # Type-safe Navigation 3 (@Serializable routes)
├── camera/                  # TiltLevelMonitor (gyro), DocumentFrameAnalyzer
├── cv/                      # Mat.use {}, DocumentQuadDetector, BlurDetector,
│                            # PerspectiveWarper, DocumentFilters
├── ocr/                     # Offline ML Kit OcrEngine + SmartTitleHelper
├── pdf/                     # Watermark-free PdfExporter + ShareHelper
├── cloud/                   # CloudBackupManager (SAF) + GoogleDriveRestBackupClient
├── update/                  # AppUpdateChecker (GitHub Releases) + SemanticVersion
├── data/                    # Room DB (Entities, DAO) + FileStorageManager + Repository
└── ui/                      # theme, home, scan, crop, enhance, detail, settings
```

### Core Stack
| Layer | Technology |
| :--- | :--- |
| **Language & UI** | Kotlin `2.3.20` · Jetpack Compose (BOM `2026.03.01`) · Material 3 · Navigation 3 |
| **Build & SDK** | AGP `9.0.1` · Gradle `9.1.0` · `minSdk = 33` · `compileSdk = 36` · `targetSdk = 36` |
| **Camera** | Jetpack CameraX `1.6.2` (`core`, `camera2`, `lifecycle`, `view`, `compose`) |
| **Computer Vision** | OpenCV Android `4.14.0` (16 KB ELF `PT_LOAD` aligned) |
| **Database & Storage** | Room `2.8.5` (KSP `2.3.16`) · Non-destructive `filesDir` · Coil `2.7.0` |
| **OCR & PDF** | Tesseract `5.5.1` OpenMP (`ben+eng` offline) · ML Kit `16.0.1` · Optional Gemini `2.5` Flash · Native `PdfDocument` |
| **Cloud & Updates** | `androidx.documentfile` (SAF) · Google Drive REST v3 · GitHub Releases API |

---

## 🛠 Build From Source

### Prerequisites
- **JDK 21** (Eclipse Temurin recommended)
- **Android SDK 36** (`platforms;android-36`, `build-tools;36.0.0`, `platform-tools`)

### Local Build & Test Commands
```bash
# Clone the repository
git clone https://github.com/kamru1i/sKanner.git
cd sKanner

# Run JVM unit tests (geometry, sharpness thresholds, OCR title & SemVer)
./gradlew testDebugUnitTest

# Build Debug APK, Release APK, and Play-ready AAB
./gradlew assembleDebug assembleRelease bundleRelease

# Verify 16 KB memory page-size alignment on the release APK
"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 -v 4 app/build/outputs/apk/release/app-release.apk
```
*(On Windows PowerShell, use `.\gradlew.bat` instead of `./gradlew`.)*

### Fast Wireless Testing on Android 13+ (No Repeated Manual APK Installs)
1. Enable **Settings → Developer options → Wireless debugging** on your phone.
2. Pair once: `adb pair <ip>:<pair-port> <code>` and `adb connect <ip>:<port>`.
3. Deploy incremental delta updates in seconds: `android run --apks=app/build/outputs/apk/debug/app-debug.apk` (or `./gradlew installDebug`).

### Signing Secrets for Forked GitHub Actions Builds
The workflow at [`.github/workflows/release.yml`](./.github/workflows/release.yml) automatically runs tests, builds APKs + AABs, verifies **16 KB alignment** and **`apksigner` signatures**, and publishes GitHub Releases on `v*` tags. To sign releases in your own fork, add these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret Name | Value |
| :--- | :--- |
| `KEYSTORE_BASE64` | Single-line Base64 of your `.jks` keystore (`base64 -w0 release.jks`) |
| `KEYSTORE_PASSWORD` | Keystore store password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Key password |

*(Without these secrets, PRs and forks safely fall back to debug signing so CI still validates compilation, unit tests, and 16 KB alignment.)*

---

## 🔒 Privacy & Permissions

`sKanner` requests only the bare minimum permissions:

| Permission | Why It's Used |
| :--- | :--- |
| `CAMERA` | Live document preview, autofocus, and capture — processed strictly on-device. |
| `INTERNET` | Used **only** if you tap *Check for Updates* (GitHub Releases) or configure an optional Google Drive REST token. |

- **No** `READ_EXTERNAL_STORAGE` or `WRITE_EXTERNAL_STORAGE` — gallery imports use the Android Photo Picker, and saved PDFs use Scoped Storage (`MediaStore.Downloads`).
- **No** analytics SDKs, crash telemetry trackers, ad networks, or proprietary cloud servers.

---

## 🗺 Roadmap

- [x] `v1.0.0` — 4-layer anti-edge-blur camera, LAB edge detector, 2.5x loupe crop, 3D homography dewarp, 6 LAB filters, ID Card 2-in-1 A4, offline ML Kit OCR + searchable PDF, free SAF/Drive cloud backup, GitHub Actions CI & In-App Updater, 16 KB alignment verified.
- [ ] ABI-split release APKs (`arm64-v8a` only) to shrink direct-download APK size to ~35–45 MB.
- [ ] Optional biometric app lock for sensitive documents.
- [ ] Drag-and-drop visual page reordering & batch edge-review carousel.
- [ ] Multi-script OCR language pack switcher (Bengali / Devanagari / Arabic / CJK).
- [ ] F-Droid & IzzyOnDroid submission.

---

## 🤝 Contributing & Governance

Contributions, bug reports, and feature requests are warmly welcome!
- Read [`CONTRIBUTING.md`](./CONTRIBUTING.md) before opening a Pull Request *(especially the OpenCV `Mat.use {}` memory-safety rule)*.
- Follow our [`CODE_OF_CONDUCT.md`](./CODE_OF_CONDUCT.md).
- Report security issues privately per [`SECURITY.md`](./SECURITY.md).
- Track releases in [`CHANGELOG.md`](./CHANGELOG.md).

---

## 📄 License

`sKanner` is licensed under the [**Apache License, Version 2.0**](./LICENSE).
Copyright © 2026 [Kamrul Islam](https://github.com/kamru1i).

> Third-party open-source credits: OpenCV Android (`Apache-2.0`), Jetpack CameraX / Compose / Room / Navigation 3 (`Apache-2.0`), Coil (`Apache-2.0`), and Google ML Kit Text Recognition.
