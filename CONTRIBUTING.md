# Contributing to `sKanner`

Thank you for helping make **`sKanner`** sharper, faster, and more privacy-respecting!

## Prerequisites
- **JDK 21** (Eclipse Temurin recommended)
- **Android SDK 36** (`platforms;android-36`, `build-tools;36.0.0`, `platform-tools`)
- Physical **Android 13+ (API 33–36)** device recommended for CameraX, gyroscope, and real-world lighting tests.

## Getting Started
1. Fork the repository and create a feature branch:
   ```bash
   git checkout -b feat/your-improvement
   ```
2. Run unit tests and compile:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
3. Keep Pull Requests focused, small, and easy to review.

## Engineering Rules (Please Follow)

### 1. OpenCV Native Memory Discipline
Every intermediate `org.opencv.core.Mat` (and `MatOfPoint`, `MatOfPoint2f`, etc.) allocates native C++ heap memory outside Kotlin's garbage collector. **Always** wrap them using the helpers in `cv/MatExtensions.kt`:
```kotlin
Mat().use { mat ->
    // work with mat
}
channels.useAll { chList ->
    // work with split channels
}
```
Also recycle temporary Android `Bitmap` instances cleanly when replaced or after JPEG encoding.

### 2. 16 KB ELF Page-Size Alignment (Android 15/16 Compliance)
Do **not** enable `packaging.jniLibs.useLegacyPackaging = true`, and verify any newly added native `.so` dependency passes:
```bash
"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 -v 4 app/build/outputs/apk/release/app-release.apk
```

### 3. Pure-Kotlin Math & Unit Tests
Keep geometry, sharpness threshold classification, OCR title suggestion, and version comparison logic free of Android/OpenCV JNI calls so they stay testable on the JVM via `./gradlew testDebugUnitTest`.

### 4. Privacy & Minimal Permissions
- Do not add analytics, advertising, or proprietary telemetry SDKs.
- Do not request `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE`; use the Android Photo Picker and Scoped Storage (`MediaStore.Downloads`).

### 5. Never Commit Secrets or Keystores
`*.jks`, `*.keystore`, `keystore.properties`, and `*.local.*` are gitignored — never force-add them.

## Pull Request Checklist
- [ ] `./gradlew testDebugUnitTest` passes with 0 failures.
- [ ] `./gradlew assembleDebug` compiles with 0 errors.
- [ ] No new unclosed `Mat` / `ImageProxy` / `Cursor` / `InputStream` leaks.
- [ ] If adding UI or CV changes, tested on a real Android 13+ device (or clearly noted what needs device testing).
