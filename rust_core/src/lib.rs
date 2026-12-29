use bzip2::read::BzDecoder;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::{Deserialize, Serialize};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};
use tar::Archive;
use zip::ZipArchive;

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

fn default_schema() -> u32 { 1 }
fn default_hours() -> u32 { 10 }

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
            subject: String::new(),
            total_hours: ((sessions.len() as u32) + 3) / 4,
            sessions,
        };
        return serde_json::to_string(&pack).map_err(|e| e.to_string());
    }
    Err("Invalid .course.json format (expected CoursePack object or Session array).".into())
}

fn is_word_char(ch: char) -> bool {
    ch.is_alphanumeric() || ch == '_'
}

fn replace_word_token(input: &str, from: &str, to: &str) -> String {
    let mut output = String::with_capacity(input.len());
    let mut copied_until = 0;
    for (start, _) in input.match_indices(from) {
        let end = start + from.len();
        let before = input[..start].chars().next_back();
        let after = input[end..].chars().next();
        let starts_word = from.chars().next().is_some_and(is_word_char);
        let ends_word = from.chars().next_back().is_some_and(is_word_char);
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

/// Converts subject-specific formulas, symbols, and acronyms into clean spoken English.
pub fn normalize_for_piper_with_subject(raw: &str, subject: &str) -> String {
    let subject = subject.to_ascii_lowercase();
    let use_chemistry = subject.is_empty() || subject.contains("chem");
    let use_physics = subject.is_empty() || subject.contains("phys");
    let mut text = normalize_dashes(raw);

    if use_chemistry {
        let replacements = [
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
        let mut replacements = replacements.to_vec();
        replacements.sort_by_key(|(from, _)| std::cmp::Reverse(from.chars().count()));
        for (from, to) in replacements {
            text = replace_word_token(&text, from, to);
        }
    }

    if use_physics {
        let replacements = [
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
        let mut replacements = replacements.to_vec();
        replacements.sort_by_key(|(from, _)| std::cmp::Reverse(from.chars().count()));
        for (from, to) in replacements {
            text = replace_word_token(&text, from, to);
        }
    }

    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn normalize_for_piper(raw: &str) -> String {
    normalize_for_piper_with_subject(raw, "")
}

fn safe_zip_entry_path(name: &str) -> Result<PathBuf, String> {
    let portable_name = name.replace('\\', "/");
    let path = Path::new(&portable_name);
    let bytes = portable_name.as_bytes();
    let has_drive_prefix = bytes.get(1).is_some_and(|colon| *colon == b':')
        && bytes.first().is_some_and(u8::is_ascii_alphabetic);
    if portable_name.starts_with('/')
        || has_drive_prefix
        || path.components().any(|part| {
            matches!(
                part,
                Component::ParentDir | Component::RootDir | Component::Prefix(_)
            )
        })
    {
        return Err(format!("Unsafe ZIP entry path: {name}"));
    }
    Ok(path.to_path_buf())
}

/// Splits long tutor scripts into natural sentences so Piper begins playing immediately.
fn split_sentences(text: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut cur = String::new();
    let chars: Vec<char> = text.chars().collect();
    for i in 0..chars.len() {
        let c = chars[i];
        cur.push(c);
        let is_end = c == '.' || c == '!' || c == '?';
        let next_space = i + 1 >= chars.len() || chars[i + 1].is_whitespace();
        if is_end && next_space && cur.trim().len() >= 12 {
            out.push(cur.trim().to_string());
            cur.clear();
        }
    }
    let rem = cur.trim();
    if !rem.is_empty() {
        out.push(rem.to_string());
    }
    if out.is_empty() && !text.trim().is_empty() {
        out.push(text.trim().to_string());
    }
    out
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativePreparePiperSentences(
    mut env: JNIEnv,
    _cls: JClass,
    raw_text: JString,
) -> jstring {
    let res = get_str(&mut env, raw_text).map(|s| {
        let clean = normalize_for_piper(&s);
        let sentences = split_sentences(&clean);
        serde_json::to_string(&sentences).unwrap_or_else(|_| "[]".into())
    });
    let out = res.unwrap_or_else(|_| "[]".into());
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativePreparePiperSentencesForSubject(
    mut env: JNIEnv,
    _cls: JClass,
    raw_text: JString,
    subject: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let raw = get_str(&mut env, raw_text)?;
        let subject = get_str(&mut env, subject)?;
        let clean = normalize_for_piper_with_subject(&raw, &subject);
        let sentences = split_sentences(&clean);
        serde_json::to_string(&sentences).map_err(|e| e.to_string())
    })();
    let out = res.unwrap_or_else(|e| serde_json::json!({"error": e}).to_string());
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
        Ok(valid) => serde_json::json!({
            "ok": true,
            "course": serde_json::from_str::<serde_json::Value>(&valid).unwrap_or(serde_json::Value::Null)
        })
        .to_string(),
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
        Ok(valid) => serde_json::json!({
            "ok": true,
            "course": serde_json::from_str::<serde_json::Value>(&valid).unwrap_or(serde_json::Value::Null)
        })
        .to_string(),
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeExtractCourseZip(
    mut env: JNIEnv,
    _cls: JClass,
    zip_path: JString,
    dest_dir: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let source = get_str(&mut env, zip_path)?;
        let destination = get_str(&mut env, dest_dir)?;
        let destination = PathBuf::from(destination);
        fs::create_dir_all(&destination).map_err(|e| format!("Create destination failed: {e}"))?;
        let archive_file = File::open(source).map_err(|e| format!("Open ZIP failed: {e}"))?;
        let mut archive = ZipArchive::new(archive_file).map_err(|e| format!("Invalid ZIP archive: {e}"))?;
        let mut first_valid: Option<(String, String)> = None;

        for index in 0..archive.len() {
            let mut entry = archive
                .by_index(index)
                .map_err(|e| format!("Read ZIP entry failed: {e}"))?;
            let entry_name = entry.name().to_owned();
            let path = safe_zip_entry_path(&entry_name)?;
            let portable_name = entry_name.replace('\\', "/");
            if entry.is_dir() {
                fs::create_dir_all(destination.join(path))
                    .map_err(|e| format!("Create ZIP directory failed: {e}"))?;
                continue;
            }

            let output_path = destination.join(path);
            if !output_path.starts_with(&destination) {
                return Err(format!("Unsafe ZIP entry path: {entry_name}"));
            }
            if let Some(parent) = output_path.parent() {
                fs::create_dir_all(parent)
                    .map_err(|e| format!("Create ZIP parent directory failed: {e}"))?;
            }
            let mut contents = Vec::new();
            entry
                .read_to_end(&mut contents)
                .map_err(|e| format!("Read ZIP file failed: {e}"))?;
            let mut output =
                File::create(&output_path).map_err(|e| format!("Create extracted file failed: {e}"))?;
            output
                .write_all(&contents)
                .map_err(|e| format!("Write extracted file failed: {e}"))?;

            if first_valid.is_none() && portable_name.to_ascii_lowercase().ends_with(".json") {
                if let Ok(raw_json) = std::str::from_utf8(&contents) {
                    if let Ok(course_json) = normalize_course_json(raw_json) {
                        first_valid = Some((course_json, entry_name));
                    }
                }
            }
        }

        let (course_json, entry_name) = first_valid
            .ok_or_else(|| "ZIP archive contains no valid course JSON file.".to_owned())?;
        Ok(serde_json::json!({
            "ok": true,
            "course_json": course_json,
            "entry_name": entry_name
        })
        .to_string())
    })();

    match res {
        Ok(json) => to_jstring(&env, &json),
        Err(error) => to_jstring(&env, &serde_json::json!({"ok": false, "error": error}).to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::{normalize_for_piper, normalize_for_piper_with_subject, safe_zip_entry_path};

    #[test]
    fn normalizes_physics_units_before_superscript_symbols() {
        let clean = normalize_for_piper("m/s², kg/m³, 10⁻¹¹");
        assert!(clean.contains("meters per second squared"));
        assert!(clean.contains("kilograms per cubic meter"));
        assert!(clean.contains("10 to the minus 11"));
        assert!(!clean.contains("cubic meter cubed"));
    }

    #[test]
    fn expands_physics_subscripts_and_symbols() {
        let clean = normalize_for_piper("v_rms, M_enc, R_e, τ, ∇");
        assert!(clean.contains("root mean square speed"));
        assert!(clean.contains("enclosed mass"));
        assert!(clean.contains("Earth's radius"));
        assert!(clean.contains("torque"));
        assert!(clean.contains("gradient of"));
    }

    #[test]
    fn normalizes_by_subject_without_replacing_ordinary_words() {
        let physics = normalize_for_piper_with_subject(
            "The escape is not v_e unless v_e is a formula; v_escape remains text.",
            "physics",
        );
        assert!(physics.contains("escape velocity is a formula"));
        assert!(physics.contains("v_escape remains text"));
        assert!(physics.contains("The escape is not"));

        let chemistry = normalize_for_piper_with_subject("sp³ and H2O", "chemistry");
        assert!(chemistry.contains("s p 3 and water"));
        assert_eq!(
            normalize_for_piper_with_subject("sp³ and H2O", "physics"),
            "sp³ and H2O"
        );
    }

    #[test]
    fn converts_dashes_and_rejects_unsafe_zip_paths() {
        let clean = normalize_for_piper_with_subject("1–2 and A–B, x – y — next", "physics");
        assert_eq!(clean, "1 to 2 and A to B, x minus y, next");
        assert!(safe_zip_entry_path("pack/course.json").is_ok());
        assert!(safe_zip_entry_path("../escape.json").is_err());
        assert!(safe_zip_entry_path("folder/../../escape.json").is_err());
        assert!(safe_zip_entry_path("/absolute.json").is_err());
        assert!(safe_zip_entry_path(r"C:\\escape.json").is_err());
        assert!(safe_zip_entry_path(r"folder\\..\\escape.json").is_err());
    }
}

/// Extracts a sherpa-onnx Piper voice archive (e.g. vits-piper-en_US-lessac-medium.tar.bz2)
/// into `dest_dir` safely using native Rust.
#[no_mangle]
pub extern "system" fn Java_com_tutor_coursera_RustBridge_nativeExtractPiperTarBz2(
    mut env: JNIEnv,
    _cls: JClass,
    tar_bz2_path: JString,
    dest_dir: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let src = get_str(&mut env, tar_bz2_path)?;
        let dst = get_str(&mut env, dest_dir)?;
        let file = File::open(&src).map_err(|e| format!("Open failed: {}", e))?;
        let dec = BzDecoder::new(file);
        let mut archive = Archive::new(dec);
        let dst_path = Path::new(&dst);
        std::fs::create_dir_all(dst_path).map_err(|e| format!("mkdir failed: {}", e))?;
        archive
            .unpack(dst_path)
            .map_err(|e| format!("tar.bz2 unpack failed: {}", e))?;
        Ok(serde_json::json!({ "ok": true, "dest": dst }).to_string())
    })();

    let out = match res {
        Ok(s) => s,
        Err(e) => serde_json::json!({ "ok": false, "error": e }).to_string(),
    };
    to_jstring(&env, &out)
}
