use bzip2::read::BzDecoder;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::{Deserialize, Serialize};
use std::fs::File;
use std::path::Path;
use tar::Archive;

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

/// Converts chemistry formulas, symbols, and exam acronyms into clean spoken English for Piper VITS.
fn normalize_for_piper(raw: &str) -> String {
    let mut t = raw
        .replace(" — ", ", ")
        .replace(" – ", ", ")
        .replace('—', ", ")
        .replace('–', " to ");

    let replacements: &[(&str, &str)] = &[
        ("sp³", "s p 3"),
        ("sp²", "s p 2"),
        ("sp3", "s p 3"),
        ("sp2", "s p 2"),
        ("W_grav", "gravitational work"),
        ("kg/m³", "kilograms per cubic meter"),
        ("g/cm³", "grams per cubic centimeter"),
        ("g/mol", "grams per mole"),
        ("v_rms", "root mean square speed"),
        ("v_max", "maximum speed"),
        ("v_min", "minimum speed"),
        ("v_rel", "relative speed"),
        ("g_eff", "effective gravity"),
        ("W_ext", "external work"),
        ("M_enc", "enclosed mass"),
        ("M_mol", "molar mass"),
        ("r_min", "minimum distance"),
        ("r_max", "maximum distance"),
        ("m/s²", "meters per second squared"),
        ("km/s", "kilometers per second"),
        ("N/kg", "newtons per kilogram"),
        ("J/kg", "joules per kilogram"),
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
        ("Na2C2", "sodium carbide"),
        ("CH2Cl2", "dichloromethane"),
        ("CH3CHO", "acetaldehyde"),
        ("CH3COOH", "acetic acid"),
        ("HCOOH", "formic acid"),
        ("HCHO", "formaldehyde"),
        ("CHCl3", "chloroform"),
        ("C6H5Cl", "chlorobenzene"),
        ("AgNO3", "silver nitrate"),
        ("HNO3", "nitric acid"),
        ("H2SO4", "sulfuric acid"),
        ("NaHCO3", "sodium bicarbonate"),
        ("KOH", "potassium hydroxide"),
        ("FeCl3", "ferric chloride"),
        ("NaCN", "sodium cyanide"),
        ("Na2S", "sodium sulfide"),
        ("NaSCN", "sodium thiocyanate"),
        ("BaSO4", "barium sulfate"),
        ("Mg2P2O7", "magnesium pyrophosphate"),
        ("CaCl2", "calcium chloride"),
        ("CuO", "copper oxide"),
        ("H2O", "water"),
        ("CO2", "C O 2"),
        ("NH3", "ammonia"),
        ("HBr", "H B r"),
        ("HCN", "H C N"),
        ("BF3", "B F 3"),
        ("AlCl3", "A l C l 3"),
        ("SO3", "S O 3"),
        ("CF3", "C F 3"),
        ("CH3CN", "methyl cyanide"),
        ("COOH", "carboxyl"),
        ("C≡C", "carbon triple bond carbon"),
        ("C=C", "carbon double bond carbon"),
        ("C=O", "C double bond O"),
        ("C=N", "C double bond N"),
        ("N=N", "N double bond N"),
        ("C-C", "carbon carbon"),
        ("C-H", "carbon hydrogen"),
        ("C-Cl", "carbon chlorine"),
        ("kcal/mol", "kilocalories per mole"),
        ("kJ/mol", "kilojoules per mole"),
        ("g/100 mL", "grams per hundred milliliters"),
        ("α-H", "alpha hydrogen"),
        ("alpha-H", "alpha hydrogen"),
        ("ΔH", "delta H"),
        ("σ", "sigma"),
        ("π", "pi"),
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

    for (from, to) in replacements {
        t = t.replace(from, to);
    }

    // Collapse repeated whitespace
    t.split_whitespace().collect::<Vec<_>>().join(" ")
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

#[cfg(test)]
mod tests {
    use super::normalize_for_piper;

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
