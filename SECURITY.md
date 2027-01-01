# Security & Offline Privacy Policy

## Privacy Guarantee

Coursera Tutor is designed as a **local-first, zero-network** application:
- **Android:** `android.permission.INTERNET` is absent from `android/app/src/main/AndroidManifest.xml`. The OS kernel prevents the app from opening network sockets.
- **Linux Flatpak:** `packaging/flatpak/com.tutor.coursera.yml` omits `--share=network`, enforcing network isolation at the container namespace level.
- **Local Persistence:** Courses, notes, bookmarks, SM-2+ schedules, and cached PCM audio remain strictly inside app-local storage. Backups are exported/imported only when explicitly triggered by the user.

---

## Built-In Defensive Controls

Because users import third-party `.tutorpack.zip`, `.tmd`, and voice model `.zip` files, the codebase enforces strict parser boundaries:

| Threat | Defense | Location |
| :--- | :--- | :--- |
| **Zip-Slip (Path Traversal)** | Rejects `..`, leading `/`, `\`, null bytes, and verifies canonical extraction paths | `rust_core/src/lib.rs`, `MainActivity.kt` |
| **Zip-Bomb / OOM Exhaustion** | Enforces `12 MiB` max entry size and `80x` compression ratio cap on streamed reads | `rust_core/src/lib.rs` |
| **Arbitrary Code Execution in Math Plots** | Zero `eval` / scripting runtime; curves run through a pure recursive-descent AST evaluator | `lib/engine/math_ast.dart` |
| **Native Crash / Unwind Across FFI** | Every `extern "C"` Rust export is wrapped in `std::panic::catch_unwind` | `rust_core/src/lib.rs` |
| **Corrupt Cache / Interrupted First Boot** | Atomic `.tmp` + rename writes and SHA-256 `bundle_hash` install markers | `PiperEngine.kt`, `BundledVoiceInstaller.kt`, `TutorController` |

---

## Supported Versions

| Version | Supported |
| :--- | :--- |
| `8.x` (Rust + Flutter) | Yes |
| `< 8.0` (Legacy WebView builds) | No |

---

## Reporting a Vulnerability

If you discover a security bug (such as a zip traversal bypass, FFI memory safety issue, or unintended network call):

1. **Do not** open a public issue with exploit details.
2. Use **GitHub Security Advisories** (**Security -> Advisories -> Report a vulnerability**) on this repository.
3. Include reproduction steps, target platform (Android/Linux), and any sample input file if applicable.

We aim to acknowledge reports within 72 hours and ship fixes promptly with credit if desired.
