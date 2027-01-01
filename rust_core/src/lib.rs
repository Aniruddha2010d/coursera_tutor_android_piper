//! ============================================================================
//! Coursera Tutor — Panic-Safe Native Rust Core & JNI Bridge
//! File: rust_core/src/lib.rs
//! ============================================================================
//!
//! Built for `com.tutor.coursera.RustBridge` (Android JNI, aarch64 / armv7 / x86_64).
//!
//! Core Engineering Guarantees:
//!  1. ZERO-UNWIND JNI SAFETY:
//!     Every `extern "system"` JNI function is wrapped in `catch_unwind` via
//!     `jni_json_result` / `jni_bytes_result`. Corrupted zips, bad UTF-8, or
//!     unexpected JSON schemas return structured `{"ok":false,"error":...}`
//!     payloads instead of aborting the JVM with SIGABRT.
//!  2. BOUNDED MEMORY LAZY .TUTORPACK.ZIP ENGINE:
//!     - Never extracts or caches all 36 lessons / SVGs in RAM.
//!     - Holds a bounded LRU pool of open `ZipArchive<File>` handles (max 3).
//!     - Enforces zip-slip path sanitization & zip-bomb expansion ratio caps.
//!     - Flexible `ManifestV2` deserialization handles `total_hours` whether
//!       encoded as integer, float, or numeric string (fixes u32/float crash).
//!     - Exposes `on_trim_memory(level)` to drop open file handles & search
//!       indexes immediately when Android signals memory pressure.
//!  3. HIGH-PERFORMANCE TUTOR SUBSYSTEMS:
//!     - BM25 lesson/formula/trap/quiz search engine (streams 1 lesson at a time).
//!     - Tutorpack v2 `[pause=ms]` + DSA/C/Python/Science speech normalizer &
//!       <=165-char Kokoro micro-chunker with phoneme-budget estimation.
//!     - SM-2+ spaced-repetition scheduler with mastery & retention analytics.
//!     - Fast PCM16 RMS/peak/VAD analyzer & fuzzy voice-command parser.
//!
//! Expected Cargo.toml dependencies:
//!   jni = "0.21"
//!   serde = { version = "1.0", features = ["derive"] }
//!   serde_json = "1.0"
//!   zip = { version = "2.2", default-features = false, features = ["deflate"] }

#![allow(non_snake_case)]

use serde::{Deserialize, Deserializer, Serialize};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet, VecDeque};
use std::fs::File;
use std::io::Read;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Component, Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};
use zip::ZipArchive;

// ============================================================================
// CONSTANTS & MEMORY BUDGETS
// ============================================================================

const CORE_VERSION: &str = "8.0.0-rust-flutter-ffi";
const MAX_OPEN_ARCHIVES: usize = 3;
const MAX_SINGLE_ENTRY_BYTES: u64 = 12 * 1024 * 1024; // 12 MiB cap per entry
const MAX_ZIP_EXPANSION_RATIO: u64 = 80; // zip-bomb guard
const MAX_MANIFEST_BYTES: u64 = 2 * 1024 * 1024;
const MAX_SEARCH_CACHE_PACKS: usize = 2;
const DEFAULT_MAX_CHUNK_CHARS: usize = 165;

// ============================================================================
// ERROR MODEL & FLEXIBLE SERDE HELPERS
// ============================================================================

#[derive(Debug, Clone, Serialize)]
pub struct CoreError {
    pub code: String,
    pub message: String,
}

impl CoreError {
    pub fn new(code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            code: code.into(),
            message: message.into(),
        }
    }
}

type CoreResult<T> = Result<T, CoreError>;

fn deserialize_flexible_f64<'de, D>(deserializer: D) -> Result<f64, D::Error>
where
    D: Deserializer<'de>,
{
    let val = Option::<Value>::deserialize(deserializer)?;
    match val {
        None | Some(Value::Null) => Ok(0.0),
        Some(Value::Number(n)) => Ok(n.as_f64().unwrap_or(0.0)),
        Some(Value::String(s)) => Ok(s.trim().parse::<f64>().unwrap_or(0.0)),
        _ => Ok(0.0),
    }
}

fn deserialize_flexible_u32<'de, D>(deserializer: D) -> Result<u32, D::Error>
where
    D: Deserializer<'de>,
{
    let val = Option::<Value>::deserialize(deserializer)?;
    match val {
        None | Some(Value::Null) => Ok(0),
        Some(Value::Number(n)) => {
            if let Some(u) = n.as_u64() {
                Ok(u.min(u32::MAX as u64) as u32)
            } else if let Some(f) = n.as_f64() {
                Ok(f.max(0.0).round() as u32)
            } else {
                Ok(0)
            }
        }
        Some(Value::String(s)) => Ok(s.trim().parse::<f64>().unwrap_or(0.0).max(0.0).round() as u32),
        _ => Ok(0),
    }
}

fn now_epoch_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

// ============================================================================
// TUTORPACK V2 DATA MODELS (100% COMPATIBLE WITH COMPLETE_DSA_C_PYTHON)
// ============================================================================

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PreferredVoice {
    #[serde(default = "default_engine")]
    pub engine: String,
    #[serde(default, deserialize_with = "deserialize_flexible_u32")]
    pub sid: u32,
    #[serde(default = "default_speed", deserialize_with = "deserialize_flexible_f64")]
    pub speed: f64,
}

fn default_engine() -> String {
    "kokoro".to_string()
}

fn default_speed() -> f64 {
    1.0
}

