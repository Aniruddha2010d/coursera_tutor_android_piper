#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

echo "==> 1/3 Building native Rust core (libtutor_core.so)..."
(cd rust_core && cargo build --release)

echo "==> 2/3 Ensuring Flutter Linux runner..."
flutter config --enable-linux-desktop
if [ ! -f linux/CMakeLists.txt ]; then
  flutter create --platforms=linux --project-name=coursera_tutor .
fi
flutter pub get

echo "==> 3/3 Building & launching native Linux desktop app..."
flutter build linux --release
cp rust_core/target/release/libtutor_core.so build/linux/x64/release/bundle/lib/
exec ./build/linux/x64/release/bundle/coursera_tutor "$@"
