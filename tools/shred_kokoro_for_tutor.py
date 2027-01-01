#!/usr/bin/env python3
"""
===============================================================================
Coursera Tutor v6 — Automated Kokoro Model Extractor, Analyzer, Shredder & Bundler
File: tools/shred_kokoro_for_tutor.py
===============================================================================

Downloads (or reads locally) the official `kokoro-en-v0_19.tar.bz2` release from
`k2-fsa/sherpa-onnx`, extracts and analyzes its ONNX graph and assets, cuts
everything unnecessary for Coursera Tutor, adds custom DSA/STEM pronunciation
overrides, rewrites ONNX speaker metadata to match pruned `voices.tutor.bin`,
and installs the shredded engine directly into:

    app/src/main/assets/tts/kokoro_shredded/

Key Reductions & Fixes:
  1. Model Weights (~345 MB FP32 -> ~92-105 MB clean INT8):
     - Dynamic QUInt8 quantization with automatic ONNX graph analysis that
       keeps all `conv_post` / `generator` output / `istft` / `sine` nodes in
       FP32, eliminating the sherpa-onnx #4590 4.8 kHz high-pitched whine.
     - Strips ONNX docstrings & unused metadata bloat.
  2. Speaker Voice Pruning (11 speakers 5.74 MB -> 2 tutor voices 1.04 MB;
     or 53 speakers 27.7 MB -> 1.04 MB for v1.0):
     - Keeps only selected English tutor voices (default: `1,6` = `af_bella` +
       `am_michael` for kokoro-en-v0_19).
     - Rewrites `n_speakers`, `speaker_names`, `id2speaker`, and `speaker2id`
       inside the ONNX `metadata_props` so sherpa-onnx validates `voices.tutor.bin`
       with zero size-mismatch crash.
  3. Phonemizer Pruning (`espeak-ng-data/` ~16 MB -> ~2.6 MB):
     - Keeps only core tables + English (`en` / `gmw/en`) dictionaries.
  4. Project Additions:
     - Bundles `tutor_pronunciations.json` (DSA/C/Python/STEM speech rules).
     - Writes `tutor_voice.json` with `bundle_hash`, `speaker_labels`, and an
       exact `files[]` manifest for fast first-launch extraction on Android.
     - Emits `shred_analysis_report.json` with full before/after telemetry.

Usage:
  # Auto-download kokoro-en-v0_19, shred, and embed directly into Android app:
  python3 tools/shred_kokoro_for_tutor.py --auto-download --bundle-into-app

  # Shred a local archive or folder and also emit a standalone importable .zip:
  python3 tools/shred_kokoro_for_tutor.py \
      --input ./kokoro-en-v0_19.tar.bz2 \
      --speakers 1,6 \
      --bundle-into-app \
      --output ./kokoro_tutor_shredded_int8.zip
"""

import argparse
import hashlib
import json
import os
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile
from collections import Counter
from pathlib import Path

DEFAULT_KOKORO_URL = (
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-en-v0_19.tar.bz2"
)

# Official kokoro-en-v0_19 speaker index map (11 English voices, 24000 Hz)
KOKORO_V019_SPEAKERS = {
    0: ("af", "Heart (Tutor US Female)"),
    1: ("af_bella", "Bella (Warm US Female)"),
    2: ("af_nicole", "Nicole (Soft US Female)"),
    3: ("af_sarah", "Sarah (Clear US Female)"),
    4: ("af_sky", "Sky (Bright US Female)"),
    5: ("am_adam", "Adam (Deep US Male)"),
    6: ("am_michael", "Michael (Clear US Male)"),
    7: ("bf_emma", "Emma (British Female)"),
    8: ("bf_isabella", "Isabella (British Female)"),
    9: ("bm_george", "George (British Male)"),
    10: ("bm_lewis", "Lewis (British Male)"),
}

# Every Kokoro speaker voice pack in voices.bin is 510 * 1 * 256 float32 = 522,240 bytes
VOICE_STYLE_FLOATS_PER_SPEAKER = 510 * 256
VOICE_BYTES_PER_SPEAKER = VOICE_STYLE_FLOATS_PER_SPEAKER * 4

