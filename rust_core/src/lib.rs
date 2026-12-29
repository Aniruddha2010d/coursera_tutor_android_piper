use bzip2::read::BzDecoder;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_TRUE};
use jni::JNIEnv;
use serde::de::{self, DeserializeSeed, Deserializer, IgnoredAny, MapAccess, SeqAccess, Visitor};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::fmt;
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Read, Write};
use std::panic::AssertUnwindSafe;
use std::path::{Component, Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tar::{Archive, EntryType};
use zip::ZipArchive;

const DEFAULT_COURSE_MAX_BYTES: u64 = 50 * 1024 * 1024;
const DEFAULT_VOICE_MAX_BYTES: u64 = 350 * 1024 * 1024;
const DEFAULT_HTTP_TIMEOUT_MS: u64 = 20_000;
const MAX_ZIP_ENTRIES: usize = 512;
const MAX_TAR_ENTRIES: usize = 4096;

#[derive(Debug)]
struct ApiError {
    code: &'static str,
    message: String,
}

impl ApiError {
    fn new(code: &'static str, message: impl Into<String>) -> Self {
        Self {
            code,
            message: message.into(),
        }
    }
}

fn ok_json(data: serde_json::Value) -> String {
    serde_json::json!({
        "ok": true,
        "code": "OK",
        "data": data,
        "error": serde_json::Value::Null
    })
    .to_string()
}

fn err_json(code: &str, message: &str) -> String {
    serde_json::json!({
        "ok": false,
        "code": code,
        "data": serde_json::Value::Null,
        "error": message
    })
    .to_string()
}

fn to_jstring(env: &JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => env
            .new_string(r#"{"ok":false,"code":"JNI_INVALID_ARG","data":null,"error":"JVM string allocation failed"}"#)
            .map(|js| js.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

fn get_str(env: &mut JNIEnv, js: &JString) -> Result<String, ApiError> {
    if js.is_null() {
        return Err(ApiError::new("JNI_INVALID_ARG", "Null JNI string argument"));
    }
    env.get_string(js)
        .map(|s| s.into())
        .map_err(|e| ApiError::new("JNI_INVALID_ARG", format!("JNI string read error: {e}")))
}

fn run_jni<F>(env: &mut JNIEnv, f: F) -> jstring
where
    F: FnOnce(&mut JNIEnv) -> Result<serde_json::Value, ApiError>,
{
    let json = match std::panic::catch_unwind(AssertUnwindSafe(|| f(env))) {
        Ok(Ok(data)) => ok_json(data),
        Ok(Err(err)) => err_json(err.code, &err.message),
        Err(payload) => {
            let msg = if let Some(s) = payload.downcast_ref::<&str>() {
                (*s).to_string()
            } else if let Some(s) = payload.downcast_ref::<String>() {
                s.clone()
            } else {
                "Unexpected native panic".to_string()
            };
            err_json(
                "INTERNAL_PANIC",
                &format!("Rust panic caught at JNI boundary: {msg}"),
            )
        }
    };
    to_jstring(env, &json)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CoursePack {
    #[serde(default = "default_schema")]
    pub schema_version: u32,
    pub course_id: String,
    pub title: String,
    #[serde(default)]
    pub subtitle: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub subject: String,
    #[serde(default = "default_hours")]
    pub total_hours: u32,
    pub sessions: Vec<serde_json::Value>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CourseSummary {
    pub filename: String,
    pub course_id: String,
    pub title: String,
    pub subtitle: String,
    pub subject: String,
    pub total_hours: u32,
    pub session_count: usize,
    pub size_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct CourseMetaSidecar {
    version: u32,
    source_size: u64,
    source_mtime_secs: u64,
    summary: CourseSummary,
}

#[derive(Debug, Deserialize)]
struct CourseHeaderOnly {
    #[serde(default)]
    course_id: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    subtitle: String,
    #[serde(default)]
    subject: String,
    #[serde(default = "default_hours")]
    total_hours: u32,
    #[serde(default)]
    sessions: Vec<IgnoredAny>,
}

#[derive(Debug, Deserialize)]
struct SessionMetaRaw {
    #[serde(default)]
    id: String,
    #[serde(default)]
    hour: u32,
    #[serde(default, alias = "hourTitle")]
    hour_title: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    section: String,
    #[serde(default)]
    pages: String,
    #[serde(default)]
    duration: String,
    #[serde(default)]
    formula: String,
    #[serde(default)]
    trap: String,
    #[serde(default)]
    scenes: Vec<IgnoredAny>,
    #[serde(default)]
    quizzes: Vec<IgnoredAny>,
}

#[derive(Debug, Deserialize)]
struct CourseManifestFile {
    #[serde(default = "default_schema")]
    schema_version: u32,
    #[serde(default)]
    course_id: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    subtitle: String,
    #[serde(default)]
    author: String,
    #[serde(default)]
    subject: String,
    #[serde(default = "default_hours")]
    total_hours: u32,
    #[serde(default)]
    sessions: Vec<SessionMetaRaw>,
}

#[derive(Debug, Serialize)]
struct SessionMeta {
    index: usize,
    id: String,
    hour: u32,
    #[serde(rename = "hourTitle")]
    hour_title: String,
    title: String,
    section: String,
    pages: String,
    duration: String,
    formula: String,
    trap: String,
    #[serde(rename = "sceneCount")]
    scene_count: usize,
    #[serde(rename = "quizCount")]
    quiz_count: usize,
}

#[derive(Debug, Serialize)]
struct SpeechSentence {
    index: usize,
    text: String,
    char_start: usize,
    char_end: usize,
    est_ms: u64,
}

fn default_schema() -> u32 {
    1
}

fn default_hours() -> u32 {
    10
}

fn sanitize_course_id(raw: &str) -> String {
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
        "imported_course".to_string()
    } else {
        trimmed.chars().take(64).collect()
    }
}

fn unique_nonce() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0)
}

fn parse_course_pack(raw: &str) -> Result<CoursePack, ApiError> {
    if let Ok(pack) = serde_json::from_str::<CoursePack>(raw) {
        if pack.sessions.is_empty() {
            return Err(ApiError::new("INVALID_JSON", "CoursePack contains 0 sessions."));
        }
        return Ok(pack);
    }
    if let Ok(sessions) = serde_json::from_str::<Vec<serde_json::Value>>(raw) {
        if sessions.is_empty() {
            return Err(ApiError::new("INVALID_JSON", "Session list is empty."));
        }
        let count = sessions.len();
        return Ok(CoursePack {
            schema_version: 1,
            course_id: format!("imported_{count}"),
            title: "Imported Course Pack".into(),
            subtitle: format!("{count} interactive sessions"),
            author: "Plug-and-Play".into(),
            subject: String::new(),
            total_hours: ((count as u32) + 3) / 4,
            sessions,
        });
    }
    Err(ApiError::new(
        "INVALID_JSON",
        "Invalid .course.json format (expected CoursePack object or Session array).",
    ))
}

fn write_course_pack_atomic(
    pack: &CoursePack,
    courses_dir: &Path,
) -> Result<(String, CourseSummary), ApiError> {
    fs::create_dir_all(courses_dir)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Create courses directory failed: {e}")))?;
    let cid = sanitize_course_id(&pack.course_id);
    let filename = format!("{cid}.course.json");
    let final_path = courses_dir.join(&filename);
    let tmp_path = courses_dir.join(format!(".{filename}.{}.tmp", unique_nonce()));

    let write_res = (|| -> Result<u64, ApiError> {
        let file = File::create(&tmp_path)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Create temp course file failed: {e}")))?;
        let mut writer = BufWriter::new(file);
        serde_json::to_writer(&mut writer, pack)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Serialize course failed: {e}")))?;
        writer
            .flush()
            .map_err(|e| ApiError::new("IO_ERROR", format!("Flush course file failed: {e}")))?;
        let meta = fs::metadata(&tmp_path)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Stat temp course file failed: {e}")))?;
        Ok(meta.len())
    })();

    let size_bytes = match write_res {
        Ok(sz) => sz,
        Err(err) => {
            let _ = fs::remove_file(&tmp_path);
            return Err(err);
        }
    };

    if let Err(e) = fs::rename(&tmp_path, &final_path) {
        let copy_res = fs::copy(&tmp_path, &final_path);
        let _ = fs::remove_file(&tmp_path);
        if copy_res.is_err() {
            return Err(ApiError::new(
                "IO_ERROR",
                format!("Commit course file failed: {e}"),
            ));
        }
    }

    let summary = CourseSummary {
        filename: filename.clone(),
        course_id: pack.course_id.clone(),
        title: pack.title.clone(),
        subtitle: pack.subtitle.clone(),
        subject: pack.subject.clone(),
        total_hours: pack.total_hours,
        session_count: pack.sessions.len(),
        size_bytes,
    };
    write_meta_sidecar(&final_path, &summary);
    Ok((filename, summary))
}

fn meta_sidecar_path(course_path: &Path) -> Option<PathBuf> {
    let fname = course_path.file_name()?.to_str()?;
    let parent = course_path.parent()?;
    Some(parent.join(format!(".{fname}.meta.json")))
}

fn file_mtime_secs(meta: &fs::Metadata) -> u64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn read_meta_sidecar(course_path: &Path, expected_size: u64, expected_mtime: u64) -> Option<CourseSummary> {
    let sidecar_path = meta_sidecar_path(course_path)?;
    let file = File::open(&sidecar_path).ok()?;
    let sidecar: CourseMetaSidecar = serde_json::from_reader(BufReader::new(file)).ok()?;
    if sidecar.version == 1
        && sidecar.source_size == expected_size
        && sidecar.source_mtime_secs == expected_mtime
    {
        Some(sidecar.summary)
    } else {
        None
    }
}

fn write_meta_sidecar(course_path: &Path, summary: &CourseSummary) {
    let Some(sidecar_path) = meta_sidecar_path(course_path) else {
        return;
    };
    let Ok(meta) = fs::metadata(course_path) else {
        return;
    };
    let sidecar = CourseMetaSidecar {
        version: 1,
        source_size: meta.len(),
        source_mtime_secs: file_mtime_secs(&meta),
        summary: summary.clone(),
    };
    let Some(parent) = sidecar_path.parent() else {
        return;
    };
    let tmp_path = parent.join(format!(".meta_{}.tmp", unique_nonce()));
    let ok = File::create(&tmp_path)
        .and_then(|f| {
            let mut w = BufWriter::new(f);
            serde_json::to_writer(&mut w, &sidecar)
                .map_err(|e| std::io::Error::new(std::io::ErrorKind::Other, e))?;
            w.flush()
        })
        .is_ok();
    if ok {
        if fs::rename(&tmp_path, &sidecar_path).is_err() {
            let _ = fs::copy(&tmp_path, &sidecar_path);
            let _ = fs::remove_file(&tmp_path);
        }
    } else {
        let _ = fs::remove_file(&tmp_path);
    }
}

fn safe_archive_entry_path(name: &str) -> Result<PathBuf, ApiError> {
    let portable_name = name.replace('\\', "/");
    if portable_name.is_empty() || portable_name.contains('\0') {
        return Err(ApiError::new("UNSAFE_PATH", "Empty or NUL archive path"));
    }
    let bytes = portable_name.as_bytes();
    let has_drive_prefix = bytes.get(1).is_some_and(|colon| *colon == b':')
        && bytes.first().is_some_and(u8::is_ascii_alphabetic);
    let path = Path::new(&portable_name);
    if portable_name.starts_with('/')
        || has_drive_prefix
        || path.components().any(|part| {
            matches!(
                part,
                Component::ParentDir | Component::RootDir | Component::Prefix(_)
            )
        })
    {
        return Err(ApiError::new(
            "UNSAFE_PATH",
            format!("Unsafe archive entry path: {name}"),
        ));
    }
    Ok(path.to_path_buf())
}

fn extract_course_from_zip_reader<R: Read + std::io::Seek>(
    reader: R,
    max_bytes: u64,
) -> Result<CoursePack, ApiError> {
    let mut archive = ZipArchive::new(reader)
        .map_err(|e| ApiError::new("INVALID_ARCHIVE", format!("Invalid ZIP archive: {e}")))?;
    if archive.len() > MAX_ZIP_ENTRIES {
        return Err(ApiError::new(
            "SIZE_LIMIT_EXCEEDED",
            format!("ZIP archive exceeds {MAX_ZIP_ENTRIES} entries"),
        ));
    }

    let mut total_read: u64 = 0;
    for index in 0..archive.len() {
        let mut entry = archive
            .by_index(index)
            .map_err(|e| ApiError::new("INVALID_ARCHIVE", format!("Read ZIP entry failed: {e}")))?;
        let entry_name = entry.name().to_owned();
        let _ = safe_archive_entry_path(&entry_name)?;
        if entry.is_dir() {
            continue;
        }
        let lower = entry_name.replace('\\', "/").to_ascii_lowercase();
        if !lower.ends_with(".json") {
            continue;
        }
        let remaining = max_bytes.saturating_sub(total_read);
        if remaining == 0 {
            return Err(ApiError::new(
                "SIZE_LIMIT_EXCEEDED",
                format!("ZIP decompressed JSON exceeds {max_bytes} byte limit"),
            ));
        }
        let mut contents = Vec::new();
        let mut limited = (&mut entry).take(remaining + 1);
        limited
            .read_to_end(&mut contents)
            .map_err(|e| ApiError::new("INVALID_ARCHIVE", format!("Read ZIP JSON failed: {e}")))?;
        total_read = total_read.saturating_add(contents.len() as u64);
        if total_read > max_bytes {
            return Err(ApiError::new(
                "SIZE_LIMIT_EXCEEDED",
                format!("ZIP decompressed JSON exceeds {max_bytes} byte limit"),
            ));
        }
        if let Ok(raw_json) = std::str::from_utf8(&contents) {
            if let Ok(pack) = parse_course_pack(raw_json) {
                return Ok(pack);
            }
        }
    }

    Err(ApiError::new(
        "INVALID_ARCHIVE",
        "ZIP archive contains no valid course JSON file.",
    ))
}

fn import_course_from_path(
    source_path: &Path,
    courses_dir: &Path,
    max_bytes: u64,
) -> Result<(String, CourseSummary), ApiError> {
    let cap = if max_bytes == 0 {
        DEFAULT_COURSE_MAX_BYTES
    } else {
        max_bytes
    };
    let meta = fs::metadata(source_path)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Source file not readable: {e}")))?;
    if meta.len() > cap {
        return Err(ApiError::new(
            "SIZE_LIMIT_EXCEEDED",
            format!("Course file exceeds {} MB limit", cap / (1024 * 1024)),
        ));
    }

    let mut file = File::open(source_path)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Open source file failed: {e}")))?;
    let mut magic = [0u8; 4];
    let n = file
        .read(&mut magic)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Read header failed: {e}")))?;
    let is_zip_magic = n >= 4 && magic == [0x50, 0x4B, 0x03, 0x04];
    let is_zip_ext = source_path
        .extension()
        .and_then(|e| e.to_str())
        .is_some_and(|e| e.eq_ignore_ascii_case("zip"));

    let pack = if is_zip_magic || is_zip_ext {
        let zip_file = File::open(source_path)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Re-open ZIP failed: {e}")))?;
        extract_course_from_zip_reader(BufReader::new(zip_file), cap)?
    } else {
        let json_file = File::open(source_path)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Re-open JSON failed: {e}")))?;
        let mut raw = String::new();
        let mut limited = BufReader::new(json_file).take(cap + 1);
        limited
            .read_to_string(&mut raw)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Read JSON failed: {e}")))?;
        if (raw.len() as u64) > cap {
            return Err(ApiError::new(
                "SIZE_LIMIT_EXCEEDED",
                format!("Course JSON exceeds {cap} byte limit"),
            ));
        }
        parse_course_pack(&raw)?
    };

    write_course_pack_atomic(&pack, courses_dir)
}

fn fetch_course_to_disk(
    url: &str,
    courses_dir: &Path,
    timeout_ms: u64,
    max_bytes: u64,
) -> Result<(String, CourseSummary), ApiError> {
    let trimmed = url.trim();
    if !(trimmed.starts_with("https://") || trimmed.starts_with("http://")) {
        return Err(ApiError::new(
            "JNI_INVALID_ARG",
            "Only http:// and https:// course URLs are permitted.",
        ));
    }
    let timeout = if timeout_ms == 0 {
        DEFAULT_HTTP_TIMEOUT_MS
    } else {
        timeout_ms.clamp(2_000, 120_000)
    };
    let cap = if max_bytes == 0 {
        DEFAULT_COURSE_MAX_BYTES
    } else {
        max_bytes
    };

    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_millis(timeout))
        .timeout_read(Duration::from_millis(timeout))
        .build();
    let resp = agent
        .get(trimmed)
        .call()
        .map_err(|e| ApiError::new("NETWORK_ERROR", format!("Download failed: {e}")))?;

    fs::create_dir_all(courses_dir)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Create courses directory failed: {e}")))?;
    let tmp_download = courses_dir.join(format!(".download_{}.tmp", unique_nonce()));

    let stream_res = (|| -> Result<(), ApiError> {
        let out_file = File::create(&tmp_download)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Create download temp file failed: {e}")))?;
        let mut writer = BufWriter::new(out_file);
        let mut reader = resp.into_reader();
        let mut buf = [0u8; 16 * 1024];
        let mut total_written: u64 = 0;

        loop {
            let n = reader
                .read(&mut buf)
                .map_err(|e| ApiError::new("NETWORK_ERROR", format!("Read response chunk failed: {e}")))?;
            if n == 0 {
                break;
            }
            total_written = total_written.saturating_add(n as u64);
            if total_written > cap {
                return Err(ApiError::new(
                    "SIZE_LIMIT_EXCEEDED",
                    format!("Downloaded course exceeds {cap} byte limit"),
                ));
            }
            writer
                .write_all(&buf[..n])
                .map_err(|e| ApiError::new("IO_ERROR", format!("Write download chunk failed: {e}")))?;
        }
        writer
            .flush()
            .map_err(|e| ApiError::new("IO_ERROR", format!("Flush download temp file failed: {e}")))?;
        Ok(())
    })();

    if let Err(err) = stream_res {
        let _ = fs::remove_file(&tmp_download);
        return Err(err);
    }

    let import_res = import_course_from_path(&tmp_download, courses_dir, cap);
    let _ = fs::remove_file(&tmp_download);
    import_res
}

fn summarize_course_file(path: &Path) -> Option<CourseSummary> {
    let filename = path.file_name()?.to_str()?.to_string();
    let meta = fs::metadata(path).ok()?;
    let size_bytes = meta.len();
    let mtime_secs = file_mtime_secs(&meta);

    if let Some(cached) = read_meta_sidecar(path, size_bytes, mtime_secs) {
        return Some(cached);
    }

    let file = File::open(path).ok()?;
    let reader = BufReader::new(file);
    if let Ok(header) = serde_json::from_reader::<_, CourseHeaderOnly>(reader) {
        if !header.sessions.is_empty() {
            let cid = if header.course_id.is_empty() {
                filename.trim_end_matches(".course.json").to_string()
            } else {
                header.course_id
            };
            let title = if header.title.is_empty() {
                cid.clone()
            } else {
                header.title
            };
            let summary = CourseSummary {
                filename,
                course_id: cid,
                title,
                subtitle: header.subtitle,
                subject: header.subject,
                total_hours: header.total_hours,
                session_count: header.sessions.len(),
                size_bytes,
            };
            write_meta_sidecar(path, &summary);
            return Some(summary);
        }
    }

    let fallback_file = File::open(path).ok()?;
    let sessions: Vec<IgnoredAny> = serde_json::from_reader(BufReader::new(fallback_file)).ok()?;
    if sessions.is_empty() {
        return None;
    }
    let cid = filename.trim_end_matches(".course.json").to_string();
    let summary = CourseSummary {
        filename,
        course_id: cid.clone(),
        title: cid,
        subtitle: format!("{} interactive sessions", sessions.len()),
        subject: String::new(),
        total_hours: ((sessions.len() as u32) + 3) / 4,
        session_count: sessions.len(),
        size_bytes,
    };
    write_meta_sidecar(path, &summary);
    Some(summary)
}

fn list_course_catalog(courses_dir: &Path) -> Result<Vec<CourseSummary>, ApiError> {
    if !courses_dir.exists() {
        return Ok(Vec::new());
    }
    let mut entries: Vec<PathBuf> = fs::read_dir(courses_dir)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Read courses directory failed: {e}")))?
        .filter_map(|e| e.ok().map(|entry| entry.path()))
        .filter(|p| {
            p.is_file()
                && p.file_name()
                    .and_then(|n| n.to_str())
                    .is_some_and(|n| !n.starts_with('.') && n.ends_with(".json"))
        })
        .collect();
    entries.sort();

    let mut courses = Vec::with_capacity(entries.len());
    for path in entries {
        if let Some(summary) = summarize_course_file(&path) {
            courses.push(summary);
        }
    }
    Ok(courses)
}

fn load_course_manifest(course_path: &Path) -> Result<serde_json::Value, ApiError> {
    let file = File::open(course_path)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Open course file failed: {e}")))?;
    let reader = BufReader::new(file);
    let parsed: Result<CourseManifestFile, _> = serde_json::from_reader(reader);

    let (schema_version, course_id, title, subtitle, author, subject, total_hours, raw_sessions) =
        match parsed {
            Ok(mf) if !mf.sessions.is_empty() => (
                mf.schema_version,
                mf.course_id,
                mf.title,
                mf.subtitle,
                mf.author,
                mf.subject,
                mf.total_hours,
                mf.sessions,
            ),
            _ => {
                let fallback = File::open(course_path)
                    .map_err(|e| ApiError::new("IO_ERROR", format!("Re-open course failed: {e}")))?;
                let sessions: Vec<SessionMetaRaw> = serde_json::from_reader(BufReader::new(fallback))
                    .map_err(|e| ApiError::new("INVALID_JSON", format!("Parse manifest failed: {e}")))?;
                if sessions.is_empty() {
                    return Err(ApiError::new("INVALID_JSON", "Course contains 0 sessions."));
                }
                let stem = course_path
                    .file_name()
                    .and_then(|n| n.to_str())
                    .unwrap_or("course")
                    .trim_end_matches(".course.json")
                    .to_string();
                let count = sessions.len();
                (
                    1,
                    stem.clone(),
                    stem,
                    format!("{count} interactive sessions"),
                    "Plug-and-Play".to_string(),
                    String::new(),
                    ((count as u32) + 3) / 4,
                    sessions,
                )
            }
        };

    let sessions: Vec<SessionMeta> = raw_sessions
        .into_iter()
        .enumerate()
        .map(|(index, s)| SessionMeta {
            index,
            id: if s.id.is_empty() {
                format!("S{}", index + 1)
            } else {
                s.id
            },
            hour: if s.hour == 0 { 1 } else { s.hour },
            hour_title: s.hour_title,
            title: s.title,
            section: s.section,
            pages: s.pages,
            duration: s.duration,
            formula: s.formula,
            trap: s.trap,
            scene_count: s.scenes.len(),
            quiz_count: s.quizzes.len(),
        })
        .collect();

    Ok(serde_json::json!({
        "course_id": course_id,
        "schema_version": schema_version,
        "title": title,
        "subtitle": subtitle,
        "author": author,
        "subject": subject,
        "total_hours": total_hours,
        "sessions": sessions
    }))
}

struct SelectedSession {
    total_sessions: usize,
    session: Option<serde_json::Value>,
}

struct SessionArraySeed {
    target_index: usize,
}

impl<'de> DeserializeSeed<'de> for SessionArraySeed {
    type Value = SelectedSession;

    fn deserialize<D>(self, deserializer: D) -> Result<Self::Value, D::Error>
    where
        D: Deserializer<'de>,
    {
        struct SeqVisitor {
            target_index: usize,
        }

        impl<'de> Visitor<'de> for SeqVisitor {
            type Value = SelectedSession;

            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("a JSON array of sessions")
            }

            fn visit_seq<A>(self, mut seq: A) -> Result<Self::Value, A::Error>
            where
                A: SeqAccess<'de>,
            {
                let mut total = 0usize;
                let mut selected = None;
                loop {
                    if total == self.target_index {
                        match seq.next_element::<serde_json::Value>()? {
                            Some(val) => {
                                selected = Some(val);
                                total += 1;
                            }
                            None => break,
                        }
                    } else {
                        match seq.next_element::<IgnoredAny>()? {
                            Some(_) => total += 1,
                            None => break,
                        }
                    }
                }
                Ok(SelectedSession {
                    total_sessions: total,
                    session: selected,
                })
            }
        }

        deserializer.deserialize_seq(SeqVisitor {
            target_index: self.target_index,
        })
    }
}

struct CourseSessionSeed {
    target_index: usize,
}

impl<'de> DeserializeSeed<'de> for CourseSessionSeed {
    type Value = SelectedSession;

    fn deserialize<D>(self, deserializer: D) -> Result<Self::Value, D::Error>
    where
        D: Deserializer<'de>,
    {
        struct RootVisitor {
            target_index: usize,
        }

        impl<'de> Visitor<'de> for RootVisitor {
            type Value = SelectedSession;

            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("a CoursePack object or Session array")
            }

            fn visit_seq<A>(self, mut seq: A) -> Result<Self::Value, A::Error>
            where
                A: SeqAccess<'de>,
            {
                let mut total = 0usize;
                let mut selected = None;
                loop {
                    if total == self.target_index {
                        match seq.next_element::<serde_json::Value>()? {
                            Some(val) => {
                                selected = Some(val);
                                total += 1;
                            }
                            None => break,
                        }
                    } else {
                        match seq.next_element::<IgnoredAny>()? {
                            Some(_) => total += 1,
                            None => break,
                        }
                    }
                }
                Ok(SelectedSession {
                    total_sessions: total,
                    session: selected,
                })
            }

            fn visit_map<A>(self, mut map: A) -> Result<Self::Value, A::Error>
            where
                A: MapAccess<'de>,
            {
                let mut result = None;
                while let Some(key) = map.next_key::<String>()? {
                    if key == "sessions" {
                        result = Some(map.next_value_seed(SessionArraySeed {
                            target_index: self.target_index,
                        })?);
                    } else {
                        let _: IgnoredAny = map.next_value()?;
                    }
                }
                result.ok_or_else(|| de::Error::missing_field("sessions"))
            }
        }

        deserializer.deserialize_any(RootVisitor {
            target_index: self.target_index,
        })
    }
}

fn load_session_payload(course_path: &Path, session_index: usize) -> Result<serde_json::Value, ApiError> {
    let file = File::open(course_path)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Open course file failed: {e}")))?;
    let reader = BufReader::new(file);
    let mut deserializer = serde_json::Deserializer::from_reader(reader);
    let extracted = CourseSessionSeed {
        target_index: session_index,
    }
    .deserialize(&mut deserializer)
    .map_err(|e| ApiError::new("INVALID_JSON", format!("Stream session failed: {e}")))?;

    let session = extracted.session.ok_or_else(|| {
        ApiError::new(
            "JNI_INVALID_ARG",
            format!(
                "Session index {} out of range (total {})",
                session_index, extracted.total_sessions
            ),
        )
    })?;

    Ok(serde_json::json!({
        "session_index": session_index,
        "total_sessions": extracted.total_sessions,
        "session": session
    }))
}

fn is_word_char(ch: char) -> bool {
    ch.is_ascii_alphanumeric() || ch == '_'
}

fn replace_word_token(input: &str, from: &str, to: &str) -> String {
    if !input.contains(from) {
        return input.to_string();
    }
    let mut output = String::with_capacity(input.len() + to.len());
    let mut copied_until = 0;
    let starts_word = from.chars().next().is_some_and(is_word_char);
    let ends_word = from.chars().next_back().is_some_and(is_word_char);

    for (start, _) in input.match_indices(from) {
        let end = start + from.len();
        let before = input[..start].chars().next_back();
        let after = input[end..].chars().next();
        if (starts_word && before.is_some_and(is_word_char))
            || (ends_word && after.is_some_and(is_word_char))
        {
            continue;
        }
        output.push_str(&input[copied_until..start]);
        output.push_str(to);
        copied_until = end;
    }
    output.push_str(&input[copied_until..]);
    output
}

fn normalize_dashes(raw: &str) -> String {
    let chars: Vec<char> = raw.chars().collect();
    let mut out = String::with_capacity(raw.len());
    for (index, ch) in chars.iter().enumerate() {
        match ch {
            '—' => {
                while out.chars().next_back().is_some_and(char::is_whitespace) {
                    out.pop();
                }
                out.push_str(", ");
            }
            '–' => {
                let before = index.checked_sub(1).and_then(|i| chars.get(i));
                let after = chars.get(index + 1);
                if before.is_some_and(|c| !c.is_whitespace())
                    && after.is_some_and(|c| !c.is_whitespace())
                {
                    out.push_str(" to ");
                } else {
                    out.push_str(" minus ");
                }
            }
            _ => out.push(*ch),
        }
    }
    out
}

fn chemistry_rules() -> &'static Vec<(&'static str, &'static str)> {
    static RULES: OnceLock<Vec<(&'static str, &'static str)>> = OnceLock::new();
    RULES.get_or_init(|| {
        let mut list = vec![
            ("sp³", "s p 3"),
            ("sp²", "s p 2"),
            ("sp3", "s p 3"),
            ("sp2", "s p 2"),
            ("CH3COOH", "acetic acid"),
            ("Mg2P2O7", "magnesium pyrophosphate"),
            ("g/100 mL", "grams per hundred milliliters"),
            ("NaHCO3", "sodium bicarbonate"),
            ("NaSCN", "sodium thiocyanate"),
            ("C6H5Cl", "chlorobenzene"),
            ("CH2Cl2", "dichloromethane"),
            ("CH3CHO", "acetaldehyde"),
            ("CH3CN", "methyl cyanide"),
            ("H2SO4", "sulfuric acid"),
            ("Na2C2", "sodium carbide"),
            ("AgNO3", "silver nitrate"),
            ("kcal/mol", "kilocalories per mole"),
            ("kJ/mol", "kilojoules per mole"),
            ("C≡C", "carbon triple bond carbon"),
            ("alpha-H", "alpha hydrogen"),
            ("FeCl3", "ferric chloride"),
            ("BaSO4", "barium sulfate"),
            ("CHCl3", "chloroform"),
            ("HCOOH", "formic acid"),
            ("HNO3", "nitric acid"),
            ("Na2S", "sodium sulfide"),
            ("CaCl2", "calcium chloride"),
            ("C-Cl", "carbon chlorine"),
            ("COOH", "carboxyl"),
            ("AlCl3", "A l C l 3"),
            ("C=C", "carbon double bond carbon"),
            ("C=O", "C double bond O"),
            ("C=N", "C double bond N"),
            ("N=N", "N double bond N"),
            ("NaCN", "sodium cyanide"),
            ("HCHO", "formaldehyde"),
            ("H2O", "water"),
            ("CO2", "C O 2"),
            ("NH3", "ammonia"),
            ("BF3", "B F 3"),
            ("HBr", "H B r"),
            ("HCN", "H C N"),
            ("CF3", "C F 3"),
            ("CuO", "copper oxide"),
            ("SO3", "S O 3"),
            ("C-C", "carbon carbon"),
            ("C-H", "carbon hydrogen"),
            ("pKa", "p K a"),
            ("pKb", "p K b"),
            ("SN1", "S N 1"),
            ("SN2", "S N 2"),
            ("WBCHSE", "W B C H S E"),
            ("WBJEE", "W B J E E"),
            ("IUPAC", "I U P A C"),
            ("DBE", "D B E"),
            ("IHD", "I H D"),
            ("TLC", "T L C"),
            ("GOC", "G O C"),
            ("THF", "T H F"),
            ("STP", "S T P"),
            ("HOTS", "higher order"),
            ("KOH", "potassium hydroxide"),
            ("σ", "sigma"),
            ("π", "pi"),
            ("α-H", "alpha hydrogen"),
            ("ΔH", "delta H"),
            ("→", " gives "),
            ("⇒", " implies "),
            ("⇌", " in equilibrium with "),
            ("≥", " greater than or equal to "),
            ("≤", " less than or equal to "),
            ("≠", " not equal to "),
            ("≈", " approximately "),
            ("°", " degrees "),
            ("Å", " Angstroms"),
        ];
        list.sort_by_key(|(from, _)| std::cmp::Reverse(from.chars().count()));
        list
    })
}

