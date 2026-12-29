use flate2::read::GzDecoder;
use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::{Deserialize, Serialize};
use std::fs::File;
use std::io::{Read, Write};
use std::sync::{Mutex, OnceLock};

static MODELS: OnceLock<tinyasr::Models> = OnceLock::new();
static SESSION: OnceLock<Mutex<Option<tinyasr::Session<'static>>>> = OnceLock::new();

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
    #[serde(default = "default_hours")]
    pub total_hours: u32,
    pub sessions: Vec<serde_json::Value>,
}

fn default_schema() -> u32 { 1 }
fn default_hours() -> u32 { 10 }

#[derive(Serialize)]
struct AsrReply {
    ok: bool,
    commit: String,
    command: String,
    error: String,
}

fn to_jstring(env: &JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get_str(env: &mut JNIEnv, js: JString) -> Result<String, String> {
    env.get_string(&js)
        .map(|s| s.into())
        .map_err(|e| format!("JNI string error: {}", e))
}

fn normalize_course_json(raw: &str) -> Result<String, String> {
    if let Ok(pack) = serde_json::from_str::<CoursePack>(raw) {
        if pack.sessions.is_empty() {
            return Err("CoursePack contains 0 sessions.".into());
        }
        return serde_json::to_string(&pack).map_err(|e| e.to_string());
    }
    if let Ok(sessions) = serde_json::from_str::<Vec<serde_json::Value>>(raw) {
        if sessions.is_empty() {
            return Err("Session list is empty.".into());
        }
        let pack = CoursePack {
            schema_version: 1,
            course_id: format!("imported_{}", sessions.len()),
            title: "Imported Course Pack".into(),
            subtitle: format!("{} interactive sessions", sessions.len()),
            author: "Plug-and-Play".into(),
            total_hours: ((sessions.len() as u32) + 3) / 4,
            sessions,
        };
        return serde_json::to_string(&pack).map_err(|e| e.to_string());
    }
    Err("Invalid .course.json format (expected CoursePack object or Session array).".into())
}

fn detect_voice_command(phrase: &str) -> &'static str {
    let low = phrase.to_lowercase();
    if low.contains("pause") || low.contains("stop") {
        "pause"
    } else if low.contains("play") || low.contains("resume") || low.contains("start") {
        "play"
    } else if low.contains("next session") || low.contains("next lesson") {
        "next_session"
    } else if low.contains("previous session") || low.contains("last lesson") {
        "prev_session"
    } else if low.contains("next") {
        "next_scene"
    } else if low.contains("previous") || low.contains("back") {
        "prev_scene"
    } else if low.contains("chalk") || low.contains("draw") {
        "toggle_chalk"
    } else if low.contains("option a") || low == "a" {
        "opt_0"
    } else if low.contains("option b") || low == "b" {
        "opt_1"
    } else if low.contains("option c") || low == "c" {
        "opt_2"
    } else if low.contains("option d") || low == "d" {
        "opt_3"
    } else {
        ""
    }
}

