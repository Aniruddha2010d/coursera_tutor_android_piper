#!/usr/bin/env bash
set -euo pipefail

# Local Android APK build script (requires Rust, cargo-ndk, Android SDK/NDK, Gradle 8.10+)
if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  echo "Please export ANDROID_NDK_HOME=/path/to/android/ndk"
  exit 1
fi

echo "[1/3] Downloading Silero VAD (~1.8 MiB) if missing..."
mkdir -p app/src/main/assets/models
if [ ! -f app/src/main/assets/models/silero_vad.onnx ]; then
  curl -L https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz -o /tmp/silero_vad.onnx.gz
  gunzip -f /tmp/silero_vad.onnx.gz
  mv /tmp/silero_vad.onnx app/src/main/assets/models/silero_vad.onnx
fi

echo "[2/3] Compiling Rust Core + TinyASR for Android ARM64 (arm64-v8a)..."
(cd rust_core && cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release)

echo "[3/3] Building installable Android APK..."
gradle assembleDebug
echo "DONE! Install: app/build/outputs/apk/debug/app-debug.apk"