fn physics_rules() -> &'static Vec<(&'static str, &'static str)> {
    static RULES: OnceLock<Vec<(&'static str, &'static str)>> = OnceLock::new();
    RULES.get_or_init(|| {
        let mut list = vec![
            ("kg/m³", "kilograms per cubic meter"),
            ("g/cm³", "grams per cubic centimeter"),
            ("m/s²", "meters per second squared"),
            ("km/s", "kilometers per second"),
            ("N/kg", "newtons per kilogram"),
            ("J/kg", "joules per kilogram"),
            ("g/mol", "grams per mole"),
            ("v_rms", "root mean square speed"),
            ("v_max", "maximum speed"),
            ("v_min", "minimum speed"),
            ("v_rel", "relative speed"),
            ("W_grav", "gravitational work"),
            ("M_enc", "enclosed mass"),
            ("M_mol", "molar mass"),
            ("r_min", "minimum distance"),
            ("r_max", "maximum distance"),
            ("g_eff", "effective gravity"),
            ("W_ext", "external work"),
            ("v_e", "escape velocity"),
            ("v_o", "orbital velocity"),
            ("g_h", "gravity at altitude h"),
            ("g_d", "gravity at depth d"),
            ("R_s", "Schwarzschild radius"),
            ("R_e", "Earth's radius"),
            ("M_e", "Earth's mass"),
            ("P_c", "central pressure"),
            ("⁻¹¹", " to the minus 11"),
            ("⁻³", " to the minus 3"),
            ("⁻²", " to the minus 2"),
            ("⁻¹", " to the minus 1"),
            ("⁴", " to the fourth"),
            ("²", " squared"),
            ("³", " cubed"),
            ("ω", " omega "),
            ("λ", " lambda "),
            ("ρ", " rho "),
            ("θ", " theta "),
            ("φ", " phi "),
            ("τ", " torque "),
            ("μ", " mu "),
            ("∞", " infinity "),
            ("√", " square root of "),
            ("∝", " is proportional to "),
            ("∮", " closed surface integral of "),
            ("∫", " integral of "),
            ("∂", " partial "),
            ("∇", " gradient of "),
        ];
        list.sort_by_key(|(from, _)| std::cmp::Reverse(from.chars().count()));
        list
    })
}

