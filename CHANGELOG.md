# Changelog

All notable changes to **Coursera Tutor** are documented in this file. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/).

## [8.0.0] — 2027-01-01

### Added
- **Pure Rust + Flutter Architecture:** Replaced the Chromium WebView, TypeScript bundle, and Linux Python TTS daemon with a unified GPU-rendered Flutter app (`lib/`) talking directly to `libtutor_core.so` via zero-codegen `dart:ffi`.
- **Universal Linux & NixOS Packaging:** Added `flake.nix` (`nix develop`, `nix run`, `tutor-core`), declarative `packaging/nixos/package.nix`, offline Flatpak manifest, AppImage pipeline, `packaging/nfpm.yaml` (`.deb`, `.rpm`, Arch `.pkg.tar.zst`, Alpine `.apk`), and standalone `packaging/arch/PKGBUILD`.
- **Dual Android APK CI Flavors:** `.github/workflows/build-android.yml` now produces both `coursera-tutor-v8-bundled-kokoro.apk` (self-contained with shredded Kokoro embedded) and `coursera-tutor-v8-lite.apk`.
- **Native GPU Stage Painter (`lib/engine/stage_painter.dart`):** Impeller/Skia rendering for all Tutorpack v2 primitives, 5 auto-layout `.tmd` visualizers, interactive curve probing, karaoke captions, and pause-and-sketch annotations with 0 fps idle behavior.
- **Complete Repository Documentation Suite:** Rewrote `README.md`, `docs/TMD_FORMAT_AND_AI_PROMPT.md`, and issue templates; added `ARCHITECTURE.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CHANGELOG.md`, `CODE_OF_CONDUCT.md`, `docs/VOICE_SHREDDING.md`, `docs/LINUX_AND_NIXOS.md`, and `.github/PULL_REQUEST_TEMPLATE.md`.

### Changed
- Converted `rust_core` exports to panic-safe `extern "C"` C ABI functions shared identically between Android (`arm64-v8a`/`armeabi-v7a`, 16 KB page-aligned) and Linux (`x86_64`/`aarch64`).
- Streamlined Android host (`MainActivity.kt`) into a thin `FlutterActivity` channel bridging `PiperEngine`, `VoiceSyncClock`, `BundledVoiceInstaller`, `MediaSession`, and Picture-in-Picture.

### Removed
- Eliminated Android WebView host, TypeScript web build toolchain (`web_src/`), and Linux HTTP/SSE Python TTS worker.

---

## [6.0.0] — Bundled Shredded Kokoro Pipeline
- Added `BundledVoiceInstaller.kt` for atomic first-launch extraction of embedded voice weights.
- Upgraded `tools/shred_kokoro_for_tutor.py` with ONNX graph analysis, `metadata_props` speaker rewriting, FP32 protection for `conv_post`/decoder nodes, English-only `espeak-ng-data` pruning, and `tutor_pronunciations.json`.
- Fixed segment-transition clock drift, multi-clause karaoke offsets (`segmentWordIndex`), ARM INT8 rail-pinning retries, and `.tmd` frontmatter stripping.

---

## [4.0.0] — Streaming `.tmd` & Hardware Voice Sync
- Introduced the zero-coordinate Tutor Markdown Deck (`.tmd`) streaming format and byte-offset indexer.
- Added `VoiceSyncClock.kt` anchored to `AudioTrack.getTimestamp()` with Bluetooth sync calibration (`-300 ms` to `+300 ms`).
- Introduced the matte Artefact 4-tab layout (Desk, Player, Review, Settings).
