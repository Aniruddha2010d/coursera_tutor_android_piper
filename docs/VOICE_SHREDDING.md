# Shredded Kokoro Neural Voice Engine Guide

Raw Kokoro ONNX releases weigh **~365 MB** (`model.onnx` FP32 + 11–53 speakers + multilingual `espeak-ng-data`) and generic INT8 builds often suffer from a **4.8 kHz iSTFT quantization whine** or **ARM INT8 rail-pinning** on mobile CPUs.

`tools/shred_kokoro_for_tutor.py` builds a compact, project-specific English tutor engine (~98–108 MB total) that embeds cleanly inside the Bundled Android APK.

---

## What the Shredder Does

1. **Graph Inspection:** Loads `model.onnx`, counts ops/initializers, and emits `shred_analysis_report.json`.
2. **Speaker Pruning (`voices.bin` -> `voices.tutor.bin`):** Keeps only selected English voices (default `1,6` = `af_bella` + `am_michael`, shrinking 11 voices from 5.74 MB to 1.04 MB, or 53 voices in v1.0 from 27.7 MB to 1.04 MB).
3. **ONNX Metadata Rewrite:** Updates `n_speakers`, `speaker_names`, `id2speaker`, and `speaker2id` inside `model.metadata_props` so `sherpa-onnx` validates the pruned `voices.tutor.bin` cleanly.
4. **Whine-Free INT8 Quantization:** Quantizes weights to dynamic `QUInt8` while excluding sensitive waveform-synthesis nodes (`conv_post`, `/decoder/generator/Conv`, `/decoder/generator/Conv_1`, `m_source`, `f0_conv`, `n_conv`, `istft`) so they remain FP32.
5. **English-Only Phonemizer Pruning:** Trims `espeak-ng-data/` from ~16 MB down to ~2.6 MB (core tables + `en` / `gmw/en` dictionaries).
6. **STEM Pronunciation Injection:** Copies `android/app/src/main/assets/tts/kokoro_shredded/tutor_pronunciations.json` (40+ overrides like `PyObject`, `malloc`, `deque`, `Dijkstra`, `BFS`, `DFS`, `heapify`, `memoization`, `zsh`, `ONNX`) and writes `tutor_voice.json` with `bundle_hash`, `speaker_labels`, and an exact `files[]` manifest.

---

## Kokoro `en-v0_19` Speaker Reference

| ID | Code | Label |
| :--- | :--- | :--- |
| `0` | `af` | Heart (Tutor US Female) |
| `1` | `af_bella` | **Bella (Warm US Female)** *(Default #0)* |
| `2` | `af_nicole` | Nicole (Soft US Female) |
| `3` | `af_sarah` | Sarah (Clear US Female) |
| `4` | `af_sky` | Sky (Bright US Female) |
| `5` | `am_adam` | Adam (Deep US Male) |
| `6` | `am_michael` | **Michael (Clear US Male)** *(Default #1)* |
| `7` | `bf_emma` | Emma (British Female) |
| `8` | `bf_isabella` | Isabella (British Female) |
| `9` | `bm_george` | George (British Male) |
| `10` | `bm_lewis` | Lewis (British Male) |

---

## CLI Usage

```zsh
pip install onnx onnxruntime

# Auto-download kokoro-en-v0_19, shred to Bella + Michael, and embed into Android assets
python3 tools/shred_kokoro_for_tutor.py --auto-download --speakers 1,6 --bundle-into-app

# Or shred a local archive and also export a standalone .zip for Settings -> + Import .zip
python3 tools/shred_kokoro_for_tutor.py \
  --input ./kokoro-en-v0_19.tar.bz2 \
  --speakers 1,6 \
  --bundle-into-app \
  --output ./kokoro_tutor_shredded_int8.zip
```

---

## Runtime Safety & Calibration on Android

- **First-Launch Unpack:** `BundledVoiceInstaller.kt` extracts `assets/tts/kokoro_shredded/` once into `filesDir/models/kokoro_bundled/` with a 64 KB buffer and atomic `.installed_meta.json` marker.
- **ARM INT8 Rail-Pinning Guard:** `PcmDspProcessor.isRailPinnedOrDegenerate()` detects saturated garbage chunks and retries cleanly.
- **Generic INT8 De-Whine:** Unpatched third-party INT8 Kokoro models automatically pass through a narrow `Q=28` 4.8 kHz biquad notch filter.
- **Bluetooth Sync Calibration:** Open **Settings -> Voice-Time Sync Calibration** (`-300 ms` to `+300 ms`) to lock karaoke words and animations to wireless earbuds.
- **Ultra-Light Alternative:** The Lite APK also accepts sub-24 MB **KittenTTS** Nano/Mini archives via `Settings -> Neural Voice Engine -> + Import .zip`.