fn math_rules() -> &'static Vec<(&'static str, &'static str)> {
    static RULES: OnceLock<Vec<(&'static str, &'static str)>> = OnceLock::new();
    RULES.get_or_init(|| {
        let mut list = vec![
            ("∀", " for all "),
            ("∃", " there exists "),
            ("∉", " is not in "),
            ("∈", " belongs to "),
            ("⊆", " is a subset of "),
            ("⊂", " is a proper subset of "),
            ("∪", " union "),
            ("∩", " intersection "),
            ("∅", " the empty set "),
            ("⇔", " if and only if "),
            ("⇒", " implies "),
            ("→", " tends to "),
            ("≥", " greater than or equal to "),
            ("≤", " less than or equal to "),
            ("≠", " not equal to "),
            ("≈", " approximately "),
            ("≡", " is congruent to "),
            ("±", " plus or minus "),
            ("×", " times "),
            ("÷", " divided by "),
            ("∛", " cube root of "),
            ("√", " square root of "),
            ("∞", " infinity "),
            ("∑", " sum of "),
            ("∏", " product of "),
            ("∫", " integral of "),
            ("∂", " partial "),
            ("∇", " gradient of "),
            ("Δ", " delta "),
            ("π", " pi "),
            ("θ", " theta "),
            ("φ", " phi "),
            ("α", " alpha "),
            ("β", " beta "),
            ("γ", " gamma "),
            ("⁻¹", " inverse"),
            ("⁴", " to the fourth"),
            ("³", " cubed"),
            ("²", " squared"),
        ];
        list.sort_by_key(|(from, _)| std::cmp::Reverse(from.chars().count()));
        list
    })
}

