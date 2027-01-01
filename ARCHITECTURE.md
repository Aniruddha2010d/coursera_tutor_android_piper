# System Architecture

Coursera Tutor v8 is engineered around two strict constraints: **100% offline execution** and **predictable bounded memory** on 4–8 GB Android phones and Linux laptops.

## High-Level Data Flow

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                        Flutter GPU Shell (lib/)                         │
│  Desk · Player (StagePainter + Tabs) · Review (SM-2+) · Settings        │
└───────────────────┬─────────────────────────────────┬───────────────────┘
                    │ dart:ffi (C ABI, zero-codegen)  │ MethodChannel / EventChannel (Android)
                    ▼                                 │ Process / espeak-ng (Linux)
┌───────────────────────────────────────┐             ▼
│      Native Rust Core (rust_core/)    │  ┌──────────────────────────────────────┐
│  • 64 KB Streaming .tmd Byte Indexer  │  │  Android Voice Engine (kotlin/)      │
│  • 3-Archive LRU .tutorpack.zip Pool  │  │  • BundledVoiceInstaller (1st boot)  │
│  • Zip-Slip & 80x Zip-Bomb Guard      │  │  • PiperEngine (1-thread actor)      │
│  • Streaming BM25 Full-Text Search    │  │  • 48 MB TPCM PCM16 Disk LRU Cache   │
│  • SM-2+ Scheduler & Speech Chunker   │  │  • VoiceSyncClock (AudioTimestamp)   │
└───────────────────────────────────────┘  └──────────────────────────────────────┘
```

---

## 1. Native Rust Core (`rust_core/src/lib.rs`)

Built as `cdylib`, `staticlib`, and `rlib` with `opt-level = 3`, `lto = true`, and `panic = "unwind"`.

- **Zero-Unwind FFI Boundary:** Every `extern "C"` export (`tutor_core_info`, `tutor_validate_pack`, `tutor_read_pack_text`, `tutor_read_lesson_json`, `tutor_index_tmd`, `tutor_read_tmd_slice`, `tutor_search_pack`, `tutor_compile_speech_plan`, `tutor_sm2_review`, `tutor_close_archive`, `tutor_trim_memory`) executes inside `std::panic::catch_unwind`. Callers always receive valid UTF-8 JSON and free strings with `tutor_free_string`.
- **Constant-RAM `.tmd` Streaming:** `index_tmd_streaming` scans arbitrarily large Markdown decks in a single 64 KB `BufReader` pass, recording `{ byte_offset, byte_length }` per `## ` lesson. Opening a lesson seeks directly to its slice via `read_tmd_byte_slice`.
- **Bounded Archive Pool:** `PackArchivePool` holds at most `MAX_OPEN_ARCHIVES = 3` open `ZipArchive` handles, enforces `MAX_SINGLE_ENTRY_BYTES = 12 MiB`, blocks `..` / absolute paths / backslashes, and rejects entries exceeding an `80x` compression expansion ratio.
- **Pure-Dart Fallback (`lib/bridge/rust_ffi.dart`):** If `libtutor_core.so` is absent during quick UI prototyping, `RustCoreFfi` transparently falls back to streaming Dart implementations so the app never crashes on startup.

---

## 2. Flutter GPU Stage & UI (`lib/`)

- **Zero-Blur Artefact Theme (`lib/theme/artefact_theme.dart`):** Flat matte surfaces with semantic paper/sky/sage/lavender/butter/blush tones. No `BackdropFilter`, no blur shaders, and zero elevation shadow layers.
- **Demand-Driven `StagePainter` (`lib/engine/stage_painter.dart`):** Maps a logical `960 × 460` coordinate space cleanly into any portrait, landscape, or fullscreen viewport. Renders Tutorpack v2 primitives (`rect`, `line`, `curve` + Riemann area rectangles, `equation`, `callout`, `dot`, `code_block`) and `.tmd` auto-layout visualizers (`smart_memory`, `smart_array`, `smart_tree`, `smart_flow`, `smart_compare`). Because Flutter repaints only when `shouldRepaint` detects changed state, the stage drops to **0 fps / 0% GPU** whenever paused or settled.
- **Safe Math Compiler (`lib/engine/math_ast.dart`):** Recursive-descent tokenizer and AST evaluator with a 128-expression cache supporting `+ - * / ^`, implicit multiplication, `sin`, `cos`, `tan`, `log`, `log2`, `log10`, `exp`, `sqrt`, `abs`, `floor`, `ceil`, `round`, `min`, `max`, `pow`, `pi`, and `e`—zero dynamic `eval`.
- **Memory-Capped State (`lib/state/tutor_controller.dart`):** Holds at most 2 parsed lessons in `_lessonLru`, writes all state files (`settings_v8.json`, `catalog_v8.json`, `sm2_v8.json`, `notes_v8.json`, `progress_<packId>.json`) atomically via `.tmp` + rename, and uses monotonic `sessionId` + seek-lock windows to eliminate UI progress jitter during scrubbing.

---

## 3. Android Neural Audio & Hardware Clock (`android/`)

- **Single-Thread Native Actor (`PiperEngine.kt`):** All `sherpa-onnx` `OfflineTts` creation, inference, and disposal calls happen exclusively on `tutor-tts-synth` (`maxNumSentences = 1`, thread count clamped to `<= 2`, or `1` on low-RAM devices). Uses synchronous `engine.generate()` to avoid JNI callback threading faults.
- **Micro-Chunking & DSP Pipeline:** `SpeechTextPreprocessor` splits segments on `[pause=ms]` tags and natural punctuation into `<= 165`-character chunks, applies custom overrides from `tutor_pronunciations.json`, and normalizes C/Python/Big-O syntax. `PcmDspProcessor` trims dead silence, checks for ARM INT8 rail-pinning (retrying cleanly on degenerate tensors), applies a narrow 4.8 kHz biquad notch on unpatched generic INT8 Kokoro models, applies RMS normalization + soft `tanh` limiting + 6 ms edge fades, and caches compact PCM16 frames in a 48 MB `TPCM` disk LRU cache.
- **Bounded Prefetch Queue:** `ArrayBlockingQueue(2)` holds only the active chunk plus 1 lookahead chunk—never buffering whole lessons in RAM.
- **Hardware A/V Presentation Clock (`VoiceSyncClock.kt`):** Polls `AudioTrack.getTimestamp(AudioTimestamp)` every 250 ms with 32-bit wrap-safe `getPlaybackHeadPosition()` fallback and user-calibrated `-300 ms .. +300 ms` Bluetooth offset. Distributes each chunk's exact synthesized PCM duration across words using syllable and punctuation weighting for accurate karaoke captions.
- **First-Launch Voice Unpacking (`BundledVoiceInstaller.kt`):** Streams `assets/tts/kokoro_shredded/` (stored uncompressed via `noCompress`) to `filesDir/models/kokoro_bundled/` in 64 KB chunks using an atomic `.installed_meta.json` hash marker.
- **OS Hygiene (`MainActivity.kt`):** Integrates `AudioFocus` (auto-duck/pause), `ACTION_AUDIO_BECOMING_NOISY` (headphone unplug pause), `MediaSession` lockscreen/Bluetooth buttons, Picture-in-Picture, fullscreen system-bar hiding, and `onTrimMemory()` cascading cleanup.