# Substrings identifying sensitive waveform-synthesis nodes that MUST stay FP32 (#4590)
FP32_PROTECT_PATTERNS = (
    "conv_post",
    "/decoder/generator/Conv",
    "/decoder/generator/Conv_1",
    "m_source",
    "f0_conv",
    "n_conv",
    "istft",
)

# Minimal English-only espeak-ng-data files required for US/UK English phonemization
ESPEAK_KEEP_PREFIXES = (
    "phontab",
    "phonindex",
    "phondata",
    "intonations",
    "en_dict",
    "lang/en",
    "lang/gmw/en",
    "voices/en",
    "voices/!v/",
)


def dir_size_bytes(path: Path) -> int:
    if path.is_file():
        return path.stat().st_size
    total = 0
    for root, _, files in os.walk(path):
        for fn in files:
            total += (Path(root) / fn).stat().st_size
    return total


def download_file(url: str, dest: Path) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists() and dest.stat().st_size > 10 * 1024 * 1024:
        print(f"[download] Reusing cached archive: {dest} ({dest.stat().st_size / (1024 * 1024):.1f} MB)")
        return dest
    print(f"[download] Fetching {url} -> {dest}")
    req = urllib.request.Request(url, headers={"User-Agent": "CourseraTutor-Shredder/6.0"})
    with urllib.request.urlopen(req, timeout=180) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out, length=256 * 1024)
    print(f"[download] Saved {dest.stat().st_size / (1024 * 1024):.1f} MB")
    return dest


def extract_if_archive(input_path: Path, work_dir: Path) -> Path:
    if input_path.is_dir():
        return input_path
    extract_dir = work_dir / "extracted"
    extract_dir.mkdir(parents=True, exist_ok=True)
    name = input_path.name.lower()
    print(f"[extract] Extracting {input_path.name}...")
    if name.endswith(".tar.bz2") or name.endswith(".tar.gz") or name.endswith(".tgz") or name.endswith(".tar"):
        with tarfile.open(input_path, "r:*") as tf:
            tf.extractall(extract_dir)
    elif name.endswith(".zip"):
        with zipfile.ZipFile(input_path, "r") as zf:
            zf.extractall(extract_dir)
    else:
        raise SystemExit(f"Unsupported archive format: {input_path}")

    # Locate the folder containing model*.onnx and voices.bin
    for candidate in [extract_dir] + [p for p in extract_dir.rglob("*") if p.is_dir()]:
        if list(candidate.glob("*.onnx")) and (candidate / "voices.bin").exists():
            return candidate
    raise SystemExit("Extracted archive did not contain model*.onnx and voices.bin")