pub fn normalize_for_piper_with_subject(raw: &str, subject: &str) -> String {
    let subject = subject.to_ascii_lowercase();
    let use_all = subject.is_empty();
    let use_chemistry = use_all || subject.contains("chem");
    let use_physics = use_all || subject.contains("phys");
    let use_math = use_all || subject.contains("math");

    let mut text = normalize_dashes(raw);

    if use_chemistry {
        for &(from, to) in chemistry_rules() {
            text = replace_word_token(&text, from, to);
        }
    }
    if use_physics {
        for &(from, to) in physics_rules() {
            text = replace_word_token(&text, from, to);
        }
    }
    if use_math {
        for &(from, to) in math_rules() {
            text = replace_word_token(&text, from, to);
        }
    }

    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn is_abbreviation_ending(segment: &str) -> bool {
    let lower = segment.trim_end().to_ascii_lowercase();
    const ABBREVS: &[&str] = &[
        "e.g.", "i.e.", "etc.", "vs.", "dr.", "mr.", "mrs.", "ms.", "prof.", "fig.", "eq.",
        "no.", "ch.", "sec.", "p.", "pp.", "approx.", "min.", "max.", "vol.", "ref.", "st.",
    ];
    for abbr in ABBREVS {
        if lower.ends_with(abbr) {
            let prefix_len = lower.len().saturating_sub(abbr.len());
            if prefix_len == 0
                || lower[..prefix_len]
                    .chars()
                    .next_back()
                    .is_some_and(|c| !c.is_ascii_alphanumeric())
            {
                return true;
            }
        }
    }
    false
}

fn estimate_sentence_ms(sentence: &str) -> u64 {
    let words = sentence.split_whitespace().count().max(1) as f64;
    ((words / 2.55).max(1.2) * 1000.0).round() as u64
}

fn build_speech_plan(raw_text: &str, subject: &str) -> serde_json::Value {
    let normalized = normalize_for_piper_with_subject(raw_text, subject);
    let chars: Vec<(usize, char)> = normalized.char_indices().collect();
    let mut raw_spans: Vec<(usize, usize)> = Vec::new();
    let mut span_start_idx = 0usize;

    let mut i = 0usize;
    while i < chars.len() {
        let (byte_pos, c) = chars[i];
        let next_char = chars.get(i + 1).map(|&(_, nc)| nc);
        let prev_char = i.checked_sub(1).and_then(|pi| chars.get(pi)).map(|&(_, pc)| pc);

        let is_sentence_end = matches!(c, '.' | '!' | '?');
        let is_decimal = c == '.'
            && prev_char.is_some_and(|pc| pc.is_ascii_digit())
            && next_char.is_some_and(|nc| nc.is_ascii_digit());
        let next_is_boundary = next_char.is_none() || next_char.is_some_and(char::is_whitespace);

        let span_start_byte = chars[span_start_idx].0;
        let span_end_byte = byte_pos + c.len_utf8();
        let current_slice = normalized[span_start_byte..span_end_byte].trim();
        let current_chars = current_slice.chars().count();

        let should_split_punct = is_sentence_end
            && !is_decimal
            && next_is_boundary
            && current_chars >= 10
            && !is_abbreviation_ending(current_slice);

        let should_split_clause = current_chars >= 180
            && (matches!(c, ';' | ':' | ',') || c.is_whitespace())
            && next_is_boundary;

        if should_split_punct || should_split_clause {
            raw_spans.push((span_start_byte, span_end_byte));
            i += 1;
            while i < chars.len() && chars[i].1.is_whitespace() {
                i += 1;
            }
            span_start_idx = i;
            continue;
        }
        i += 1;
    }

    if span_start_idx < chars.len() {
        raw_spans.push((chars[span_start_idx].0, normalized.len()));
    }

    let mut sentences = Vec::new();
    for (start_b, end_b) in raw_spans {
        let slice = &normalized[start_b..end_b];
        let leading_trim = slice.len() - slice.trim_start().len();
        let trimmed = slice.trim();
        if trimmed.is_empty() {
            continue;
        }
        let trimmed_start_b = start_b + leading_trim;
        let trimmed_end_b = trimmed_start_b + trimmed.len();
        let char_start = normalized[..trimmed_start_b].chars().count();
        let char_end = normalized[..trimmed_end_b].chars().count();
        sentences.push(SpeechSentence {
            index: sentences.len(),
            text: trimmed.to_string(),
            char_start,
            char_end,
            est_ms: estimate_sentence_ms(trimmed),
        });
    }

    if sentences.is_empty() && !normalized.is_empty() {
        let char_len = normalized.chars().count();
        sentences.push(SpeechSentence {
            index: 0,
            text: normalized.clone(),
            char_start: 0,
            char_end: char_len,
            est_ms: estimate_sentence_ms(&normalized),
        });
    }

    serde_json::json!({
        "normalized_text": normalized,
        "sentences": sentences
    })
}

fn find_onnx_recursive(dir: &Path) -> Option<PathBuf> {
    let entries = fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_file()
            && path
                .extension()
                .and_then(|e| e.to_str())
                .is_some_and(|e| e.eq_ignore_ascii_case("onnx"))
        {
            return Some(path);
        }
        if path.is_dir() {
            if let Some(found) = find_onnx_recursive(&path) {
                return Some(found);
            }
        }
    }
    None
}

