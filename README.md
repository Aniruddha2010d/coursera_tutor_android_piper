# Coursera Tutor for Android (Rust ARM64 + TinyASR + Normal Human Voice)

A complete Android APK project powered by a **native Rust ARM64 core (`libcoursera_core.so`)**, **Telegram TinyASR (`en-ru-uk.tzf.gz`)**, **native Android normal human Text-to-Speech**, and a **Coursera-style 3Blue1Brown interactive whiteboard UI**.

## Easiest Way to Get Your `.apk` (0 GB Installed on Your Laptop — Free GitHub Actions!)
Because Android NDK + SDK is ~6 GB, you don't need Android Studio on your laptop:
1. Extract `coursera_tutor_android.zip`.
2. Create a new free repository on GitHub (can be **Private**) and push this folder:
   ```bash
   cd coursera_tutor_android
   git init && git add . && git commit -m "Initial Android Rust Coursera Tutor"
   git branch -M main
   git remote add origin https://github.com/<YOUR_USER>/coursera-tutor-android.git
   git push -u origin main
   ```
3. Open your GitHub repo → **Actions** tab → wait ~5 minutes → download **`CourseraTutor-arm64-apk`** → transfer `app-debug.apk` to your Android phone and install!

*(Optional: Before pushing, you can also copy your `en-ru-uk.tzf.gz` into `app/src/main/assets/models/` — or keep the APK tiny at ~14 MB and import `en-ru-uk.tzf.gz` inside the app from your phone's Downloads folder!)*

## Inside the App on Your Android Phone
1. **Plug-and-Play Courses:** WBCHSE Organic Chemistry (40 sessions, 10 hours) is preloaded. Later, whenever you get a new `.course.json`, tap **📂 Load Pack** (opens Android file picker) or paste a URL in the sidebar **Fetch** box.
2. **Normal Human Voice:** Tap **🔊 Voice: ON** — uses Android's native `TextToSpeech` at clean `pitch = 1.0` (no robotic distortion). Pick any installed Google English voice from the dropdown!
3. **TinyASR Offline AI (`en-ru-uk.tzf.gz`):** Open the **TinyASR AI & Models** tab → tap **🧠 Import en-ru-uk.tzf.gz** → pick your file from Downloads (Rust unpacks it & checks `TZF3` automatically; `silero_vad.onnx` is already bundled inside the APK). Then tap **🎙 Mic** and speak *"play"*, *"pause"*, *"next"*, *"previous"*, *"chalk"*, *"option B"*, or dictate study notes completely offline!

## Total Size Breakdown
- Compiled APK (Rust ARM64 `tinyasr` + `silero_vad.onnx` + Coursera GUI + Organic Chem pack): **~14 MB**
- Imported `en-ru-uk.tzf` (unpacked on device): **~36.5 MB**
- **Total on phone: ~51 MB** (well inside your 100–200 MB target!).
