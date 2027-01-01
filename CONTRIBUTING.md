# Contributing to Coursera Tutor

Thanks for contributing! Coursera Tutor prioritizes **offline reliability, low RAM usage, and clean cross-platform ergonomics** across Android and Linux.

## Non-Negotiable Engineering Invariants

1. **100% Offline Policy:**
   - Never add `android.permission.INTERNET` to `android/app/src/main/AndroidManifest.xml`.
   - Never add `--share=network` to `packaging/flatpak/com.tutor.coursera.yml`.
   - Never introduce runtime CDNs, analytics, crash reporters, or remote fonts/scripts.
2. **Zero-Blur Performance Policy:**
   - Keep UI surfaces flat and matte (`ArtefactTones`). Avoid `BackdropFilter`, blur shaders, and heavy animated shadows.
3. **Bounded Memory:**
   - Never unpack full `.tutorpack.zip` archives or load entire multi-lesson `.tmd` files into RAM.
   - Keep `PiperEngine`'s synthesis queue bounded (`<= 2` lookahead chunks) and `TutorController`'s lesson cache capped at 2 lessons.
4. **Panic-Safe FFI:**
   - Every new `extern "C"` export in `rust_core/src/lib.rs` must be wrapped in `catch_unwind` and return heap strings freed via `tutor_free_string`.

---

## Development Setup

### NixOS (Recommended)
```zsh
nix develop
```

### Standard Linux (Arch, Ubuntu, Fedora)
Ensure you have:
- Flutter SDK (stable, Dart >= 3.5) with Linux desktop enabled (`flutter config --enable-linux-desktop`)
- Rust toolchain (`rustup`, `cargo`, plus `cargo-ndk` + Android NDK `r27d` for Android builds)
- GTK3 dev headers (`gtk3`, `clang`, `cmake`, `ninja`, `pkg-config`)
- Optional for voice shredding: Python 3 with `pip install onnx onnxruntime`

---

## Testing Checklist Before Opening a PR

```zsh
# 1. Rust unit tests (zip-slip, manifest flexibility, speech chunker, SM-2+, VAD)
(cd rust_core && cargo test)

# 2. Flutter static analysis & widget/unit tests
flutter pub get
flutter analyze
flutter test

# 3. Kokoro shredder syntax check
python3 -m py_compile tools/shred_kokoro_for_tutor.py

# 4. Verify offline gate
! (grep -v '<!--' android/app/src/main/AndroidManifest.xml | grep -q 'android.permission.INTERNET')
```

---

## Commit & Pull Request Guidelines

- Use clear, scoped commit messages (e.g., `rust_core: optimize BM25 tokenizer`, `stage: add zoom reset gesture`, `packaging: update NixOS wrapper`).
- Keep PRs focused on a single feature or bug fix and complete the checklist in `.github/PULL_REQUEST_TEMPLATE.md`.
- Include screenshots or short screen recordings for visual stage or UI layout changes.