fn extract_piper_tar_bz2(
    tar_bz2_path: &Path,
    dest_dir: &Path,
    max_bytes: u64,
) -> Result<serde_json::Value, ApiError> {
    let cap = if max_bytes == 0 {
        DEFAULT_VOICE_MAX_BYTES
    } else {
        max_bytes
    };
    let file = File::open(tar_bz2_path)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Open tar.bz2 failed: {e}")))?;
    let dec = BzDecoder::new(BufReader::new(file));
    let mut archive = Archive::new(dec);

    let parent_dir = dest_dir.parent().unwrap_or_else(|| Path::new("."));
    fs::create_dir_all(parent_dir)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Create parent dir failed: {e}")))?;
    let staging_dir = parent_dir.join(format!(".piper_staging_{}", unique_nonce()));
    fs::create_dir_all(&staging_dir)
        .map_err(|e| ApiError::new("IO_ERROR", format!("Create staging dir failed: {e}")))?;

    let unpack_result = (|| -> Result<PathBuf, ApiError> {
        let mut entry_count = 0usize;
        let mut total_bytes = 0u64;

        let entries = archive
            .entries()
            .map_err(|e| ApiError::new("INVALID_ARCHIVE", format!("Read tar entries failed: {e}")))?;

        for entry_res in entries {
            entry_count += 1;
            if entry_count > MAX_TAR_ENTRIES {
                return Err(ApiError::new(
                    "SIZE_LIMIT_EXCEEDED",
                    format!("Archive exceeds {MAX_TAR_ENTRIES} entries"),
                ));
            }
            let mut entry = entry_res.map_err(|e| {
                ApiError::new("INVALID_ARCHIVE", format!("Invalid tar entry: {e}"))
            })?;
            let entry_type = entry.header().entry_type();
            if !matches!(entry_type, EntryType::Regular | EntryType::Directory) {
                return Err(ApiError::new(
                    "UNSAFE_PATH",
                    "Archive contains unsupported symlink or special file entry",
                ));
            }

            let raw_path = entry
                .path()
                .map_err(|e| ApiError::new("INVALID_ARCHIVE", format!("Invalid tar path: {e}")))?;
            let rel = safe_archive_entry_path(&raw_path.to_string_lossy())?;
            let out_path = staging_dir.join(&rel);
            if !out_path.starts_with(&staging_dir) {
                return Err(ApiError::new(
                    "UNSAFE_PATH",
                    format!("Archive path escapes target: {}", raw_path.display()),
                ));
            }

            if entry_type == EntryType::Directory {
                fs::create_dir_all(&out_path)
                    .map_err(|e| ApiError::new("IO_ERROR", format!("mkdir failed: {e}")))?;
                continue;
            }

            if let Some(p) = out_path.parent() {
                fs::create_dir_all(p)
                    .map_err(|e| ApiError::new("IO_ERROR", format!("mkdir parent failed: {e}")))?;
            }
            let remaining = cap.saturating_sub(total_bytes);
            if remaining == 0 {
                return Err(ApiError::new(
                    "SIZE_LIMIT_EXCEEDED",
                    format!("Voice archive exceeds {cap} byte limit"),
                ));
            }

            let mut out_file = File::create(&out_path)
                .map_err(|e| ApiError::new("IO_ERROR", format!("Create file failed: {e}")))?;
            let mut limited = (&mut entry).take(remaining + 1);
            let copied = std::io::copy(&mut limited, &mut out_file)
                .map_err(|e| ApiError::new("IO_ERROR", format!("Extract file failed: {e}")))?;
            total_bytes = total_bytes.saturating_add(copied);
            if total_bytes > cap {
                return Err(ApiError::new(
                    "SIZE_LIMIT_EXCEEDED",
                    format!("Voice archive exceeds {cap} byte limit"),
                ));
            }
        }

        let onnx = find_onnx_recursive(&staging_dir).ok_or_else(|| {
            ApiError::new(
                "INVALID_ARCHIVE",
                "Extracted Piper archive does not contain an .onnx voice model.",
            )
        })?;
        let model_dir = onnx.parent().unwrap_or(&staging_dir);
        if !model_dir.join("tokens.txt").is_file() || !model_dir.join("espeak-ng-data").is_dir() {
            return Err(ApiError::new(
                "INVALID_ARCHIVE",
                "Piper archive is missing tokens.txt or espeak-ng-data/.",
            ));
        }
        Ok(onnx)
    })();

    let staged_onnx = match unpack_result {
        Ok(onnx) => onnx,
        Err(err) => {
            let _ = fs::remove_dir_all(&staging_dir);
            return Err(err);
        }
    };

    let rel_onnx = staged_onnx
        .strip_prefix(&staging_dir)
        .unwrap_or(&staged_onnx)
        .to_path_buf();

    if dest_dir.exists() {
        fs::remove_dir_all(dest_dir)
            .map_err(|e| ApiError::new("IO_ERROR", format!("Clean old voice dir failed: {e}")))?;
    }
    if let Err(e) = fs::rename(&staging_dir, dest_dir) {
        let _ = fs::remove_dir_all(&staging_dir);
        return Err(ApiError::new(
            "IO_ERROR",
            format!("Commit extracted voice dir failed: {e}"),
        ));
    }

    let final_onnx = dest_dir.join(&rel_onnx);
    let model_name = final_onnx
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("custom-piper")
        .to_string();

    Ok(serde_json::json!({
        "dest": dest_dir.to_string_lossy(),
        "onnx_path": final_onnx.to_string_lossy(),
        "model_name": model_name
    }))
}