def analyze_source_pack(src_dir: Path) -> dict:
    onnx_files = sorted(src_dir.glob("*.onnx"), key=lambda p: p.stat().st_size, reverse=True)
    if not onnx_files:
        raise SystemExit(f"No .onnx file found in {src_dir}")
    src_onnx = onnx_files[0]
    src_voices = src_dir / "voices.bin"
    src_tokens = src_dir / "tokens.txt"
    espeak_dir = src_dir / "espeak-ng-data"

    if not src_voices.exists() or not src_tokens.exists():
        raise SystemExit(f"Missing voices.bin or tokens.txt in {src_dir}")

    voices_bytes = src_voices.stat().st_size
    detected_speakers = voices_bytes // VOICE_BYTES_PER_SPEAKER if voices_bytes >= VOICE_BYTES_PER_SPEAKER else 1
    espeak_files = sum(1 for _ in espeak_dir.rglob("*") if _.is_file()) if espeak_dir.exists() else 0

    report = {
        "source_dir": str(src_dir),
        "source_total_mb": round(dir_size_bytes(src_dir) / (1024 * 1024), 2),
        "onnx_file": src_onnx.name,
        "onnx_mb": round(src_onnx.stat().st_size / (1024 * 1024), 2),
        "voices_mb": round(voices_bytes / (1024 * 1024), 2),
        "detected_speakers": detected_speakers,
        "espeak_mb": round(dir_size_bytes(espeak_dir) / (1024 * 1024), 2) if espeak_dir.exists() else 0.0,
        "espeak_file_count": espeak_files,
        "onnx_graph": {},
    }

    try:
        import onnx

        model = onnx.load(str(src_onnx), load_external_data=False)
        op_counts = Counter(n.op_type for n in model.graph.node)
        meta_props = {p.key: p.value for p in model.metadata_props}
        protected = [
            n.name
            for n in model.graph.node
            if n.name and any(pat.lower() in n.name.lower() for pat in FP32_PROTECT_PATTERNS)
        ]
        report["onnx_graph"] = {
            "ir_version": model.ir_version,
            "node_count": len(model.graph.node),
            "initializer_count": len(model.graph.initializer),
            "top_ops": dict(op_counts.most_common(10)),
            "metadata_keys": sorted(meta_props.keys()),
            "meta_n_speakers": meta_props.get("n_speakers", ""),
            "meta_sample_rate": meta_props.get("sample_rate", "24000"),
            "fp32_protected_nodes_found": len(protected),
            "fp32_protected_sample": protected[:12],
        }
    except ImportError:
        report["onnx_graph"] = {"note": "Install `onnx` (`pip install onnx`) for deep graph inspection"}

    print(
        f"[analyze] Source={report['source_total_mb']} MB | ONNX={report['onnx_mb']} MB | "
        f"Voices={report['detected_speakers']} ({report['voices_mb']} MB) | "
        f"espeak-ng={report['espeak_file_count']} files ({report['espeak_mb']} MB)"
    )
    return report


def prune_voices_bin(
    src_voices: Path,
    dst_voices: Path,
    speaker_ids: list[int],
    orig_speaker_names: list[str],
) -> tuple[list[int], list[str], list[str]]:
    raw = src_voices.read_bytes()
    total_bytes = len(raw)
    if total_bytes % VOICE_BYTES_PER_SPEAKER != 0 or total_bytes < VOICE_BYTES_PER_SPEAKER:
        print(f"[warn] Unexpected voices.bin size ({total_bytes} B); copying verbatim.")
        shutil.copy2(src_voices, dst_voices)
        return [0], ["af"], ["Tutor Voice"]

    total_speakers = total_bytes // VOICE_BYTES_PER_SPEAKER
    valid_ids = [sid for sid in speaker_ids if 0 <= sid < total_speakers]
    if not valid_ids:
        valid_ids = [0]

    kept_codes: list[str] = []
    kept_labels: list[str] = []
    with open(dst_voices, "wb") as out:
        for sid in valid_ids:
            start = sid * VOICE_BYTES_PER_SPEAKER
            out.write(raw[start : start + VOICE_BYTES_PER_SPEAKER])
            if sid < len(orig_speaker_names) and orig_speaker_names[sid]:
                code = orig_speaker_names[sid]
            elif sid in KOKORO_V019_SPEAKERS:
                code = KOKORO_V019_SPEAKERS[sid][0]
            else:
                code = f"speaker_{sid}"
            label = (
                KOKORO_V019_SPEAKERS[sid][1]
                if sid in KOKORO_V019_SPEAKERS and KOKORO_V019_SPEAKERS[sid][0] == code
                else code.replace("_", " ").title()
            )
            kept_codes.append(code)
            kept_labels.append(label)

    print(
        f"[voices] Pruned {total_speakers} -> {len(valid_ids)} speaker(s): {kept_codes} "
        f"({total_bytes / (1024 * 1024):.2f} MB -> {dst_voices.stat().st_size / (1024 * 1024):.2f} MB)"
    )
    return valid_ids, kept_codes, kept_labels


