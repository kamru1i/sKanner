# Changelog

All notable changes to **`sKanner`** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-28

### Added
- **4-Layer Anti-Edge-Blur Capture Engine:** CameraX `1.6.2` viewfinder defaulting to `1.5x` flat-field smart zoom (`1.0x | 1.5x | 2.0x`), tap-to-focus + exposure slider, torch with anti-glare tip, dual-reticle gyroscope flatness bubble (`±4°`), 5-zone real-time Laplacian sharpness check, and optional `600ms` auto-capture gate.
- **LAB Multi-Channel Quad Detection & Crop Loupe:** Color-aware edge detection (handles white paper on pale surfaces), EMA temporal smoothing, 4-corner + 4-midpoint manual crop with circular `2.5x` magnifier loupe, and pinhole 3D homography true aspect-ratio recovery (`True Ratio`, `A4`, `ID Card`, `Free`).
- **6 Non-Destructive CamScanner-Style Filters:** `Magic Color`, `Auto Enhance`, `Crisp B&W`, `Grayscale Pro`, `Lighten`, and `Original` using LAB L-channel illumination normalization so blue ink and red stamps keep natural hue; plus Brightness/Contrast/Sharpness sliders, press-hold Original compare, and `Apply to All Pages`.
- **Watermark-Free Searchable PDF Engine & ID Card 2-in-1 A4 Mode:** Native `android.graphics.pdf.PdfDocument` export with `A4`, `Letter`, `Fit Image`, and `ID Card 2-in-1` layouts, quality/size presets + live estimate, Scoped Storage `Downloads/sKanner` saving, and invisible OCR text layer.
- **Offline On-Device OCR & Document Library:** ML Kit Text Recognition `16.0.1`, Room `2.8.5` non-destructive storage, folders, full-text search across titles and OCR text inside scans, page reordering, document merge, and Photo Picker gallery import.
- **Zero-Cost Cloud Auto-Backup & Free App Updates:** SAF persistable cloud folder sync (Google Drive / OneDrive / Nextcloud), optional direct Google Drive REST v3 uploader, built-in GitHub Releases update checker (`kamru1i/sKanner`), and GitHub Actions CI/CD workflow with `zipalign -P 16` + `apksigner` checks.
- **Android 13–16 Compatibility:** `minSdk = 33`, `targetSdk = 36`, predictive back enabled, and verified 16 KB ELF `PT_LOAD` alignment across all `arm64-v8a` and `x86_64` native libraries.