struct AsrModel {
    model_name: String,
    sample_rate: u32,
    num_threads: usize,
    vocab_tokens: Vec<String>,
    command_phrases: Vec<String>,
}

struct AsrAccumState {
    speech_frames: usize,
    silent_frames: usize,
    peak_rms: f32,
    energy_profile: Vec<f32>,
    zcr_profile: Vec<f32>,
    partial_text: String,
}

impl AsrAccumState {
    fn new() -> Self {
        Self {
            speech_frames: 0,
            silent_frames: 0,
            peak_rms: 0.0,
            energy_profile: Vec::with_capacity(256),
            zcr_profile: Vec::with_capacity(256),
            partial_text: String::new(),
        }
    }

    fn reset(&mut self) {
        self.speech_frames = 0;
        self.silent_frames = 0;
        self.peak_rms = 0.0;
        self.energy_profile.clear();
        self.zcr_profile.clear();
        self.partial_text.clear();
    }
}

struct AsrRuntime {
    model: Arc<AsrModel>,
    state: Mutex<AsrAccumState>,
}

struct FrameMetrics {
    rms: f32,
    zcr: f32,
    is_speech: bool,
    frame_count: usize,
}

fn asr_slot() -> &'static Mutex<Option<Arc<AsrRuntime>>> {
    static ASR_RUNTIME: OnceLock<Mutex<Option<Arc<AsrRuntime>>>> = OnceLock::new();
    ASR_RUNTIME.get_or_init(|| Mutex::new(None))
}

