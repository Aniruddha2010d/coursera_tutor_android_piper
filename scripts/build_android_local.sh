#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

echo "==> 1/4 Shredding Kokoro into android/app/src/main/assets/tts/kokoro_shredded/..."
python3 tools/shred_kokoro_for_tutor.py --auto-download --speakers "1,6" --bundle-into-app

echo "==> 2/4 Compiling libtutor_core.so (arm64-v8a)..."
mkdir -p android/app/src/main/jniLibs
RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
  (cd rust_core && cargo ndk -t arm64-v8a -p 26 -o ../android/app/src/main/jniLibs build --release)

echo "==> 3/4 Ensuring sherpa-onnx AAR..."
mkdir -p android/app/libs
if [ ! -f android/app/libs/sherpa-onnx.aar ]; then
  AAR_URL=$(curl -fsSL "https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/latest" | python3 -c 'import sys, json; assets = json.load(sys.stdin).get("assets", []); cands = [a["browser_download_url"] for a in assets if a["name"].endswith(".aar") and "fdroid" not in a["name"].lower()] or [a["browser_download_url"] for a in assets if a["name"].endswith(".aar")]; print(cands[0] if cands else "")')
  curl -fSL "$AAR_URL" -o android/app/libs/sherpa-onnx.aar
fi

echo "==> 4/4 Building Flutter Release APK..."
flutter pub get
flutter build apk --release
ls -lh build/app/outputs/flutter-apk/app-release.apk