def prune_espeak_data(src_dir: Path, dst_dir: Path) -> int:
    if not src_dir.exists():
        return 0
    dst_dir.mkdir(parents=True, exist_ok=True)
    copied = 0
    for root, _, files in os.walk(src_dir):
        for fn in sorted(files):
            full = Path(root) / fn
            rel = full.relative_to(src_dir).as_posix()
            if any(rel == p or rel.startswith(p) for p in ESPEAK_KEEP_PREFIXES):
                target = dst_dir / rel
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(full, target)
                copied += 1
    print(
        f"[espeak] Pruned to {copied} English-only files "
        f"({dir_size_bytes(src_dir) / (1024 * 1024):.2f} MB -> {dir_size_bytes(dst_dir) / (1024 * 1024):.2f} MB)"
    )
    return copied


def patch_onnx_metadata_and_quantize(
    src_onnx: Path,
    dst_onnx: Path,
    kept_codes: list[str],
    skip_quant: bool,
) -> tuple[bool, list[str]]:
    """
    1. Rewrites ONNX metadata_props (`n_speakers`, `speaker_names`, `id2speaker`,
       `speaker2id`) so sherpa-onnx matches our pruned `voices.tutor.bin`.
    2. Strips node docstrings to shave overhead.
    3. Quantizes weights to dynamic QUInt8 while excluding sensitive decoder /
       conv_post / generator output nodes so audio has zero 4.8 kHz whine.
    """
    protected_nodes: list[str] = []
    prepared_onnx = src_onnx
    temp_patched: Path | None = None

    try:
        import onnx

        model = onnx.load(str(src_onnx))
        for node in model.graph.node:
            node.doc_string = ""
            if node.name and any(pat.lower() in node.name.lower() for pat in FP32_PROTECT_PATTERNS):
                protected_nodes.append(node.name)

        # Update sherpa-onnx Kokoro metadata_props to match pruned speaker table!
        meta_updates = {
            "n_speakers": str(len(kept_codes)),
            "speaker_names": ",".join(kept_codes),
            "id2speaker": ",".join(f"{i}->{c}" for i, c in enumerate(kept_codes)),
            "speaker2id": ",".join(f"{c}->{i}" for i, c in enumerate(kept_codes)),
            "comment": "kokoro-tutor-shredded-en",
        }
        existing = {p.key: p for p in model.metadata_props}
        for k, v in meta_updates.items():
            if k in existing:
                existing[k].value = v
            else:
                p = model.metadata_props.add()
                p.key = k
                p.value = v

        temp_patched = dst_onnx.parent / "_patched_fp32.onnx"
        onnx.save(model, str(temp_patched))
        prepared_onnx = temp_patched
        print(
            f"[onnx] Patched metadata_props (n_speakers={len(kept_codes)}, "
            f"speaker_names={meta_updates['speaker_names']}) & protected {len(protected_nodes)} FP32 decoder nodes"
        )
    except ImportError:
        print("[warn] `onnx` package not installed; metadata_props rewrite skipped. Run: pip install onnx onnxruntime")

    conv_post_safe = False
    if skip_quant or "int8" in src_onnx.name.lower():
        shutil.copy2(prepared_onnx, dst_onnx)
        conv_post_safe = "int8" not in src_onnx.name.lower()
    else:
        try:
            from onnxruntime.quantization import QuantType, quantize_dynamic

            nodes_to_exclude = protected_nodes or [
                "/decoder/generator/Conv",
                "/decoder/generator/Conv_1",
                "/decoder/generator/conv_post/Conv",
            ]
            print(f"[quant] Quantizing -> {dst_onnx.name} (excluding {len(nodes_to_exclude)} sensitive FP32 nodes)...")
            quantize_dynamic(
                model_input=str(prepared_onnx),
                model_output=str(dst_onnx),
                weight_type=QuantType.QUInt8,
                nodes_to_exclude=nodes_to_exclude,
            )
            conv_post_safe = True
            print(
                f"[quant] Reduced ONNX: {src_onnx.stat().st_size / (1024 * 1024):.1f} MB -> "
                f"{dst_onnx.stat().st_size / (1024 * 1024):.1f} MB"
            )
        except ImportError:
            print("[warn] `onnxruntime` not installed; copying unquantized model. Run: pip install onnx onnxruntime")
            shutil.copy2(prepared_onnx, dst_onnx)
            conv_post_safe = True

    if temp_patched and temp_patched.exists():
        temp_patched.unlink()

    return conv_post_safe, protected_nodes