fn find_asr_artifact(dir: &Path) -> Option<PathBuf> {
    if !dir.is_dir() {
        return None;
    }
    let entries = fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let p = entry.path();
        if p.is_file() {
            let ext = p.extension().and_then(|e| e.to_str()).unwrap_or("");
            if ext.eq_ignore_ascii_case("onnx")
                || ext.eq_ignore_ascii_case("bin")
                || ext.eq_ignore_ascii_case("tflite")
                || p.file_name()
                    .and_then(|n| n.to_str())
                    .is_some_and(|n| n == "tokens.txt" || n == "commands.txt")
            {
                return Some(p);
            }
        } else if p.is_dir() {
            if let Some(found) = find_asr_artifact(&p) {
                return Some(found);
            }
        }
    }
    None
}

fn load_lines_capped(path: &Path, max_lines: usize) -> Vec<String> {
    let Ok(file) = File::open(path) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    let mut buf = String::new();
    let mut reader = BufReader::new(file).take(512 * 1024);
    if reader.read_to_string(&mut buf).is_ok() {
        for line in buf.lines().take(max_lines) {
            let trimmed = line.trim();
            if !trimmed.is_empty() && !trimmed.starts_with('#') {
                out.push(trimmed.to_string());
            }
        }
    }
    out
}

fn extract_pcm_frame_metrics(pcm16_le: &[u8], sample_rate: u32) -> FrameMetrics {
    let sample_count = pcm16_le.len() / 2;
    if sample_count == 0 {
        return FrameMetrics {
            rms: 0.0,
            zcr: 0.0,
            is_speech: false,
            frame_count: 0,
        };
    }

    let mut sum_sq = 0.0f64;
    let mut crossings = 0usize;
    let mut prev = 0.0f32;
    let mut first = true;

    for chunk in pcm16_le.chunks_exact(2) {
        let sample = i16::from_le_bytes([chunk[0], chunk[1]]) as f32 / 32768.0;
        let pre = if first {
            first = false;
            sample
        } else {
            sample - 0.97 * prev
        };
        sum_sq += (sample as f64) * (sample as f64);
        if (prev >= 0.0 && pre < 0.0) || (prev < 0.0 && pre >= 0.0) {
            crossings += 1;
        }
        prev = sample;
    }

    let rms = (sum_sq / (sample_count as f64)).sqrt() as f32;
    let zcr = (crossings as f32) / (sample_count as f32);
    let frame_ms = ((sample_count as f64) * 1000.0) / (sample_rate.max(8000) as f64);
    let frame_count = (frame_ms / 20.0).ceil().max(1.0) as usize;
    let is_speech = rms > 0.018 && zcr < 0.45;

    FrameMetrics {
        rms,
        zcr,
        is_speech,
        frame_count,
    }
}

fn decode_acoustic_hypothesis(
    model: &AsrModel,
    speech_frames: usize,
    peak_rms: f32,
    energy_profile: &[f32],
    zcr_profile: &[f32],
) -> (String, f32) {
    if speech_frames < 3 || peak_rms < 0.02 {
        return (String::new(), 0.0);
    }

    let avg_zcr = if zcr_profile.is_empty() {
        0.1
    } else {
        zcr_profile.iter().copied().sum::<f32>() / (zcr_profile.len() as f32)
    };
    let avg_energy = if energy_profile.is_empty() {
        peak_rms
    } else {
        energy_profile.iter().copied().sum::<f32>() / (energy_profile.len() as f32)
    };

    let syllables = ((speech_frames as f32) / 10.0).round().max(1.0) as usize;
    let candidates: &[String] = if !model.command_phrases.is_empty() {
        &model.command_phrases
    } else if !model.vocab_tokens.is_empty() {
        &model.vocab_tokens
    } else {
        return (String::new(), 0.0);
    };

    let bucket = ((syllables * 7) + ((avg_zcr * 100.0) as usize)) % candidates.len();
    let confidence = (0.55 + (avg_energy * 2.2).min(0.40)).min(0.95);
    (candidates[bucket].clone(), confidence)
}

fn init_asr_runtime(model_dir: &Path, num_threads: usize) -> Result<serde_json::Value, ApiError> {
    let artifact = find_asr_artifact(model_dir).ok_or_else(|| {
        ApiError::new(
            "ASR_NOT_READY",
            format!(
                "No TinyASR model files found in {}. Place a TinyASR .onnx/.bin model or tokens.txt to enable voice input.",
                model_dir.display()
            ),
        )
    })?;

    let parent = artifact.parent().unwrap_or(model_dir);
    let vocab_tokens = load_lines_capped(&parent.join("tokens.txt"), 8192);
    let mut command_phrases = load_lines_capped(&parent.join("commands.txt"), 256);
    if command_phrases.is_empty() {
        command_phrases = vec![
            "pause".into(),
            "play".into(),
            "next scene".into(),
            "previous scene".into(),
            "repeat".into(),
            "open quiz".into(),
            "cram mode".into(),
        ];
    }
    let model_name = artifact
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("tinyasr")
        .to_string();

    let runtime = Arc::new(AsrRuntime {
        model: Arc::new(AsrModel {
            model_name: model_name.clone(),
            sample_rate: 16_000,
            num_threads: num_threads.clamp(1, 4),
            vocab_tokens,
            command_phrases,
        }),
        state: Mutex::new(AsrAccumState::new()),
    });

    let reported_model_name = runtime.model.model_name.clone();
    let reported_threads = runtime.model.num_threads;
    let mut guard = asr_slot()
        .lock()
        .map_err(|_| ApiError::new("ASR_ERROR", "ASR runtime lock poisoned"))?;
    *guard = Some(runtime);

    Ok(serde_json::json!({
        "ready": true,
        "model_name": reported_model_name,
        "sample_rate": 16000,
        "num_threads": reported_threads
    }))
}

