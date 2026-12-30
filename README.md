<div align="center">
  <img src="docs/assets/coursera-tutor-logo.png" width="84" alt="Coursera Tutor logo" />
  <h1>Coursera Tutor for Android</h1>
  <p>
    An offline-ready Android learning app pairing synchronized Piper and Kokoro speech synthesis
    with procedural Manim-lite lecture scenes, lazy Rust virtual-filesystem course packs,
    voice control, and spaced-repetition review.
  </p>
  <p>
    <a href="https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest">
      <img src="https://shields.io" alt="Release v3.1.1" />
    </a>
    <img src="https://shields.io" alt="Android 8.0+ (API 26)" />
    <img src="https://shields.io" alt="ARM64 arm64-v8a" />
    <img src="https://shields.io" alt="Rust VFS and JNI" />
    <a href="LICENSE">
      <img src="https://shields.io" alt="MIT License" />
    </a>
  </p>
  <p>
    <strong>Current app version:</strong> <code>3.1.1</code> &nbsp;·&nbsp;
    <strong>Latest release:</strong>
    <a href="https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest">GitHub Releases</a>
  </p>
</div>

---

## Overview

Coursera Tutor turns self-contained course archives into narrated, animated lessons that run directly on ARM64 Android devices without relying on a constant connection. Release `3.1.1` adds a YouTube-style lesson player interface, scrollable options panels for smaller screens, and stability and playback fixes across the Kotlin host and Rust core [0.1.6].

## Screenshots

<!-- Replace the paths below once screenshots are saved under docs/assets/ -->
| Lesson Player | Options & Controls | Revision & Quizzes |
| :---: | :---: | :---: |
| *Add player screenshot* | *Add options screenshot* | *Add quiz screenshot* |

## Features

- **Portable course archives:** Import `.tutorpack.zip` course packs with lazy reads through a Rust virtual filesystem, while keeping legacy `.course.json` support intact.
- **Procedural Manim-lite visuals:** Render animated vector, equation, geometry, and chemistry lecture scenes directly on the lesson stage.
- **Offline neural narration:** Play Piper and Kokoro-style VITS speech with speaker selection, local PCM16 audio caching, lesson pre-rendering, and adjustable playback speed.
- **Focused player & voice control:** Study inside a YouTube-style lesson player with synchronized captions, scrollable options panels, TinyASR speech recognition, and Android audio-focus handling [0.1.6].
- **Active recall & revision:** Keep session notes, review formulas and common traps, drill missed-question decks and quizzes, switch into Cram Mode, and search across full course content.
- **Local progress backup:** Export and restore your study history as portable JSON files.

## Download & Install

1. Download the `arm64-v8a` APK from the latest [GitHub Release](https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest).
2. Open the APK on your Android device and allow installation from your browser or file manager if prompted.
3. Grant microphone access if you plan to use TinyASR voice control.

## Requirements

| Requirement | Details |
| :--- | :--- |
| Operating system | Android 8.0 (API 26) or newer |
| Architecture | ARM64 (`arm64-v8a`) |
| Permissions | Microphone (optional, for TinyASR voice recognition) |
| Connectivity | Optional (used only to fetch extra voices and course resources) |

## Build from Source

The repository ships a GitHub Actions workflow that compiles both the native Rust library and the Android APK. To build locally, install:

- JDK 17
- Android SDK and NDK
- Rust stable with the `aarch64-linux-android` target
- `cargo-ndk`
- Gradle 8.10.2

```sh
rustup target add aarch64-linux-android
cargo install cargo-ndk

cd rust_core
cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release
cd ..

gradle assembleDebug