def compute_bundle_hash(stage_dir: Path, rel_files: list[str]) -> str:
    h = hashlib.sha256()
    for rel in sorted(rel_files):
        fp = stage_dir / rel
        h.update(rel.encode("utf-8"))
        h.update(str(fp.stat().st_size).encode("utf-8"))
        with open(fp, "rb") as f:
            h.update(f.read(65536))
    return h.hexdigest()[:16]


def main() -> None:
    ap = argparse.ArgumentParser(description="Download, extract, analyze, shred, and embed Kokoro into Coursera Tutor.")
    ap.add_argument("--input", default="", help="Local Kokoro dir, .tar.bz2, or .zip")
    ap.add_argument("--auto-download", action="store_true", help="Download official kokoro-en-v0_19.tar.bz2 automatically")
    ap.add_argument("--url", default=DEFAULT_KOKORO_URL, help="Kokoro release archive URL")
    ap.add_argument("--cache-dir", default=".kokoro_cache", help="Cache folder for downloaded archive")
    ap.add_argument("--speakers", default="1,6", help="Comma-separated speaker IDs to keep (default: 1,6 = af_bella, am_michael)")
    ap.add_argument("--name", default="Kokoro Tutor", help="Display name inside the app")
    ap.add_argument("--skip-quant", action="store_true", help="Skip INT8 quantization")
    ap.add_argument("--bundle-into-app", action="store_true", help="Copy shredded engine directly into app/src/main/assets/tts/kokoro_shredded/")
    ap.add_argument("--app-asset-dir", default="android/app/src/main/assets/tts/kokoro_shredded", help="Target Android asset directory")
    ap.add_argument("--output", default="", help="Optional standalone .zip path for manual import")
    ap.add_argument("--report", default="shred_analysis_report.json", help="Output analysis JSON path")
    args = ap.parse_args()

    if not args.input and not args.auto_download:
        raise SystemExit("Pass either --input <path> or --auto-download")

    speaker_ids = [int(x.strip()) for x in args.speakers.split(",") if x.strip().isdigit()]
    if not speaker_ids:
        speaker_ids = [1, 6]

    with tempfile.TemporaryDirectory() as tmp_str:
        work_dir = Path(tmp_str)
        if args.input:
            source_archive_or_dir = Path(args.input).resolve()
        else:
            cache_archive = Path(args.cache_dir).resolve() / Path(args.url).name
            source_archive_or_dir = download_file(args.url, cache_archive)

        src_dir = extract_if_archive(source_archive_or_dir, work_dir)
        analysis = analyze_source_pack(src_dir)

        # Read original speaker_names metadata if present
        orig_speaker_names: list[str] = []
        try:
            import onnx
            m_meta = onnx.load(str(src_dir / analysis["onnx_file"]), load_external_data=False)
            for p in m_meta.metadata_props:
                if p.key == "speaker_names":
                    orig_speaker_names = [s.strip() for s in p.value.split(",") if s.strip()]
        except Exception:
            pass

        stage = work_dir / "kokoro_shredded"
        stage.mkdir(parents=True, exist_ok=True)

        src_onnx = src_dir / analysis["onnx_file"]
        src_voices = src_dir / "voices.bin"
        src_tokens = src_dir / "tokens.txt"

        kept_ids, kept_codes, kept_labels = prune_voices_bin(
            src_voices, stage / "voices.tutor.bin", speaker_ids, orig_speaker_names
        )
        shutil.copy2(src_tokens, stage / "tokens.txt")

        # Keep English lexicon if present in source
        for lex in src_dir.glob("*lexicon*en*.txt"):
            shutil.copy2(lex, stage / lex.name)

        espeak_kept = prune_espeak_data(src_dir / "espeak-ng-data", stage / "espeak-ng-data")

        dst_onnx = stage / "model.tutor.int8.onnx"
        conv_post_safe, protected_nodes = patch_onnx_metadata_and_quantize(
            src_onnx, dst_onnx, kept_codes, skip_quant=args.skip_quant
        )

        # Include custom DSA/STEM pronunciations from repo if present
        repo_pron = Path(args.app_asset_dir) / "tutor_pronunciations.json"
        if repo_pron.exists():
            shutil.copy2(repo_pron, stage / "tutor_pronunciations.json")

        # Build exact relative file manifest (before writing tutor_voice.json itself)
        rel_files = sorted(
            p.relative_to(stage).as_posix() for p in stage.rglob("*") if p.is_file()
        )
        bundle_hash = compute_bundle_hash(stage, rel_files)
        rel_files.append("tutor_voice.json")

        tutor_meta = {
            "schema": 6,
            "arch": "kokoro",
            "shredded": True,
            "bundled": True,
            "bundle_hash": bundle_hash,
            "display_name": args.name,
            "model_file": dst_onnx.name,
            "voices_file": "voices.tutor.bin",
            "tokens_file": "tokens.txt",
            "kept_source_speakers": kept_ids,
            "speaker_codes": kept_codes,
            "speaker_labels": kept_labels,
            "num_speakers": len(kept_codes),
            "sample_rate": 24000,
            "conv_post_fp32": conv_post_safe,
            "protected_fp32_node_count": len(protected_nodes),
            "english_only": True,
            "files": sorted(set(rel_files)),
        }
        (stage / "tutor_voice.json").write_text(json.dumps(tutor_meta, indent=2) + "\n", encoding="utf-8")

        shredded_total_mb = round(dir_size_bytes(stage) / (1024 * 1024), 2)
        saved_mb = round(max(0.0, analysis["source_total_mb"] - shredded_total_mb), 2)
        saved_pct = round((saved_mb / max(0.01, analysis["source_total_mb"])) * 100.0, 1)

        analysis["shredded_result"] = {
            "shredded_total_mb": shredded_total_mb,
            "saved_mb": saved_mb,
            "saved_percent": saved_pct,
            "onnx_mb": round(dst_onnx.stat().st_size / (1024 * 1024), 2),
            "voices_mb": round((stage / "voices.tutor.bin").stat().st_size / (1024 * 1024), 2),
            "espeak_files_kept": espeak_kept,
            "kept_speakers": kept_codes,
            "speaker_labels": kept_labels,
            "conv_post_fp32_safe": conv_post_safe,
            "bundle_hash": bundle_hash,
        }
        Path(args.report).write_text(json.dumps(analysis, indent=2) + "\n", encoding="utf-8")
        print(
            f"[summary] Shredded {analysis['source_total_mb']} MB -> {shredded_total_mb} MB "
            f"(saved {saved_mb} MB / {saved_pct}%)"
        )

        if args.bundle_into_app:
            app_dir = Path(args.app_asset_dir)
            if app_dir.exists():
                for child in app_dir.iterdir():
                    if child.name == ".gitkeep":
                        continue
                    if child.is_dir():
                        shutil.rmtree(child)
                    else:
                        child.unlink()
            else:
                app_dir.mkdir(parents=True, exist_ok=True)
            for rel in tutor_meta["files"]:
                src_f = stage / rel
                dst_f = app_dir / rel
                dst_f.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(src_f, dst_f)
            print(f"[bundle] Embedded shredded Kokoro directly into {app_dir} ({len(tutor_meta['files'])} files)")

        if args.output:
            out_zip = Path(args.output).resolve()
            with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
                for rel in tutor_meta["files"]:
                    zf.write(stage / rel, arcname=f"kokoro_tutor_shredded/{rel}")
            print(f"[zip] Wrote standalone importable model archive: {out_zip} ({out_zip.stat().st_size / (1024 * 1024):.1f} MB)")


if __name__ == "__main__":
    main()