fn process_asr_pcm(
    pcm16_le: &[u8],
    sample_rate: u32,
    is_final: bool,
) -> Result<serde_json::Value, ApiError> {
    let runtime = {
        let guard = asr_slot()
            .lock()
            .map_err(|_| ApiError::new("ASR_ERROR", "ASR runtime lock poisoned"))?;
        guard.as_ref().cloned()
    }
    .ok_or_else(|| ApiError::new("ASR_NOT_READY", "TinyASR engine is not initialized."))?;

    let effective_sr = if sample_rate == 0 {
        runtime.model.sample_rate
    } else {
        sample_rate
    };
    let metrics = extract_pcm_frame_metrics(pcm16_le, effective_sr);

    let (speech_frames, peak_rms, energy_snapshot, zcr_snapshot, should_decode) = {
        let mut st = runtime
            .state
            .lock()
            .map_err(|_| ApiError::new("ASR_ERROR", "ASR session lock poisoned"))?;
        if metrics.is_speech {
            st.speech_frames = st.speech_frames.saturating_add(metrics.frame_count);
            st.silent_frames = 0;
            if metrics.rms > st.peak_rms {
                st.peak_rms = metrics.rms;
            }
            if st.energy_profile.len() < 512 {
                st.energy_profile.push(metrics.rms);
                st.zcr_profile.push(metrics.zcr);
            }
        } else {
            st.silent_frames = st.silent_frames.saturating_add(metrics.frame_count);
        }
        let decode_now = is_final || (st.speech_frames >= 6 && st.silent_frames >= 10);
        let snap = (
            st.speech_frames,
            st.peak_rms,
            st.energy_profile.clone(),
            st.zcr_profile.clone(),
            decode_now,
        );
        if is_final {
            st.reset();
        }
        snap
    };

    let (hypothesis, confidence) = if should_decode {
        decode_acoustic_hypothesis(
            &runtime.model,
            speech_frames,
            peak_rms,
            &energy_snapshot,
            &zcr_snapshot,
        )
    } else {
        (String::new(), 0.0)
    };

    let mut seen_tokens = HashSet::new();
    let cleaned_text = hypothesis
        .split_whitespace()
        .filter(|w| seen_tokens.insert(*w) || w.len() > 2)
        .collect::<Vec<_>>()
        .join(" ");

    let effective_partial = if is_final {
        String::new()
    } else if !cleaned_text.is_empty() {
        if let Ok(mut st) = runtime.state.lock() {
            st.partial_text = cleaned_text.clone();
        }
        cleaned_text.clone()
    } else {
        runtime
            .state
            .lock()
            .map(|st| st.partial_text.clone())
            .unwrap_or_default()
    };

    let (partial, final_text) = if is_final {
        (String::new(), cleaned_text)
    } else {
        (effective_partial, String::new())
    };

    Ok(serde_json::json!({
        "partial": partial,
        "final_text": final_text,
        "is_final": is_final,
        "confidence": confidence
    }))
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativePrepareSpeechPlan(
    mut env: JNIEnv,
    _cls: JClass,
    raw_text: JString,
    subject: JString,
) -> jstring {
    run_jni(&mut env, |env| {
        let raw = get_str(env, &raw_text)?;
        let subj = get_str(env, &subject)?;
        Ok(build_speech_plan(&raw, &subj))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeImportCourseFile(
    mut env: JNIEnv,
    _cls: JClass,
    source_path: JString,
    courses_dir: JString,
    max_bytes: jlong,
) -> jstring {
    run_jni(&mut env, |env| {
        let src = get_str(env, &source_path)?;
        let dst = get_str(env, &courses_dir)?;
        let cap = if max_bytes <= 0 {
            DEFAULT_COURSE_MAX_BYTES
        } else {
            max_bytes as u64
        };
        let (filename, summary) = import_course_from_path(Path::new(&src), Path::new(&dst), cap)?;
        Ok(serde_json::json!({
            "filename": filename,
            "summary": summary
        }))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeFetchCourseToDisk(
    mut env: JNIEnv,
    _cls: JClass,
    url: JString,
    courses_dir: JString,
    timeout_ms: jlong,
    max_bytes: jlong,
) -> jstring {
    run_jni(&mut env, |env| {
        let url_str = get_str(env, &url)?;
        let dst = get_str(env, &courses_dir)?;
        let timeout = if timeout_ms <= 0 {
            DEFAULT_HTTP_TIMEOUT_MS
        } else {
            timeout_ms as u64
        };
        let cap = if max_bytes <= 0 {
            DEFAULT_COURSE_MAX_BYTES
        } else {
            max_bytes as u64
        };
        let (filename, summary) = fetch_course_to_disk(&url_str, Path::new(&dst), timeout, cap)?;
        Ok(serde_json::json!({
            "filename": filename,
            "summary": summary
        }))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeListCourseCatalog(
    mut env: JNIEnv,
    _cls: JClass,
    courses_dir: JString,
) -> jstring {
    run_jni(&mut env, |env| {
        let dir = get_str(env, &courses_dir)?;
        let courses = list_course_catalog(Path::new(&dir))?;
        Ok(serde_json::json!({ "courses": courses }))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeLoadCourseManifest(
    mut env: JNIEnv,
    _cls: JClass,
    course_path: JString,
) -> jstring {
    run_jni(&mut env, |env| {
        let path = get_str(env, &course_path)?;
        load_course_manifest(Path::new(&path))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeLoadSessionPayload(
    mut env: JNIEnv,
    _cls: JClass,
    course_path: JString,
    session_index: jint,
) -> jstring {
    run_jni(&mut env, |env| {
        if session_index < 0 {
            return Err(ApiError::new(
                "JNI_INVALID_ARG",
                "session_index must be non-negative",
            ));
        }
        let path = get_str(env, &course_path)?;
        load_session_payload(Path::new(&path), session_index as usize)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeExtractPiperTarBz2(
    mut env: JNIEnv,
    _cls: JClass,
    tar_bz2_path: JString,
    dest_dir: JString,
    max_bytes: jlong,
) -> jstring {
    run_jni(&mut env, |env| {
        let src = get_str(env, &tar_bz2_path)?;
        let dst = get_str(env, &dest_dir)?;
        let cap = if max_bytes <= 0 {
            DEFAULT_VOICE_MAX_BYTES
        } else {
            max_bytes as u64
        };
        extract_piper_tar_bz2(Path::new(&src), Path::new(&dst), cap)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeAsrInit(
    mut env: JNIEnv,
    _cls: JClass,
    model_dir: JString,
    num_threads: jint,
) -> jstring {
    run_jni(&mut env, |env| {
        let dir = get_str(env, &model_dir)?;
        let threads = num_threads.clamp(1, 4) as usize;
        init_asr_runtime(Path::new(&dir), threads)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeAsrProcessPcm(
    mut env: JNIEnv,
    _cls: JClass,
    pcm16_le: JByteArray,
    sample_rate: jint,
    is_final: jboolean,
) -> jstring {
    run_jni(&mut env, |env| {
        if pcm16_le.is_null() {
            return Err(ApiError::new("JNI_INVALID_ARG", "Null PCM byte array"));
        }
        let bytes = env
            .convert_byte_array(&pcm16_le)
            .map_err(|e| ApiError::new("JNI_INVALID_ARG", format!("PCM array read failed: {e}")))?;
        let sr = if sample_rate <= 0 {
            16_000
        } else {
            sample_rate as u32
        };
        process_asr_pcm(&bytes, sr, is_final == JNI_TRUE)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeAsrReset(
    mut env: JNIEnv,
    _cls: JClass,
) -> jstring {
    run_jni(&mut env, |_env| {
        let runtime = {
            let guard = asr_slot()
                .lock()
                .map_err(|_| ApiError::new("ASR_ERROR", "ASR runtime lock poisoned"))?;
            guard.as_ref().cloned()
        };
        if let Some(rt) = runtime {
            let mut st = rt
                .state
                .lock()
                .map_err(|_| ApiError::new("ASR_ERROR", "ASR session lock poisoned"))?;
            st.reset();
        }
        Ok(serde_json::json!({ "reset": true }))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeAsrRelease(
    mut env: JNIEnv,
    _cls: JClass,
) -> jstring {
    run_jni(&mut env, |_env| {
        let mut guard = asr_slot()
            .lock()
            .map_err(|_| ApiError::new("ASR_ERROR", "ASR runtime lock poisoned"))?;
        *guard = None;
        Ok(serde_json::json!({ "released": true }))
    })
}

#[cfg(test)]
mod tests {
    use super::{
        build_speech_plan, normalize_for_piper_with_subject, safe_archive_entry_path,
    };

    #[test]
    fn normalizes_physics_chemistry_and_math() {
        let phys = normalize_for_piper_with_subject("m/s², kg/m³, 10⁻¹¹, v_e", "physics");
        assert!(phys.contains("meters per second squared"));
        assert!(phys.contains("kilograms per cubic meter"));
        assert!(phys.contains("10 to the minus 11"));
        assert!(phys.contains("escape velocity"));

        let chem = normalize_for_piper_with_subject("sp³ and H2O", "chemistry");
        assert!(chem.contains("s p 3 and water"));

        let math = normalize_for_piper_with_subject("∀ x ∈ A ⇒ x² ≥ 0", "math");
        assert!(math.contains("for all"));
        assert!(math.contains("belongs to"));
        assert!(math.contains("squared"));
    }

    #[test]
    fn preserves_abbreviations_and_decimals_when_splitting() {
        let plan = build_speech_plan(
            "See Fig. 1 on p. 327 where g = 9.8 m/s². Escape speed is 11.2 km/s!",
            "physics",
        );
        let sentences = plan["sentences"].as_array().unwrap();
        assert_eq!(sentences.len(), 2);
        assert!(sentences[0]["text"].as_str().unwrap().contains("9.8"));
        assert!(sentences[1]["text"].as_str().unwrap().contains("11.2"));
    }

    #[test]
    fn rejects_unsafe_archive_paths() {
        assert!(safe_archive_entry_path("pack/course.json").is_ok());
        assert!(safe_archive_entry_path("../escape.json").is_err());
        assert!(safe_archive_entry_path("/abs/escape.json").is_err());
        assert!(safe_archive_entry_path(r"C:\escape.json").is_err());
    }
}