fn collect_commit_text(events: Vec<tinyasr::Event>) -> String {
    let mut parts = Vec::new();
    for ev in events {
        if let tinyasr::Event::Commit(words) = ev {
            let mut phrase = String::new();
            for (i, w) in words.iter().enumerate() {
                if i > 0 && !w.join {
                    phrase.push(' ');
                }
                phrase.push_str(&w.text);
            }
            let trimmed = phrase.trim().to_string();
            if !trimmed.is_empty() {
                parts.push(trimmed);
            }
        }
    }
    parts.join(" ")
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeDecompressGz(
    mut env: JNIEnv,
    _cls: JClass,
    src_path: JString,
    dst_path: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let src = get_str(&mut env, src_path)?;
        let dst = get_str(&mut env, dst_path)?;
        let fin = File::open(&src).map_err(|e| format!("Open {} failed: {}", src, e))?;
        let mut dec = GzDecoder::new(fin);
        let mut buf = Vec::new();
        dec.read_to_end(&mut buf)
            .map_err(|e| format!("Gzip decode failed: {}", e))?;
        if dst.ends_with(".tzf") && (buf.len() < 4 || (&buf[0..4] != b"TZF3" && &buf[0..4] != b"TZF2")) {
            return Err("Decompressed file does not have a valid TZF2/TZF3 TinyASR header.".into());
        }
        let mut fout = File::create(&dst).map_err(|e| format!("Create {} failed: {}", dst, e))?;
        fout.write_all(&buf).map_err(|e| format!("Write failed: {}", e))?;
        let mb = buf.len() as f64 / (1024.0 * 1024.0);
        Ok(format!("{{\"ok\":true,\"size_mb\":{:.2}}}", mb))
    })();

    let out = match res {
        Ok(s) => s,
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeInitAsr(
    mut env: JNIEnv,
    _cls: JClass,
    asr_path: JString,
    vad_path: JString,
    lang: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let asr_p = get_str(&mut env, asr_path)?;
        let vad_p = get_str(&mut env, vad_path)?;
        let lang_code = get_str(&mut env, lang).unwrap_or_else(|_| "en".into());

        if MODELS.get().is_none() {
            let asr_bytes = std::fs::read(&asr_p)
                .map_err(|e| format!("Cannot read ASR model {}: {}", asr_p, e))?;
            let vad_bytes = std::fs::read(&vad_p)
                .map_err(|e| format!("Cannot read Silero VAD {}: {}", vad_p, e))?;
            let loaded = tinyasr::Models::load(tinyasr::Files {
                asr: &asr_bytes,
                vad: &vad_bytes,
            })
            .map_err(|e| format!("TinyASR Models::load failed: {:?}", e))?;
            let _ = MODELS.set(loaded);
        }

        let models = MODELS
            .get()
            .ok_or_else(|| "TinyASR models failed to initialize.".to_string())?;
        let langs = [lang_code.as_str()];
        let session = tinyasr::Session::new(models, &langs, Default::default());
        let slot = SESSION.get_or_init(|| Mutex::new(None));
        if let Ok(mut guard) = slot.lock() {
            *guard = Some(session);
        }
        Ok(serde_json::json!({
            "ok": true,
            "message": format!("TinyASR ARM64 engine ready (lang={})", lang_code)
        })
        .to_string())
    })();

    let out = match res {
        Ok(s) => s,
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativePushPcm(
    env: JNIEnv,
    _cls: JClass,
    pcm: JFloatArray,
) -> jstring {
    let reply = (|| -> Result<AsrReply, String> {
        let len = env
            .get_array_length(&pcm)
            .map_err(|e| format!("JNI array len err: {}", e))? as usize;
        let mut buf = vec![0.0f32; len];
        env.get_float_array_region(&pcm, 0, &mut buf)
            .map_err(|e| format!("JNI float copy err: {}", e))?;

        let slot = SESSION
            .get()
            .ok_or_else(|| "TinyASR session not initialized.".to_string())?;
        let mut guard = slot.lock().map_err(|_| "Session mutex poisoned.".to_string())?;
        let session = guard
            .as_mut()
            .ok_or_else(|| "TinyASR session inactive.".to_string())?;

        let events = session.push(&buf);
        let commit = collect_commit_text(events);
        let command = if commit.is_empty() {
            ""
        } else {
            detect_voice_command(&commit)
        };
        Ok(AsrReply {
            ok: true,
            commit,
            command: command.into(),
            error: String::new(),
        })
    })();

    let out = match reply {
        Ok(r) => serde_json::to_string(&r).unwrap_or_else(|_| "{\"ok\":false}".into()),
        Err(e) => serde_json::json!({ "ok": false, "commit": "", "command": "", "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeFinishAsr(
    env: JNIEnv,
    _cls: JClass,
) -> jstring {
    let reply = (|| -> Result<AsrReply, String> {
        let Some(slot) = SESSION.get() else {
            return Ok(AsrReply { ok: true, commit: String::new(), command: String::new(), error: String::new() });
        };
        let mut guard = slot.lock().map_err(|_| "Mutex error".to_string())?;
        let commit = if let Some(mut s) = guard.take() {
            collect_commit_text(s.finish())
        } else {
            String::new()
        };
        let command = if commit.is_empty() { "" } else { detect_voice_command(&commit) };
        Ok(AsrReply {
            ok: true,
            commit,
            command: command.into(),
            error: String::new(),
        })
    })();

    let out = match reply {
        Ok(r) => serde_json::to_string(&r).unwrap_or_else(|_| "{\"ok\":false}".into()),
        Err(e) => serde_json::json!({ "ok": false, "commit": "", "command": "", "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeValidateCourseJson(
    mut env: JNIEnv,
    _cls: JClass,
    raw_json: JString,
) -> jstring {
    let res = get_str(&mut env, raw_json).and_then(|s| normalize_course_json(&s));
    let out = match res {
        Ok(valid) => serde_json::json!({ "ok": true, "course": serde_json::from_str::<serde_json::Value>(&valid).unwrap_or(serde_json::Value::Null) }).to_string(),
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeFetchCourseUrl(
    mut env: JNIEnv,
    _cls: JClass,
    url: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let u = get_str(&mut env, url)?;
        let resp = ureq::get(&u)
            .call()
            .map_err(|e| format!("Download failed: {}", e))?;
        let body = resp
            .into_string()
            .map_err(|e| format!("Read body failed: {}", e))?;
        normalize_course_json(&body)
    })();

    let out = match res {
        Ok(valid) => serde_json::json!({ "ok": true, "course": serde_json::from_str::<serde_json::Value>(&valid).unwrap_or(serde_json::Value::Null) }).to_string(),
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}