impl Default for PreferredVoice {
    fn default() -> Self {
        Self {
            engine: default_engine(),
            sid: 0,
            speed: 1.0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ManifestLessonRef {
    #[serde(default, deserialize_with = "deserialize_flexible_u32")]
    pub index: u32,
    #[serde(default)]
    pub id: String,
    #[serde(default, deserialize_with = "deserialize_flexible_u32")]
    pub hour: u32,
    #[serde(default, rename = "hourTitle")]
    pub hour_title: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub section: String,
    #[serde(default)]
    pub pages: String,
    #[serde(default)]
    pub duration: String,
    #[serde(default)]
    pub entry: String,
    #[serde(default, rename = "sceneCount", deserialize_with = "deserialize_flexible_u32")]
    pub scene_count: u32,
    #[serde(default, rename = "quizCount", deserialize_with = "deserialize_flexible_u32")]
    pub quiz_count: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ManifestV2 {
    #[serde(default = "default_schema_ver", deserialize_with = "deserialize_flexible_u32")]
    pub schema_version: u32,
    #[serde(default)]
    pub course_id: String,
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub subtitle: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub subject: String,
    #[serde(default, deserialize_with = "deserialize_flexible_f64")]
    pub total_hours: f64,
    #[serde(default = "default_stage_theme")]
    pub default_stage_theme: String,
    #[serde(default)]
    pub preferred_voice: PreferredVoice,
    #[serde(default)]
    pub lessons: Vec<ManifestLessonRef>,
}

fn default_schema_ver() -> u32 {
    2
}

fn default_stage_theme() -> String {
    "3b1b_slate".to_string()
}

impl ManifestV2 {
    pub fn resolved_course_id(&self, fallback: &str) -> String {
        let raw = if !self.course_id.trim().is_empty() {
            self.course_id.trim()
        } else if !self.id.trim().is_empty() {
            self.id.trim()
        } else {
            fallback
        };
        sanitize_identifier(raw)
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct PackValidationReport {
    pub valid: bool,
    pub course_id: String,
    pub title: String,
    pub subtitle: String,
    pub author: String,
    pub subject: String,
    pub schema_version: u32,
    pub total_hours: f64,
    pub default_stage_theme: String,
    pub preferred_voice: PreferredVoice,
    pub archive_bytes: u64,
    pub uncompressed_bytes: u64,
    pub entry_count: usize,
    pub lesson_count: usize,
    pub diagram_count: usize,
    pub warnings: Vec<String>,
}

// ============================================================================
// SUBSYSTEM 1: BOUNDED LRU ZIP ARCHIVE POOL (ZERO-COPY LAZY STREAMING)
// ============================================================================

struct CachedZipEntry {
    #[allow(dead_code)]
    path: PathBuf,
    archive: ZipArchive<File>,
    root_prefix: String,
    last_used_seq: u64,
}

struct PackArchivePool {
    entries: HashMap<String, CachedZipEntry>,
    access_seq: u64,
}

impl PackArchivePool {
    fn new() -> Self {
        Self {
            entries: HashMap::with_capacity(MAX_OPEN_ARCHIVES + 1),
            access_seq: 0,
        }
    }

    fn get_or_open(&mut self, zip_path: &str) -> CoreResult<&mut CachedZipEntry> {
        let key = zip_path.to_string();
        self.access_seq = self.access_seq.wrapping_add(1);
        let seq = self.access_seq;

        if self.entries.contains_key(&key) {
            let entry = self.entries.get_mut(&key).unwrap();
            entry.last_used_seq = seq;
            return Ok(entry);
        }

        // Evict least-recently-used open ZipArchive if pool is full
        while self.entries.len() >= MAX_OPEN_ARCHIVES {
            if let Some(evict_key) = self
                .entries
                .iter()
                .min_by_key(|(_, v)| v.last_used_seq)
                .map(|(k, _)| k.clone())
            {
                self.entries.remove(&evict_key);
            } else {
                break;
            }
        }

        let path = PathBuf::from(zip_path);
        let file = File::open(&path).map_err(|e| {
            CoreError::new("ZIP_OPEN_FAILED", format!("Failed to open archive '{}': {}", zip_path, e))
        })?;

        let mut archive = ZipArchive::new(file).map_err(|e| {
            CoreError::new("ZIP_INVALID", format!("Invalid zip archive '{}': {}", zip_path, e))
        })?;

        let root_prefix = detect_manifest_prefix(&mut archive);

        self.entries.insert(
            key.clone(),
            CachedZipEntry {
                path,
                archive,
                root_prefix,
                last_used_seq: seq,
            },
        );
        Ok(self.entries.get_mut(&key).unwrap())
    }

    fn close_path(&mut self, zip_path: &str) {
        self.entries.remove(zip_path);
    }

    fn evict_all(&mut self) -> usize {
        let count = self.entries.len();
        self.entries.clear();
        count
    }

    fn open_count(&self) -> usize {
        self.entries.len()
    }
}

static ARCHIVE_POOL: OnceLock<Mutex<PackArchivePool>> = OnceLock::new();

fn pool() -> &'static Mutex<PackArchivePool> {
    ARCHIVE_POOL.get_or_init(|| Mutex::new(PackArchivePool::new()))
}

fn detect_manifest_prefix(archive: &mut ZipArchive<File>) -> String {
    for i in 0..archive.len() {
        if let Ok(entry) = archive.by_index_raw(i) {
            let name = entry.name().trim_start_matches('/');
            if name.eq_ignore_ascii_case("manifest.json") {
                return String::new();
            }
            if name.to_ascii_lowercase().ends_with("/manifest.json") {
                if let Some(pos) = name.rfind('/') {
                    return format!("{}/", &name[..pos]);
                }
            }
        }
    }
    String::new()
}

fn normalize_safe_relative_path(raw: &str) -> CoreResult<String> {
    let trimmed = raw.trim().trim_start_matches('/');
    if trimmed.is_empty() {
        return Err(CoreError::new("INVALID_PATH", "Entry path cannot be empty"));
    }
    if trimmed.contains('\\') || trimmed.contains('\0') {
        return Err(CoreError::new("INVALID_PATH", "Illegal path separator or null byte"));
    }
    let p = Path::new(trimmed);
    let mut parts = Vec::new();
    for comp in p.components() {
        match comp {
            Component::Normal(os) => {
                let s = os
                    .to_str()
                    .ok_or_else(|| CoreError::new("INVALID_PATH", "Non-UTF8 path component"))?;
                parts.push(s);
            }
            Component::CurDir => {}
            Component::ParentDir | Component::RootDir | Component::Prefix(_) => {
                return Err(CoreError::new(
                    "PATH_TRAVERSAL_BLOCKED",
                    format!("Rejected unsafe zip entry path: {}", raw),
                ));
            }
        }
    }
    if parts.is_empty() {
        return Err(CoreError::new("INVALID_PATH", "Normalized path is empty"));
    }
    Ok(parts.join("/"))
}

fn read_zip_entry_bytes_bounded(
    entry_wrap: &mut CachedZipEntry,
    relative_path: &str,
    max_bytes: u64,
) -> CoreResult<Vec<u8>> {
    let clean = normalize_safe_relative_path(relative_path)?;
    let prefixed = if entry_wrap.root_prefix.is_empty() {
        clean.clone()
    } else {
        format!("{}{}", entry_wrap.root_prefix, clean)
    };

    // Fast exact lookup first
    let found_index = if let Some(idx) = find_zip_entry_index(&mut entry_wrap.archive, &prefixed) {
        Some(idx)
    } else if !entry_wrap.root_prefix.is_empty() {
        find_zip_entry_index(&mut entry_wrap.archive, &clean)
    } else {
        None
    };

    let idx = found_index.ok_or_else(|| {
        CoreError::new(
            "ENTRY_NOT_FOUND",
            format!("Entry '{}' not found in archive", clean),
        )
    })?;

    let mut file = entry_wrap.archive.by_index(idx).map_err(|e| {
        CoreError::new("ZIP_READ_ERROR", format!("Failed reading '{}': {}", clean, e))
    })?;

    if file.is_dir() {
        return Err(CoreError::new("ENTRY_IS_DIR", format!("'{}' is a directory", clean)));
    }

    let declared_uncompressed = file.size();
    let declared_compressed = file.compressed_size().max(1);
    if declared_uncompressed > max_bytes {
        return Err(CoreError::new(
            "ENTRY_TOO_LARGE",
            format!(
                "Entry '{}' exceeds memory safety limit ({} > {} bytes)",
                clean, declared_uncompressed, max_bytes
            ),
        ));
    }
    if declared_uncompressed > 256 * 1024
        && (declared_uncompressed / declared_compressed) > MAX_ZIP_EXPANSION_RATIO
    {
        return Err(CoreError::new(
            "ZIP_BOMB_BLOCKED",
            format!("Rejected suspicious compression ratio for '{}'", clean),
        ));
    }

    let capacity = (declared_uncompressed as usize).min(max_bytes as usize);
    let mut out = Vec::with_capacity(capacity);
    let mut limited = (&mut file).take(max_bytes + 1);
    limited.read_to_end(&mut out).map_err(|e| {
        CoreError::new("ZIP_IO_ERROR", format!("I/O error reading '{}': {}", clean, e))
    })?;

    if out.len() as u64 > max_bytes {
        return Err(CoreError::new(
            "ENTRY_TOO_LARGE",
            format!("Actual decompressed stream for '{}' exceeded {} bytes", clean, max_bytes),
        ));
    }
    Ok(out)
}

fn find_zip_entry_index(archive: &mut ZipArchive<File>, target: &str) -> Option<usize> {
    // Single-pass header scan (zero decompression, compatible across zip 0.6 / 1.x / 2.x):
    // prefers exact match, falls back to case-insensitive match.
    let mut ci_match: Option<usize> = None;
    for i in 0..archive.len() {
        if let Ok(raw) = archive.by_index_raw(i) {
            let name = raw.name().trim_start_matches('/');
            if name == target {
                return Some(i);
            }
            if ci_match.is_none() && name.eq_ignore_ascii_case(target) {
                ci_match = Some(i);
            }
        }
    }
    ci_match
}

pub fn validate_tutorpack_archive(zip_path: &str) -> CoreResult<PackValidationReport> {
    let meta = std::fs::metadata(zip_path).map_err(|e| {
        CoreError::new("FILE_NOT_FOUND", format!("Archive not accessible: {}", e))
    })?;
    let archive_bytes = meta.len();

    let mut guard = pool().lock().unwrap_or_else(|e| e.into_inner());
    let entry_wrap = guard.get_or_open(zip_path)?;

    let mut entry_count = 0usize;
    let mut lesson_count = 0usize;
    let mut diagram_count = 0usize;
    let mut uncompressed_bytes = 0u64;
    let mut warnings = Vec::new();

    for i in 0..entry_wrap.archive.len() {
        let raw = entry_wrap.archive.by_index_raw(i).map_err(|e| {
            CoreError::new("ZIP_CORRUPT", format!("Corrupt zip header at index {}: {}", i, e))
        })?;
        let name = raw.name();
        if name.contains("..") || name.starts_with('/') || name.contains('\\') {
            return Err(CoreError::new(
                "PATH_TRAVERSAL_BLOCKED",
                format!("Archive contains unsafe path: {}", name),
            ));
        }
        if !raw.is_dir() {
            entry_count += 1;
            uncompressed_bytes = uncompressed_bytes.saturating_add(raw.size());
            let lower = name.to_ascii_lowercase();
            if lower.contains("lessons/") && lower.ends_with(".json") {
                lesson_count += 1;
            } else if lower.ends_with(".svg") || lower.ends_with(".png") || lower.ends_with(".webp") {
                diagram_count += 1;
            }
        }
    }

    let manifest_bytes = read_zip_entry_bytes_bounded(entry_wrap, "manifest.json", MAX_MANIFEST_BYTES)?;
    let manifest_str = String::from_utf8(manifest_bytes).map_err(|e| {
        CoreError::new("MANIFEST_ENCODING", format!("manifest.json is not valid UTF-8: {}", e))
    })?;
    let manifest: ManifestV2 = serde_json::from_str(&manifest_str).map_err(|e| {
        CoreError::new("MANIFEST_PARSE_ERROR", format!("Failed to parse manifest.json: {}", e))
    })?;

    if manifest.lessons.is_empty() && lesson_count == 0 {
        warnings.push("Archive contains no lessons in manifest or lessons/ directory".to_string());
    }
    if manifest.lessons.len() != lesson_count && lesson_count > 0 {
        warnings.push(format!(
            "Manifest lists {} lessons while archive contains {} lesson JSON files",
            manifest.lessons.len(),
            lesson_count
        ));
    }

    let fallback_name = Path::new(zip_path)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("course");
    let course_id = manifest.resolved_course_id(fallback_name);

    Ok(PackValidationReport {
        valid: true,
        course_id: course_id.clone(),
        title: if manifest.title.trim().is_empty() {
            course_id
        } else {
            manifest.title.clone()
        },
        subtitle: manifest.subtitle,
        author: manifest.author,
        subject: if manifest.subject.is_empty() {
            "general".to_string()
        } else {
            manifest.subject
        },
        schema_version: manifest.schema_version,
        total_hours: manifest.total_hours,
        default_stage_theme: manifest.default_stage_theme,
        preferred_voice: manifest.preferred_voice,
        archive_bytes,
        uncompressed_bytes,
        entry_count,
        lesson_count: lesson_count.max(manifest.lessons.len()),
        diagram_count,
        warnings,
    })
}

pub fn read_pack_text(zip_path: &str, relative_path: &str) -> CoreResult<String> {
    let mut guard = pool().lock().unwrap_or_else(|e| e.into_inner());
    let entry_wrap = guard.get_or_open(zip_path)?;
    let bytes = read_zip_entry_bytes_bounded(entry_wrap, relative_path, MAX_SINGLE_ENTRY_BYTES)?;
    String::from_utf8(bytes).map_err(|e| {
        CoreError::new("UTF8_ERROR", format!("Entry '{}' is not UTF-8: {}", relative_path, e))
    })
}

pub fn read_pack_bytes(zip_path: &str, relative_path: &str) -> CoreResult<Vec<u8>> {
    let mut guard = pool().lock().unwrap_or_else(|e| e.into_inner());
    let entry_wrap = guard.get_or_open(zip_path)?;
    read_zip_entry_bytes_bounded(entry_wrap, relative_path, MAX_SINGLE_ENTRY_BYTES)
}

pub fn read_lesson_json(zip_path: &str, lesson_id: &str) -> CoreResult<String> {
    let clean = sanitize_identifier(lesson_id);
    let candidate = format!("lessons/{}.json", clean);
    match read_pack_text(zip_path, &candidate) {
        Ok(text) => Ok(text),
        Err(_) => read_pack_text(zip_path, lesson_id),
    }
}

/// Returns only a single scene + lesson header metadata without sending the full
/// lesson payload across JNI when memory is tight.
pub fn read_lesson_scene_slice(zip_path: &str, lesson_id: &str, scene_index: usize) -> CoreResult<String> {
    let raw = read_lesson_json(zip_path, lesson_id)?;
    let parsed: Value = serde_json::from_str(&raw)
        .map_err(|e| CoreError::new("LESSON_JSON_INVALID", format!("Malformed lesson JSON: {}", e)))?;

    let scenes = parsed
        .get("scenes")
        .and_then(|s| s.as_array())
        .ok_or_else(|| CoreError::new("SCENES_MISSING", "Lesson has no scenes array"))?;

    if scenes.is_empty() {
        return Err(CoreError::new("SCENES_EMPTY", "Lesson scenes array is empty"));
    }

    let idx = scene_index.min(scenes.len() - 1);
    let slice = json!({
        "id": parsed.get("id").cloned().unwrap_or(Value::Null),
        "title": parsed.get("title").cloned().unwrap_or(Value::Null),
        "hour": parsed.get("hour").cloned().unwrap_or(Value::Null),
        "hourTitle": parsed.get("hourTitle").cloned().unwrap_or(Value::Null),
        "formula": parsed.get("formula").cloned().unwrap_or(Value::Null),
        "trap": parsed.get("trap").cloned().unwrap_or(Value::Null),
        "sceneIndex": idx,
        "sceneCount": scenes.len(),
        "scene": scenes[idx]
    });
    Ok(slice.to_string())
}

// ============================================================================
// SUBSYSTEM 2: STREAMING BM25 LESSON SEARCH ENGINE (LOW PEAK RAM)
// ============================================================================

#[derive(Debug, Clone)]
struct IndexedDoc {
    lesson_id: String,
    lesson_title: String,
    section: String,
    scene_index: Option<usize>,
    kind: String, // "lesson" | "scene" | "formula" | "trap" | "quiz"
    snippet: String,
    term_freqs: HashMap<String, u32>,
    doc_len: u32,
}

struct PackSearchIndex {
    zip_path: String,
    docs: Vec<IndexedDoc>,
    doc_freq: HashMap<String, u32>,
    avg_doc_len: f64,
    #[allow(dead_code)]
    built_at_ms: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct SearchHit {
    pub lesson_id: String,
    pub lesson_title: String,
    pub section: String,
    pub scene_index: Option<usize>,
    pub kind: String,
    pub score: f64,
    pub snippet: String,
}

struct SearchIndexCache {
    entries: VecDeque<PackSearchIndex>,
}

impl SearchIndexCache {
    fn new() -> Self {
        Self {
            entries: VecDeque::with_capacity(MAX_SEARCH_CACHE_PACKS + 1),
        }
    }

    fn clear(&mut self) -> usize {
        let n = self.entries.len();
        self.entries.clear();
        n
    }

    fn get_or_build(&mut self, zip_path: &str) -> CoreResult<&PackSearchIndex> {
        if let Some(pos) = self.entries.iter().position(|e| e.zip_path == zip_path) {
            return Ok(&self.entries[pos]);
        }

        let built = build_pack_search_index(zip_path)?;
        while self.entries.len() >= MAX_SEARCH_CACHE_PACKS {
            self.entries.pop_front();
        }
        self.entries.push_back(built);
        Ok(self.entries.back().unwrap())
    }
}

static SEARCH_CACHE: OnceLock<Mutex<SearchIndexCache>> = OnceLock::new();

fn search_cache() -> &'static Mutex<SearchIndexCache> {
    SEARCH_CACHE.get_or_init(|| Mutex::new(SearchIndexCache::new()))
}

fn tokenize_for_search(text: &str) -> Vec<String> {
    let mut tokens = Vec::new();
    let mut current = String::new();
    for ch in text.chars() {
        if ch.is_alphanumeric() || ch == '_' || ch == '+' {
            for lc in ch.to_lowercase() {
                current.push(lc);
            }
        } else if !current.is_empty() {
            if current.len() >= 2 {
                tokens.push(std::mem::take(&mut current));
            } else {
                current.clear();
            }
        }
    }
    if current.len() >= 2 {
        tokens.push(current);
    }
    tokens
}

fn push_indexed_doc(
    docs: &mut Vec<IndexedDoc>,
    doc_freq: &mut HashMap<String, u32>,
    lesson_id: &str,
    lesson_title: &str,
    section: &str,
    scene_index: Option<usize>,
    kind: &str,
    text: &str,
) {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return;
    }
    let tokens = tokenize_for_search(trimmed);
    if tokens.is_empty() {
        return;
    }
    let mut tf: HashMap<String, u32> = HashMap::new();
    for t in &tokens {
        *tf.entry(t.clone()).or_insert(0) += 1;
    }
    for term in tf.keys() {
        *doc_freq.entry(term.clone()).or_insert(0) += 1;
    }

    let snippet = if trimmed.chars().count() > 160 {
        let s: String = trimmed.chars().take(157).collect();
        format!("{}...", s)
    } else {
        trimmed.to_string()
    };

    docs.push(IndexedDoc {
        lesson_id: lesson_id.to_string(),
        lesson_title: lesson_title.to_string(),
        section: section.to_string(),
        scene_index,
        kind: kind.to_string(),
        snippet,
        term_freqs: tf,
        doc_len: tokens.len() as u32,
    });
}

/// Streams lessons one-by-one from the zip archive, indexes them into compact term
/// frequency maps, and immediately drops each lesson's JSON DOM to keep peak RAM tiny.
fn build_pack_search_index(zip_path: &str) -> CoreResult<PackSearchIndex> {
    let manifest_raw = read_pack_text(zip_path, "manifest.json")?;
    let manifest: ManifestV2 = serde_json::from_str(&manifest_raw)
        .map_err(|e| CoreError::new("MANIFEST_PARSE_ERROR", format!("{}", e)))?;

    let mut docs = Vec::new();
    let mut doc_freq = HashMap::new();

    for lref in &manifest.lessons {
        let entry_path = if !lref.entry.trim().is_empty() {
            lref.entry.clone()
        } else {
            format!("lessons/{}.json", sanitize_identifier(&lref.id))
        };

        let lesson_text = match read_pack_text(zip_path, &entry_path) {
            Ok(s) => s,
            Err(_) => continue,
        };
        let lesson: Value = match serde_json::from_str(&lesson_text) {
            Ok(v) => v,
            Err(_) => continue,
        };

        let lid = lesson
            .get("id")
            .and_then(|v| v.as_str())
            .unwrap_or(&lref.id);
        let ltitle = lesson
            .get("title")
            .and_then(|v| v.as_str())
            .unwrap_or(&lref.title);
        let section = lesson
            .get("section")
            .and_then(|v| v.as_str())
            .unwrap_or(&lref.section);

        push_indexed_doc(&mut docs, &mut doc_freq, lid, ltitle, section, None, "lesson", ltitle);

        if let Some(formula) = lesson.get("formula").and_then(|v| v.as_str()) {
            push_indexed_doc(&mut docs, &mut doc_freq, lid, ltitle, section, None, "formula", formula);
        }
        if let Some(trap) = lesson.get("trap").and_then(|v| v.as_str()) {
            push_indexed_doc(&mut docs, &mut doc_freq, lid, ltitle, section, None, "trap", trap);
        }
        if let Some(notes) = lesson.get("notes").and_then(|v| v.as_array()) {
            let joined: String = notes
                .iter()
                .filter_map(|n| n.as_str())
                .collect::<Vec<_>>()
                .join(" ");
            if !joined.is_empty() {
                push_indexed_doc(&mut docs, &mut doc_freq, lid, ltitle, section, None, "notes", &joined);
            }
        }
        if let Some(scenes) = lesson.get("scenes").and_then(|v| v.as_array()) {
            for (s_idx, sc) in scenes.iter().enumerate() {
                let mut combined = String::new();
                if let Some(t) = sc.get("title").and_then(|v| v.as_str()) {
                    combined.push_str(t);
                    combined.push(' ');
                }
                if let Some(h) = sc.get("heading").and_then(|v| v.as_str()) {
                    combined.push_str(h);
                    combined.push(' ');
                }
                if let Some(bullets) = sc.get("bullets").and_then(|v| v.as_array()) {
                    for b in bullets.iter().filter_map(|v| v.as_str()) {
                        combined.push_str(b);
                        combined.push(' ');
                    }
                }
                if let Some(segs) = sc.get("segments").and_then(|v| v.as_array()) {
                    for seg in segs {
                        if let Some(txt) = seg.get("text").and_then(|v| v.as_str()) {
                            combined.push_str(txt);
                            combined.push(' ');
                        }
                    }
                }
                push_indexed_doc(
                    &mut docs,
                    &mut doc_freq,
                    lid,
                    ltitle,
                    section,
                    Some(s_idx),
                    "scene",
                    &combined,
                );
            }
        }
        if let Some(quizzes) = lesson.get("quizzes").and_then(|v| v.as_array()) {
            for q in quizzes {
                if let Some(q_text) = q.get("q").and_then(|v| v.as_str()) {
                    push_indexed_doc(&mut docs, &mut doc_freq, lid, ltitle, section, None, "quiz", q_text);
                }
            }
        }
        // `lesson` and `lesson_text` drop here at loop end -> bounded RAM!
    }

    let total_len: u64 = docs.iter().map(|d| d.doc_len as u64).sum();
    let avg_doc_len = if docs.is_empty() {
        1.0
    } else {
        (total_len as f64) / (docs.len() as f64)
    };

    Ok(PackSearchIndex {
        zip_path: zip_path.to_string(),
        docs,
        doc_freq,
        avg_doc_len,
        built_at_ms: now_epoch_ms(),
    })
}

pub fn search_pack_bm25(zip_path: &str, query: &str, limit: usize) -> CoreResult<Vec<SearchHit>> {
    let q_tokens = tokenize_for_search(query);
    if q_tokens.is_empty() {
        return Ok(Vec::new());
    }
    let unique_q: HashSet<String> = q_tokens.into_iter().collect();

    let mut cache = search_cache().lock().unwrap_or_else(|e| e.into_inner());
    let idx = cache.get_or_build(zip_path)?;

    let n_docs = idx.docs.len().max(1) as f64;
    let k1 = 1.35_f64;
    let b = 0.72_f64;

    let mut hits = Vec::new();
    for doc in &idx.docs {
        let mut score = 0.0_f64;
        for term in &unique_q {
            if let Some(&tf_raw) = doc.term_freqs.get(term) {
                let tf = tf_raw as f64;
                let df = *idx.doc_freq.get(term).unwrap_or(&1) as f64;
                let idf = ((n_docs - df + 0.5) / (df + 0.5) + 1.0).ln();
                let denom = tf + k1 * (1.0 - b + b * (doc.doc_len as f64 / idx.avg_doc_len));
                score += idf * ((tf * (k1 + 1.0)) / denom.max(1e-6));
            }
        }
        if score > 0.0 {
            let kind_boost = match doc.kind.as_str() {
                "lesson" => 1.35,
                "formula" => 1.25,
                "trap" => 1.15,
                _ => 1.0,
            };
            hits.push(SearchHit {
                lesson_id: doc.lesson_id.clone(),
                lesson_title: doc.lesson_title.clone(),
                section: doc.section.clone(),
                scene_index: doc.scene_index,
                kind: doc.kind.clone(),
                score: ((score * kind_boost) * 1000.0).round() / 1000.0,
                snippet: doc.snippet.clone(),
            });
        }
    }

    hits.sort_by(|a, b| b.score.partial_cmp(&a.score).unwrap_or(std::cmp::Ordering::Equal));
    hits.truncate(limit.clamp(1, 50));
    Ok(hits)
}

// ============================================================================
// SUBSYSTEM 3: TUTORPACK V2 SPEECH NORMALIZER & KOKORO MICRO-CHUNKER
// ============================================================================

#[derive(Debug, Clone, Serialize)]
#[serde(tag = "kind")]
pub enum CompiledSpeechAtom {
    #[serde(rename = "spoken")]
    Spoken {
        segment_index: usize,
        atom_index: usize,
        spoken_text: String,
        display_clause: String,
        estimated_ms: u64,
        estimated_phonemes: usize,
    },
    #[serde(rename = "silence")]
    Silence {
        segment_index: usize,
        atom_index: usize,
        duration_ms: u64,
    },
}

#[derive(Debug, Clone, Serialize)]
pub struct CompiledSpeechPlan {
    pub segment_count: usize,
    pub atom_count: usize,
    pub total_estimated_ms: u64,
    pub atoms: Vec<CompiledSpeechAtom>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawSegmentInput {
    #[serde(default)]
    pub text: String,
}

pub fn compile_speech_plan(
    segments: &[RawSegmentInput],
    speed: f64,
    max_chunk_chars: usize,
) -> CompiledSpeechPlan {
    let safe_speed = speed.clamp(0.5, 2.25);
    let budget = max_chunk_chars.clamp(60, 260);
    let mut atoms = Vec::new();
    let mut total_ms = 0u64;

    for (seg_idx, seg) in segments.iter().enumerate() {
        let mut atom_idx = 0usize;
        let parsed_parts = split_pause_directives(&seg.text);

        if parsed_parts.is_empty() {
            atoms.push(CompiledSpeechAtom::Silence {
                segment_index: seg_idx,
                atom_index: 0,
                duration_ms: 250,
            });
            total_ms += 250;
            continue;
        }

        for part in parsed_parts {
            match part {
                PausePart::SilenceMs(ms) => {
                    let scaled = ((ms as f64) / safe_speed.sqrt()).round().clamp(50.0, 2500.0) as u64;
                    atoms.push(CompiledSpeechAtom::Silence {
                        segment_index: seg_idx,
                        atom_index: atom_idx,
                        duration_ms: scaled,
                    });
                    atom_idx += 1;
                    total_ms += scaled;
                }
                PausePart::Text(fragment) => {
                    for sentence in split_sentences(&fragment) {
                        for clause in split_clause_to_budget(&sentence, budget) {
                            let spoken = normalize_dsa_and_stem_text(&clause);
                            if spoken.is_empty() {
                                continue;
                            }
                            let words = spoken.split_whitespace().count().max(1);
                            let est_ms = ((words as f64 * 385.0) / safe_speed)
                                .round()
                                .clamp(320.0, 18000.0) as u64;
                            // Rough English phoneme estimate (~0.85 * char count, kept well below Kokoro's 510 limit)
                            let est_phonemes = ((spoken.chars().count() as f64) * 0.85).ceil() as usize;
                            atoms.push(CompiledSpeechAtom::Spoken {
                                segment_index: seg_idx,
                                atom_index: atom_idx,
                                spoken_text: spoken,
                                display_clause: clause,
                                estimated_ms: est_ms,
                                estimated_phonemes: est_phonemes,
                            });
                            atom_idx += 1;
                            total_ms += est_ms;
                        }
                    }
                }
            }
        }
    }

    CompiledSpeechPlan {
        segment_count: segments.len(),
        atom_count: atoms.len(),
        total_estimated_ms: total_ms,
        atoms,
    }
}

enum PausePart {
    Text(String),
    SilenceMs(u64),
}

fn split_pause_directives(input: &str) -> Vec<PausePart> {
    let mut out = Vec::new();
    let bytes = input.as_bytes();
    let mut cursor = 0usize;
    let mut i = 0usize;

    while i < bytes.len() {
        if bytes[i] == b'[' {
            if let Some(rel_end) = input[i..].find(']') {
                let tag_inner = input[i + 1..i + rel_end].trim();
                let lower = tag_inner.to_ascii_lowercase();
                if let Some(rest) = lower.strip_prefix("pause") {
                    let rest_trim = rest.trim();
                    if let Some(val_str) = rest_trim.strip_prefix('=') {
                        if let Ok(ms) = val_str.trim().parse::<u64>() {
                            let before = input[cursor..i].trim();
                            if !before.is_empty() {
                                out.push(PausePart::Text(before.to_string()));
                            }
                            out.push(PausePart::SilenceMs(ms.clamp(60, 2500)));
                            cursor = i + rel_end + 1;
                            i = cursor;
                            continue;
                        }
                    }
                }
            }
        }
        i += 1;
    }

    if cursor < input.len() {
        let tail = input[cursor..].trim();
        if !tail.is_empty() {
            out.push(PausePart::Text(tail.to_string()));
        }
    }
    out
}

fn split_sentences(text: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut buf = String::new();
    let chars: Vec<char> = text.chars().collect();
    for (idx, &ch) in chars.iter().enumerate() {
        buf.push(ch);
        let is_term = matches!(ch, '.' | '?' | '!' | ';');
        let next_is_space_or_end = idx + 1 >= chars.len() || chars[idx + 1].is_whitespace();
        let prev_is_digit = idx > 0 && chars[idx - 1].is_ascii_digit();
        let next_is_digit = idx + 1 < chars.len() && chars[idx + 1].is_ascii_digit();

        // Don't split on decimal numbers like 3.14 or O(1.5)
        if is_term && next_is_space_or_end && !(ch == '.' && prev_is_digit && next_is_digit) {
            let s = buf.trim().to_string();
            if !s.is_empty() {
                out.push(s);
            }
            buf.clear();
        }
    }
    let rem = buf.trim().to_string();
    if !rem.is_empty() {
        out.push(rem);
    }
    out
}

fn split_clause_to_budget(sentence: &str, max_chars: usize) -> Vec<String> {
    let clean = collapse_whitespace(sentence);
    if clean.chars().count() <= max_chars {
        return vec![clean];
    }

    // Split along commas / em-dashes first, then word-wrap if any clause still exceeds budget
    let mut pieces = Vec::new();
    let mut cur = String::new();
    for ch in clean.chars() {
        cur.push(ch);
        if matches!(ch, ',' | ':' | '—' | '–') {
            pieces.push(cur.trim().to_string());
            cur.clear();
        }
    }
    if !cur.trim().is_empty() {
        pieces.push(cur.trim().to_string());
    }

    let mut chunks = Vec::new();
    let mut acc = String::new();
    for piece in pieces {
        if piece.chars().count() > max_chars {
            if !acc.is_empty() {
                chunks.push(std::mem::take(&mut acc));
            }
            for word in piece.split_whitespace() {
                if !acc.is_empty() && acc.chars().count() + 1 + word.chars().count() > max_chars {
                    chunks.push(std::mem::take(&mut acc));
                }
                if !acc.is_empty() {
                    acc.push(' ');
                }
                acc.push_str(word);
            }
            if !acc.is_empty() {
                chunks.push(std::mem::take(&mut acc));
            }
        } else if acc.is_empty() {
            acc = piece;
        } else if acc.chars().count() + 1 + piece.chars().count() <= max_chars {
            acc.push(' ');
            acc.push_str(&piece);
        } else {
            chunks.push(std::mem::take(&mut acc));
            acc = piece;
        }
    }
    if !acc.is_empty() {
        chunks.push(acc);
    }
    chunks
}

pub fn normalize_dsa_and_stem_text(input: &str) -> String {
    let mut s = input
        .replace('`', "")
        .replace("**", "")
        .replace("__", "")
        .replace("C++", "C plus plus")
        .replace("C11", "C eleven")
        .replace("PyLong", "Pie Long")
        .replace("PyObject*", "Pie Object pointer")
        .replace("PyObject", "Pie Object")
        .replace("MAXN", "max N")
        .replace("[:]", "full slice")
        .replace("!=", " not equal to ")
        .replace("==", " equals ")
        .replace("<=", " less than or equal to ")
        .replace(">=", " greater than or equal to ")
        .replace("<<", " shifted left by ")
        .replace(">>", " shifted right by ")
        .replace("->", " arrow ")
        .replace("::", " scope ")
        .replace("&&", " and ")
        .replace("||", " or ")
        .replace("O(1)", "big O of one")
        .replace("O(n)", "big O of n")
        .replace("O(log n)", "big O of log n")
        .replace("O(n log n)", "big O of n log n")
        .replace("O(n^2)", "big O of n squared")
        .replace("O(V + E)", "big O of V plus E")
        .replace("O(V+E)", "big O of V plus E")
        .replace("sizeof(", "size of ")
        .replace('^', " to the power of ")
        .replace('|', ", ")
        .replace('·', ", ")
        .replace('[', " ")
        .replace(']', " ")
        .replace('{', " ")
        .replace('}', " ");

    // Normalize "~25x" -> "about 25 times"
    s = s.replace('~', "about ");
    collapse_whitespace(&s)
}

fn collapse_whitespace(s: &str) -> String {
    s.split_whitespace().collect::<Vec<_>>().join(" ")
}

// ============================================================================
// SUBSYSTEM 4: SM-2+ SPACED REPETITION & MASTERY SCHEDULER
// ============================================================================

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Sm2Card {
    pub card_id: String,
    #[serde(default)]
    pub course_id: String,
    #[serde(default)]
    pub lesson_id: String,
    #[serde(default = "default_ease")]
    pub ease_factor: f64,
    #[serde(default)]
    pub interval_days: u32,
    #[serde(default)]
    pub repetitions: u32,
    #[serde(default)]
    pub lapses: u32,
    #[serde(default)]
    pub total_reviews: u32,
    #[serde(default)]
    pub correct_reviews: u32,
    #[serde(default)]
    pub last_review_ms: u64,
    #[serde(default)]
    pub due_at_ms: u64,
}

fn default_ease() -> f64 {
    2.5
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct Sm2DeckState {
    #[serde(default)]
    pub cards: HashMap<String, Sm2Card>,
    #[serde(default)]
    pub streak_days: u32,
    #[serde(default)]
    pub last_study_day_epoch: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct Sm2ReviewOutcome {
    pub card: Sm2Card,
    pub due_count: usize,
    pub mastery_percent: f64,
    pub streak_days: u32,
}

/// Applies SM-2+ scheduling (`quality` in 0..=5: 0=blackout, 3=hard, 4=good, 5=easy).
pub fn apply_sm2_review(
    deck: &mut Sm2DeckState,
    card_id: &str,
    course_id: &str,
    lesson_id: &str,
    quality: u8,
    now_ms: u64,
) -> Sm2ReviewOutcome {
    let q = quality.min(5);
    let card = deck
        .cards
        .entry(card_id.to_string())
        .or_insert_with(|| Sm2Card {
            card_id: card_id.to_string(),
            course_id: course_id.to_string(),
            lesson_id: lesson_id.to_string(),
            ease_factor: 2.5,
            interval_days: 0,
            repetitions: 0,
            lapses: 0,
            total_reviews: 0,
            correct_reviews: 0,
            last_review_ms: 0,
            due_at_ms: now_ms,
        });

    card.total_reviews += 1;
    card.last_review_ms = now_ms;

    if q < 3 {
        card.repetitions = 0;
        card.interval_days = 1;
        card.lapses += 1;
        card.ease_factor = (card.ease_factor - 0.20).max(1.30);
    } else {
        card.correct_reviews += 1;
        card.repetitions += 1;
        card.interval_days = match card.repetitions {
            1 => 1,
            2 => 6,
            _ => {
                let raw = (card.interval_days as f64) * card.ease_factor;
                let bonus = if q == 5 { 1.15 } else if q == 3 { 0.85 } else { 1.0 };
                (raw * bonus).round().clamp(1.0, 365.0) as u32
            }
        };
        let qf = q as f64;
        let delta = 0.1 - (5.0 - qf) * (0.08 + (5.0 - qf) * 0.02);
        card.ease_factor = (card.ease_factor + delta).clamp(1.30, 3.00);
    }

    const DAY_MS: u64 = 86_400_000;
    card.due_at_ms = now_ms.saturating_add((card.interval_days as u64) * DAY_MS);
    let updated_card = card.clone();

    // Update daily study streak
    let today_day = now_ms / DAY_MS;
    if deck.last_study_day_epoch == 0 {
        deck.streak_days = 1;
    } else if today_day == deck.last_study_day_epoch + 1 {
        deck.streak_days += 1;
    } else if today_day > deck.last_study_day_epoch + 1 {
        deck.streak_days = 1;
    }
    deck.last_study_day_epoch = today_day;

    let due_count = deck
        .cards
        .values()
        .filter(|c| c.due_at_ms <= now_ms)
        .count();

    let mastered = deck
        .cards
        .values()
        .filter(|c| c.repetitions >= 2 && c.ease_factor >= 2.0)
        .count();
    let mastery_percent = if deck.cards.is_empty() {
        0.0
    } else {
        ((mastered as f64 / deck.cards.len() as f64) * 1000.0).round() / 10.0
    };

    Sm2ReviewOutcome {
        card: updated_card,
        due_count,
        mastery_percent,
        streak_days: deck.streak_days,
    }
}

pub fn get_due_sm2_cards(deck: &Sm2DeckState, course_filter: Option<&str>, now_ms: u64, limit: usize) -> Vec<Sm2Card> {
    let mut due: Vec<Sm2Card> = deck
        .cards
        .values()
        .filter(|c| {
            c.due_at_ms <= now_ms
                && course_filter
                    .map(|cf| cf.is_empty() || c.course_id == cf)
                    .unwrap_or(true)
        })
        .cloned()
        .collect();

    due.sort_by_key(|c| (c.due_at_ms, std::cmp::Reverse(c.lapses)));
    due.truncate(limit.clamp(1, 100));
    due
}

// ============================================================================
// SUBSYSTEM 5: PCM16 VAD / ENERGY ANALYZER & FUZZY VOICE COMMAND PARSER
// ============================================================================

#[derive(Debug, Clone, Serialize)]
pub struct PcmAnalysis {
    pub sample_count: usize,
    pub rms_linear: f32,
    pub rms_dbfs: f32,
    pub peak_linear: f32,
    pub is_speech: bool,
    pub clipping_samples: usize,
}

pub fn analyze_pcm16_frame(samples: &[i16], speech_dbfs_threshold: f32) -> PcmAnalysis {
    if samples.is_empty() {
        return PcmAnalysis {
            sample_count: 0,
            rms_linear: 0.0,
            rms_dbfs: -96.0,
            peak_linear: 0.0,
            is_speech: false,
            clipping_samples: 0,
        };
    }

    let mut sum_sq = 0.0_f64;
    let mut peak = 0_i32;
    let mut clips = 0usize;
    for &s in samples {
        let a = (s as i32).abs();
        if a > peak {
            peak = a;
        }
        if a >= 32760 {
            clips += 1;
        }
        let norm = (s as f64) / 32768.0;
        sum_sq += norm * norm;
    }

    let rms = (sum_sq / (samples.len() as f64)).sqrt() as f32;
    let dbfs = if rms > 1e-5 {
        20.0 * rms.log10()
    } else {
        -96.0
    };
    let peak_lin = (peak as f32 / 32768.0).clamp(0.0, 1.0);

    PcmAnalysis {
        sample_count: samples.len(),
        rms_linear: rms,
        rms_dbfs: dbfs,
        peak_linear: peak_lin,
        is_speech: dbfs >= speech_dbfs_threshold,
        clipping_samples: clips,
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct VoiceCommandMatch {
    pub matched: bool,
    pub command: String,
    pub confidence: f32,
    pub normalized_transcript: String,
}

pub fn parse_voice_command_fuzzy(transcript: &str) -> VoiceCommandMatch {
    let norm = collapse_whitespace(&transcript.to_ascii_lowercase());
    if norm.is_empty() {
        return VoiceCommandMatch {
            matched: false,
            command: "none".to_string(),
            confidence: 0.0,
            normalized_transcript: norm,
        };
    }

    let table: &[(&str, &[&str])] = &[
        ("pause", &["pause", "stop", "hold on", "wait"]),
        ("play", &["play", "resume", "continue", "start"]),
        ("next", &["next", "skip", "forward"]),
        ("prev", &["previous", "back", "rewind", "go back"]),
        ("repeat", &["repeat", "again", "say again"]),
        ("speed_up", &["faster", "speed up", "quicker"]),
        ("speed_down", &["slower", "slow down"]),
        ("bookmark", &["bookmark", "save this", "mark this"]),
        ("quiz", &["quiz", "test me", "question"]),
        ("fullscreen", &["fullscreen", "full screen", "expand"]),
    ];

    // Exact phrase substring hit
    for (cmd, phrases) in table {
        for phrase in *phrases {
            if norm.contains(phrase) {
                return VoiceCommandMatch {
                    matched: true,
                    command: (*cmd).to_string(),
                    confidence: 0.96,
                    normalized_transcript: norm,
                };
            }
        }
    }

    // Fuzzy edit-distance fallback for single-word noisy ASR transcripts
    let words: Vec<&str> = norm.split_whitespace().collect();
    let mut best_cmd = "none";
    let mut best_conf = 0.0_f32;
    for w in words {
        if w.len() < 4 {
            continue;
        }
        for (cmd, phrases) in table {
            for phrase in *phrases {
                if phrase.contains(' ') {
                    continue;
                }
                let dist = levenshtein_distance(w, phrase);
                let max_len = w.len().max(phrase.len()) as f32;
                let sim = 1.0 - (dist as f32 / max_len);
                if sim >= 0.72 && sim > best_conf {
                    best_conf = sim;
                    best_cmd = cmd;
                }
            }
        }
    }

    VoiceCommandMatch {
        matched: best_conf >= 0.72,
        command: best_cmd.to_string(),
        confidence: best_conf,
        normalized_transcript: norm,
    }
}

fn levenshtein_distance(a: &str, b: &str) -> usize {
    let av: Vec<char> = a.chars().collect();
    let bv: Vec<char> = b.chars().collect();
    let mut prev: Vec<usize> = (0..=bv.len()).collect();
    let mut curr = vec![0usize; bv.len() + 1];

    for (i, &ca) in av.iter().enumerate() {
        curr[0] = i + 1;
        for (j, &cb) in bv.iter().enumerate() {
            let cost = usize::from(ca != cb);
            curr[j + 1] = (prev[j + 1] + 1).min(curr[j] + 1).min(prev[j] + cost);
        }
        std::mem::swap(&mut prev, &mut curr);
    }
    prev[bv.len()]
}

fn sanitize_identifier(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '_' || c == '-' {
                c
            } else {
                '_'
            }
        })
        .collect();
    let trimmed = cleaned.trim_matches('_');
    if trimmed.is_empty() {
        "pack".to_string()
    } else {
        trimmed.to_string()
    }
}


// ============================================================================
// SUBSYSTEM 6: STREAMING .TMD (TUTOR MARKDOWN DECK) MULTI-GB BYTE-OFFSET INDEXER
// ============================================================================

#[derive(Debug, Clone, Serialize)]
pub struct TmdLessonIndex {
    pub index: usize,
    pub id: String,
    pub hour: u32,
    pub hour_title: String,
    pub title: String,
    pub section: String,
    pub duration: String,
    pub byte_offset: u64,
    pub byte_length: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct TmdDeckToc {
    pub schema_version: u32,
    pub format: String,
    pub course_id: String,
    pub title: String,
    pub subtitle: String,
    pub author: String,
    pub subject: String,
    pub total_hours: f64,
    pub default_stage_theme: String,
    pub file_bytes: u64,
    pub lessons: Vec<TmdLessonIndex>,
}

/// Scans an arbitrarily large `.tmd` file (even multi-GB) with a single 64KB
/// streaming BufReader pass and records exact byte offsets for every `## ` lesson.
pub fn index_tmd_streaming(file_path: &str) -> CoreResult<TmdDeckToc> {
    use std::io::{BufRead, BufReader};

    let file = File::open(file_path)
        .map_err(|e| CoreError::new("TMD_OPEN_FAILED", format!("Cannot open {}: {}", file_path, e)))?;
    let file_bytes = file.metadata().map(|m| m.len()).unwrap_or(0);
    let mut reader = BufReader::with_capacity(64 * 1024, file);

    let mut fm: HashMap<String, String> = HashMap::new();
    let mut lessons: Vec<TmdLessonIndex> = Vec::new();
    let mut in_fm = false;
    let mut in_code = false;
    let mut line_num = 0usize;
    let mut byte_cursor: u64 = 0;

    let mut cur_hour = 1u32;
    let mut cur_hour_title = "Core Foundations".to_string();
    let mut open_start: Option<u64> = None;
    let mut open_id = String::new();
    let mut open_title = String::new();
    let mut open_section = String::new();
    let mut open_duration = "15 min".to_string();

    let mut line_buf = String::new();
    loop {
        line_buf.clear();
        let line_start = byte_cursor;
        let read_n = reader
            .read_line(&mut line_buf)
            .map_err(|e| CoreError::new("TMD_READ_ERR", e.to_string()))?;
        if read_n == 0 {
            break;
        }
        byte_cursor += read_n as u64;
        line_num += 1;
        let trimmed = line_buf.trim();

        if line_num == 1 && trimmed == "---" {
            in_fm = true;
            continue;
        }
        if in_fm {
            if trimmed == "---" {
                in_fm = false;
                continue;
            }
            if let Some(pos) = trimmed.find(':') {
                let k = trimmed[..pos].trim().to_ascii_lowercase();
                let v = trimmed[pos + 1..].trim().trim_matches(|c| c == '"' || c == '\'').to_string();
                fm.insert(k, v);
            }
            continue;
        }

        if trimmed.starts_with("```") {
            in_code = !in_code;
            continue;
        }
        if in_code {
            continue;
        }

        if trimmed.starts_with("# ") && !trimmed.starts_with("## ") {
            let rest = trimmed[2..].trim();
            let lower = rest.to_ascii_lowercase();
            if lower.starts_with("hour ") || lower.starts_with("module ") || lower.starts_with("unit ") {
                let parts: Vec<&str> = rest.splitn(2, |c| c == ':' || c == '-' || c == '·').collect();
                let num = parts[0]
                    .split_whitespace()
                    .nth(1)
                    .and_then(|s| s.parse::<u32>().ok())
                    .unwrap_or(cur_hour);
                cur_hour = num;
                cur_hour_title = parts.get(1).map(|s| s.trim().to_string()).unwrap_or_else(|| format!("Module {}", num));
            }
            continue;
        }

        if trimmed.starts_with("## ") && !trimmed.starts_with("### ") {
            if let Some(start_off) = open_start {
                lessons.push(TmdLessonIndex {
                    index: lessons.len(),
                    id: open_id.clone(),
                    hour: cur_hour,
                    hour_title: cur_hour_title.clone(),
                    title: open_title.clone(),
                    section: open_section.clone(),
                    duration: open_duration.clone(),
                    byte_offset: start_off,
                    byte_length: line_start.saturating_sub(start_off),
                });
            }
            open_start = Some(line_start);
            let head = trimmed[3..].trim();
            let next_idx = lessons.len() + 1;
            if let Some(pos) = head.find(|c| c == ':' || c == '|' || c == '·') {
                let left = head[..pos].trim().trim_start_matches("Lesson ").trim();
                let right = head[pos + 1..].trim();
                open_id = if !left.is_empty() && left.len() <= 16 {
                    sanitize_identifier(left)
                } else {
                    format!("L{:02}", next_idx)
                };
                open_title = if right.is_empty() { head.to_string() } else { right.to_string() };
            } else {
                open_id = format!("L{:02}", next_idx);
                open_title = head.to_string();
            }
            open_section = format!("{}.{}", cur_hour, next_idx);
            open_duration = "15 min".to_string();
        } else if open_start.is_some() && trimmed.to_ascii_lowercase().starts_with("@duration ") {
            open_duration = trimmed[10..].trim().to_string();
        }
    }

    if let Some(start_off) = open_start {
        lessons.push(TmdLessonIndex {
            index: lessons.len(),
            id: open_id,
            hour: cur_hour,
            hour_title: cur_hour_title,
            title: open_title,
            section: open_section,
            duration: open_duration,
            byte_offset: start_off,
            byte_length: file_bytes.saturating_sub(start_off),
        });
    }

    let fallback = Path::new(file_path).file_stem().and_then(|s| s.to_str()).unwrap_or("course");
    let course_id = sanitize_identifier(fm.get("course_id").or_else(|| fm.get("id")).map(|s| s.as_str()).unwrap_or(fallback));
    let title = fm.get("title").cloned().unwrap_or_else(|| course_id.clone());
    let subtitle = fm.get("subtitle").cloned().unwrap_or_else(|| format!("{} Streaming TMD Lessons", lessons.len()));
    let total_hours = fm
        .get("total_hours")
        .and_then(|s| s.parse::<f64>().ok())
        .unwrap_or_else(|| (lessons.len() as f64 * 0.25).max(0.5));

    Ok(TmdDeckToc {
        schema_version: 4,
        format: "tmd".to_string(),
        course_id,
        title,
        subtitle,
        author: fm.get("author").cloned().unwrap_or_else(|| "Offline Tutor Studio".to_string()),
        subject: fm.get("subject").cloned().unwrap_or_else(|| "cs".to_string()),
        total_hours,
        default_stage_theme: fm.get("theme").cloned().unwrap_or_else(|| "3b1b_slate".to_string()),
        file_bytes,
        lessons,
    })
}

pub fn read_tmd_byte_slice(file_path: &str, byte_offset: u64, byte_length: u64) -> CoreResult<String> {
    use std::io::{Seek, SeekFrom};
    let capped = byte_length.min(MAX_SINGLE_ENTRY_BYTES) as usize;
    let mut f = File::open(file_path)
        .map_err(|e| CoreError::new("TMD_OPEN_FAILED", e.to_string()))?;
    f.seek(SeekFrom::Start(byte_offset))
        .map_err(|e| CoreError::new("TMD_SEEK_FAILED", e.to_string()))?;
    let mut buf = vec![0u8; capped];
    let n = f.read(&mut buf).map_err(|e| CoreError::new("TMD_READ_ERR", e.to_string()))?;
    buf.truncate(n);
    String::from_utf8(buf).map_err(|e| CoreError::new("UTF8_ERROR", e.to_string()))
}



// ============================================================================
// SUBSYSTEM 7: PANIC-SAFE C ABI EXPORTS FOR FLUTTER `dart:ffi` (ANDROID + LINUX)
// ============================================================================

use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_double, c_int, c_longlong};

fn read_cstr(ptr: *const c_char) -> CoreResult<String> {
    if ptr.is_null() {
        return Ok(String::new());
    }
    unsafe { CStr::from_ptr(ptr) }
        .to_str()
        .map(|s| s.to_string())
        .map_err(|e| CoreError::new("FFI_UTF8_ERR", e.to_string()))
}

fn into_cstr_ptr(s: String) -> *mut c_char {
    let clean = s.replace('\0', "");
    CString::new(clean)
        .unwrap_or_else(|_| CString::new(r#"{"ok":false,"error":{"code":"FFI_CSTR"}}"#).unwrap())
        .into_raw()
}

fn ffi_guarded_json<F>(f: F) -> *mut c_char
where
    F: FnOnce() -> CoreResult<Value>,
{
    let payload = match catch_unwind(AssertUnwindSafe(f)) {
        Ok(Ok(val)) => json!({ "ok": true, "data": val }).to_string(),
        Ok(Err(err)) => json!({ "ok": false, "error": err }).to_string(),
        Err(_) => json!({
            "ok": false,
            "error": { "code": "RUST_PANIC_CAUGHT", "message": "Panic caught safely inside tutor_core" }
        })
        .to_string(),
    };
    into_cstr_ptr(payload)
}

fn ffi_guarded_raw<F>(f: F) -> *mut c_char
where
    F: FnOnce() -> CoreResult<String>,
{
    let payload = match catch_unwind(AssertUnwindSafe(f)) {
        Ok(Ok(s)) => s,
        Ok(Err(err)) => json!({ "ok": false, "error": err }).to_string(),
        Err(_) => json!({
            "ok": false,
            "error": { "code": "RUST_PANIC_CAUGHT", "message": "Panic caught safely inside tutor_core" }
        })
        .to_string(),
    };
    into_cstr_ptr(payload)
}

#[no_mangle]
pub extern "C" fn tutor_free_string(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe {
            let _ = CString::from_raw(ptr);
        }
    }
}

#[no_mangle]
pub extern "C" fn tutor_core_info() -> *mut c_char {
    ffi_guarded_json(|| {
        let open_archives = pool().lock().map(|p| p.open_count()).unwrap_or(0);
        let cached_indexes = search_cache().lock().map(|c| c.entries.len()).unwrap_or(0);
        Ok(json!({
            "version": CORE_VERSION,
            "maxOpenArchives": MAX_OPEN_ARCHIVES,
            "openArchives": open_archives,
            "cachedSearchIndexes": cached_indexes,
            "maxSingleEntryBytes": MAX_SINGLE_ENTRY_BYTES
        }))
    })
}

#[no_mangle]
pub extern "C" fn tutor_validate_pack(zip_path: *const c_char) -> *mut c_char {
    ffi_guarded_json(|| {
        let path = read_cstr(zip_path)?;
        let report = validate_tutorpack_archive(&path)?;
        serde_json::to_value(report).map_err(|e| CoreError::new("SER_ERR", e.to_string()))
    })
}

#[no_mangle]
pub extern "C" fn tutor_read_pack_text(zip_path: *const c_char, entry_path: *const c_char) -> *mut c_char {
    ffi_guarded_raw(|| {
        let path = read_cstr(zip_path)?;
        let entry = read_cstr(entry_path)?;
        read_pack_text(&path, &entry)
    })
}

#[no_mangle]
pub extern "C" fn tutor_read_lesson_json(zip_path: *const c_char, lesson_id: *const c_char) -> *mut c_char {
    ffi_guarded_raw(|| {
        let path = read_cstr(zip_path)?;
        let lid = read_cstr(lesson_id)?;
        read_lesson_json(&path, &lid)
    })
}

#[no_mangle]
pub extern "C" fn tutor_index_tmd(tmd_path: *const c_char) -> *mut c_char {
    ffi_guarded_json(|| {
        let path = read_cstr(tmd_path)?;
        let toc = index_tmd_streaming(&path)?;
        serde_json::to_value(toc).map_err(|e| CoreError::new("SER_ERR", e.to_string()))
    })
}

#[no_mangle]
pub extern "C" fn tutor_read_tmd_slice(
    tmd_path: *const c_char,
    byte_offset: c_longlong,
    byte_length: c_longlong,
) -> *mut c_char {
    ffi_guarded_raw(|| {
        let path = read_cstr(tmd_path)?;
        read_tmd_byte_slice(&path, byte_offset.max(0) as u64, byte_length.max(0) as u64)
    })
}

#[no_mangle]
pub extern "C" fn tutor_search_pack(
    zip_path: *const c_char,
    query: *const c_char,
    limit: c_int,
) -> *mut c_char {
    ffi_guarded_json(|| {
        let path = read_cstr(zip_path)?;
        let q = read_cstr(query)?;
        let hits = search_pack_bm25(&path, &q, limit.clamp(1, 50) as usize)?;
        serde_json::to_value(hits).map_err(|e| CoreError::new("SER_ERR", e.to_string()))
    })
}

#[no_mangle]
pub extern "C" fn tutor_compile_speech_plan(
    segments_json: *const c_char,
    speed: c_double,
    max_chunk_chars: c_int,
) -> *mut c_char {
    ffi_guarded_json(|| {
        let raw = read_cstr(segments_json)?;
        let segs: Vec<RawSegmentInput> =
            serde_json::from_str(&raw).map_err(|e| CoreError::new("PARSE_ERR", e.to_string()))?;
        let budget = if max_chunk_chars <= 0 { DEFAULT_MAX_CHUNK_CHARS } else { max_chunk_chars as usize };
        let plan = compile_speech_plan(&segs, speed, budget);
        serde_json::to_value(plan).map_err(|e| CoreError::new("SER_ERR", e.to_string()))
    })
}

#[no_mangle]
pub extern "C" fn tutor_sm2_review(
    deck_json: *const c_char,
    card_id: *const c_char,
    course_id: *const c_char,
    lesson_id: *const c_char,
    quality: c_int,
    now_ms: c_longlong,
) -> *mut c_char {
    ffi_guarded_json(|| {
        let raw_deck = read_cstr(deck_json)?;
        let cid = read_cstr(card_id)?;
        let course = read_cstr(course_id)?;
        let lesson = read_cstr(lesson_id)?;
        let mut deck: Sm2DeckState = if raw_deck.trim().is_empty() || raw_deck.trim() == "{}" {
            Sm2DeckState::default()
        } else {
            serde_json::from_str(&raw_deck).unwrap_or_default()
        };
        let ts = if now_ms > 0 { now_ms as u64 } else { now_epoch_ms() };
        let outcome = apply_sm2_review(&mut deck, &cid, &course, &lesson, quality.clamp(0, 5) as u8, ts);
        Ok(json!({ "outcome": outcome, "deck": deck }))
    })
}

#[no_mangle]
pub extern "C" fn tutor_close_archive(zip_path: *const c_char) -> c_int {
    match catch_unwind(AssertUnwindSafe(|| {
        if let Ok(path) = read_cstr(zip_path) {
            if let Ok(mut p) = pool().lock() {
                p.close_path(&path);
                return 1;
            }
        }
        0
    })) {
        Ok(v) => v,
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "C" fn tutor_trim_memory(level: c_int) -> *mut c_char {
    ffi_guarded_json(|| {
        let closed_zips = pool().lock().map(|mut p| p.evict_all()).unwrap_or(0);
        let cleared_indexes = if level >= 10 {
            search_cache().lock().map(|mut c| c.clear()).unwrap_or(0)
        } else {
            0
        };
        Ok(json!({
            "level": level,
            "closedArchives": closed_zips,
            "clearedSearchIndexes": cleared_indexes
        }))
    })
}

// ============================================================================
// UNIT TESTS (`cargo test`)
// ============================================================================

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn manifest_accepts_float_and_int_total_hours() {
        let float_json = r#"{"schema_version":2,"course_id":"dsa","title":"DSA","total_hours":12.5,"lessons":[]}"#;
        let int_json = r#"{"schema_version":"2","course_id":"dsa","title":"DSA","total_hours":12,"lessons":[]}"#;
        let m1: ManifestV2 = serde_json::from_str(float_json).unwrap();
        let m2: ManifestV2 = serde_json::from_str(int_json).unwrap();
        assert!((m1.total_hours - 12.5).abs() < 1e-6);
        assert!((m2.total_hours - 12.0).abs() < 1e-6);
        assert_eq!(m2.schema_version, 2);
    }

    #[test]
    fn blocks_zip_slip_paths() {
        assert!(normalize_safe_relative_path("../etc/passwd").is_err());
        assert!(normalize_safe_relative_path("lessons/../../secret").is_err());
        assert!(normalize_safe_relative_path("lessons\\L01.json").is_err());
        assert_eq!(
            normalize_safe_relative_path("/lessons/L01.json").unwrap(),
            "lessons/L01.json"
        );
    }

    #[test]
    fn compiles_pause_tags_and_micro_chunks() {
        let segs = vec![RawSegmentInput {
            text: "Before writing an algorithm, look at memory. [pause=350] In C, sizeof(int[n]) is contiguous, whereas PyObject* adds heap overhead in O(n) loops.".to_string(),
        }];
        let plan = compile_speech_plan(&segs, 1.0, 90);
        assert_eq!(plan.segment_count, 1);
        assert!(plan.atoms.iter().any(|a| matches!(a, CompiledSpeechAtom::Silence { duration_ms: 350, .. })));
        for atom in &plan.atoms {
            if let CompiledSpeechAtom::Spoken { spoken_text, .. } = atom {
                assert!(spoken_text.chars().count() <= 140);
                assert!(!spoken_text.contains("[pause"));
            }
        }
    }

    #[test]
    fn sm2_scheduling_progresses_and_handles_lapses() {
        let mut deck = Sm2DeckState::default();
        let t0 = 1_700_000_000_000u64;
        let r1 = apply_sm2_review(&mut deck, "L01_Q1", "dsa", "L01", 4, t0);
        assert_eq!(r1.card.interval_days, 1);
        let r2 = apply_sm2_review(&mut deck, "L01_Q1", "dsa", "L01", 5, t0 + 86_400_000);
        assert_eq!(r2.card.interval_days, 6);
        let r3 = apply_sm2_review(&mut deck, "L01_Q1", "dsa", "L01", 1, t0 + 7 * 86_400_000);
        assert_eq!(r3.card.repetitions, 0);
        assert_eq!(r3.card.lapses, 1);
    }

    #[test]
    fn fuzzy_voice_command_matches_typos() {
        let m1 = parse_voice_command_fuzzy("please pause the lecture");
        assert!(m1.matched && m1.command == "pause");
        let m2 = parse_voice_command_fuzzy("resum");
        assert!(m2.matched && m2.command == "play");
    }

    #[test]
    fn pcm_vad_detects_silence_vs_speech() {
        let silence = vec![0i16; 480];
        let loud = vec![8000i16; 480];
        assert!(!analyze_pcm16_frame(&silence, -35.0).is_speech);
        assert!(analyze_pcm16_frame(&loud, -35.0).is_speech);
    }
}
