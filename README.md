<div align="center">

# Coursera Tutor

### 100% Offline Rust + Flutter Study Studio for Android & Linux

**Artefact-inspired matte desk · YouTube-grade playback · GPU-rendered visual stage · Shredded Kokoro neural voice**

![Version](https://img.shields.io/badge/version-8.0.0-0056D2?style=flat-square)
![License](https://img.shields.io/badge/license-MIT-15803D?style=flat-square)
![Offline](https://img.shields.io/badge/network-0%25%20offline-0F172A?style=flat-square)
![Core](https://img.shields.io/badge/core-Rust%20C--ABI-DEA584?style=flat-square)
![UI](https://img.shields.io/badge/ui-Flutter%20GPU-38BDF8?style=flat-square)
![Platforms](https://img.shields.io/badge/platforms-Android%20%7C%20NixOS%20%7C%20Linux-475569?style=flat-square)

[Quick Start](#quick-start) · [Architecture](ARCHITECTURE.md) · [`.tmd` Format](docs/TMD_FORMAT_AND_AI_PROMPT.md) · [Voice Shredding](docs/VOICE_SHREDDING.md) · [Linux & NixOS](docs/LINUX_AND_NIXOS.md) · [Contributing](CONTRIBUTING.md)

</div>

---

## Why Coursera Tutor?

Modern STEM and computer science self-study usually forces a trade-off between cloud lock-in, RAM-heavy WebViews, or static PDFs. **Coursera Tutor** pairs a panic-safe native **Rust core** with a zero-blur **Flutter GPU interface** and an **on-device shredded Kokoro neural voice**, running completely offline with zero `INTERNET` permission.

### Highlights

- **Strictly 100% Offline by Architecture:** `android.permission.INTERNET` is intentionally omitted from `AndroidManifest.xml`, and the Linux Flatpak omits `--share=network`. Zero telemetry, zero background packets, zero account walls.
- **Native Rust FFI Core (`rust_core/`):** Compiles to `libtutor_core.so` and binds directly via Flutter `dart:ffi` (zero Electron, zero Chromium WebView). Streams multi-GB `.tmd` courses via 64 KB byte-offset indexing, maintains a bounded 3-archive LRU pool for `.tutorpack.zip`, enforces zip-slip and 80x zip-bomb guards, and runs BM25 search plus SM-2+ scheduling.
- **Zero-Blur Impeller/Skia Stage (`lib/engine/stage_painter.dart`):** Renders interactive vector curves, Riemann areas, equations, callouts, syntax-highlighted code blocks, and 5 auto-layout `.tmd` visualizers (`@memory`, `@array`, `@tree`, `@flow`, `@compare`) with live curve probing, pause-and-sketch annotations, and 0 fps idle power draw.
- **Hardware-Locked Neural Narration (`PiperEngine.kt` + `VoiceSyncClock.kt`):** Single-thread Kokoro/Piper actor with a 48 MB PCM16 disk LRU cache, 2-slot prefetch queue, `AudioTrack.getTimestamp()` presentation clock, Bluetooth sync calibration (`-300 ms` to `+300 ms`), ARM INT8 rail-pinning retry, and 4.8 kHz iSTFT notch filtering.
- **Automated Kokoro Voice Shredder (`tools/shred_kokoro_for_tutor.py`):** Prunes `voices.bin` down to 2 English tutor voices (`af_bella` + `am_michael`), rewrites ONNX speaker metadata, locks `conv_post` decoder nodes in FP32 while quantizing remaining weights to INT8, trims `espeak-ng-data` to English-only, and injects `tutor_pronunciations.json` (40+ DSA/C/Python/STEM terms).
- **4-Tab Adaptive Workspace:** Matte **Desk**, YouTube 3-zone **Player** (Transcript karaoke, Interactive Lab, Quiz + SM-2+, Notes + Bookmarks, Syllabus), cross-course **Review** queue + Exam Countdown, and a dedicated **Settings** tab. Switches automatically between phone `NavigationBar` and wide-screen `NavigationRail` + split-screen theater.

---

## Platform & Distribution Matrix

Every push to `main` or `v*` tag automatically builds installable packages via GitHub Actions:

| Platform | Artifacts Produced | Workflow |
| :--- | :--- | :--- |
| **Android (API 26–35)** | `coursera-tutor-v8-bundled-kokoro.apk` (self-contained) · `coursera-tutor-v8-lite.apk` · `shred_analysis_report.json` | `.github/workflows/build-android.yml` |
| **NixOS / Nix** | Native `flake.nix` (`nix develop`, `nix run`) · declarative `packaging/nixos/package.nix` | `flake.nix` |
| **Universal Linux** | `CourseraTutor-v8-x86_64.flatpak` (offline sandbox) · `CourseraTutor-v8-x86_64.AppImage` · `.tar.gz` | `.github/workflows/build-linux.yml` |
| **Debian / Ubuntu / Mint** | `coursera-tutor-v8-amd64.deb` | `packaging/nfpm.yaml` |
| **Fedora / openSUSE / RHEL** | `coursera-tutor-v8-x86_64.rpm` | `packaging/nfpm.yaml` |
| **Arch / EndeavourOS / Manjaro** | `coursera-tutor-v8-x86_64.pkg.tar.zst` · `packaging/arch/PKGBUILD` | `packaging/nfpm.yaml` |
| **Alpine Linux** | `coursera-tutor-v8-x86_64.apk` (Alpine package, not Android APK) | `packaging/nfpm.yaml` |

---

## Quick Start

### 1. Run on NixOS / Linux Desktop

```zsh
# NixOS (reproducible dev shell with Flutter, Rust, GTK3, espeak-ng)
nix develop -c ./scripts/run_linux.sh

# Any FHS Linux distro (Arch, Ubuntu, Fedora, etc.)
chmod +x scripts/*.sh tools/shred_kokoro_for_tutor.py
./scripts/run_linux.sh
```

See [docs/LINUX_AND_NIXOS.md](docs/LINUX_AND_NIXOS.md) for AppImage, Flatpak, `.deb`, `.rpm`, Arch, and declarative `configuration.nix` installation.

### 2. Build Android APKs via GitHub Actions (Zero Local SDK Needed)

```zsh
git init
git add .
git commit -m "Initial commit: Coursera Tutor v8"
git branch -M main
git remote add origin https://github.com/<your-username>/<your-repo>.git
git push -u origin main
```

1. Open **Actions -> Build Android APKs (Bundled Kokoro + Lite)** to download `coursera-tutor-v8-android-apks`.
2. Open **Actions -> Build Universal Linux Packages** to download `coursera-tutor-v8-linux-all-distros`.
3. To publish signed GitHub Releases automatically, add repository secrets `ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`, then push a tag (`git tag v8.0.0 && git push origin v8.0.0`).

### 3. Build Android Locally on Linux

```zsh
pip install onnx onnxruntime
./scripts/build_android_local.sh
```

---

## Keyboard Shortcuts (Desktop & Hardware Keyboard)

| Key | Action |
| :--- | :--- |
| `Space` / `K` | Play / Pause narration |
| `J` / `L` | Seek `-10s` / `+10s` |
| `A` | Cycle A–B Repeat Loop (`Set A` -> `Set B` -> `Clear`) |
| `C` | Toggle live karaoke stage captions |

---

## Repository Layout

```text
.
├── lib/                          # Flutter GPU application (Android & Linux)
│   ├── main.dart                 # Adaptive 4-tab shell (NavigationBar / NavigationRail)
│   ├── bridge/                   # Direct dart:ffi Rust bridge + Android/Linux voice channel
│   ├── engine/                   # Impeller/Skia StagePainter, MathExprEngine, TmdCompiler
│   ├── models/                   # Course, scene, quiz, SM-2+, and TTS data models
│   ├── screens/                  # Desk, Player, Review, and Settings tabs
│   ├── state/                    # TutorController FSM, 2-lesson LRU, atomic JSON persistence
│   └── theme/                    # Zero-blur Artefact light & dark ThemeExtension
├── rust_core/                    # Shared panic-safe native Rust C-ABI library (libtutor_core.so)
├── android/                      # Thin FlutterActivity host, PiperEngine, VoiceSyncClock, Gradle
├── tools/                        # Kokoro ONNX extractor, analyzer, quantizer & voice shredder
├── packaging/                    # NixOS, Flatpak, nFPM (.deb/.rpm/.pkg.tar.zst/.apk), AUR PKGBUILD
├── scripts/                      # Local Linux runner & Android APK build scripts
├── samples/                      # Ready-to-import streaming .tmd demo course
├── docs/                         # .tmd format spec, voice shredding guide, Linux/NixOS guide
├── flake.nix                     # Reproducible NixOS flake (devShell + runner + tutor-core)
└── .github/workflows/            # Automated Android (Bundled + Lite) & Universal Linux CI
```

---

## Documentation Index

- **[ARCHITECTURE.md](ARCHITECTURE.md)** — End-to-end system design, FFI contracts, memory budgets, and A/V sync pipeline.
- **[docs/TMD_FORMAT_AND_AI_PROMPT.md](docs/TMD_FORMAT_AND_AI_PROMPT.md)** — Complete `.tmd` authoring spec, visual blocks, and copy-paste AI course generator prompt.
- **[docs/VOICE_SHREDDING.md](docs/VOICE_SHREDDING.md)** — How Kokoro is analyzed, pruned, quantized cleanly, and embedded into the APK.
- **[docs/LINUX_AND_NIXOS.md](docs/LINUX_AND_NIXOS.md)** — Installation and packaging guide for NixOS, Flatpak, AppImage, Debian, Fedora, Arch, and Alpine.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Offline/performance invariants, development workflow, and testing checklist.
- **[SECURITY.md](SECURITY.md)** — Offline threat model, archive safety caps, and responsible disclosure.
- **[CHANGELOG.md](CHANGELOG.md)** — Release history and milestone highlights.

---

## License

Released under the [MIT License](LICENSE).
