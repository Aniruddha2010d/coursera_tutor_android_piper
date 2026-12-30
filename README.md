# <img src="docs/assets/coursera-tutor-logo.svg" width="72" align="center" alt="Coursera Tutor logo"> Coursera Tutor for Android

An offline-ready Android learning app with synchronized Piper narration, animated lesson visuals, course-pack imports, quizzes, revision tools, and progress backup.

**Current app version:** `3.0.0`
**Latest release:** [GitHub Releases](https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest)

## Features

- Import portable `.tutorpack.zip` course packs with lazy Rust virtual-filesystem reads.
- Retains legacy `.course.json` course support.
- Animated, procedurally rendered Manim-lite lecture scenes for vector, equation, geometry, and chemistry topics.
- Offline Piper/Kokoro-style VITS speech playback with PCM16 caching and speaker selection.
- Lesson pre-rendering, captions, playback speed controls, TinyASR speech recognition, and audio-focus handling.
- Session notes, formula and trap review, quizzes, missed-question decks, Cram Mode, and full-content search.
- Export and restore study progress as JSON.

## Download

Download the ARM64 APK from the latest [GitHub Release](https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest). Open the APK on an Android device and approve installation from this source if prompted.

## Requirements

- Android 8.0 (API 26) or newer
- ARM64 (`arm64-v8a`) device
- Microphone permission for speech recognition features
- Internet access for downloading optional voices and course resources

## Build from source

The repository includes a GitHub Actions workflow that builds the Rust native core and Android APK.

Local prerequisites:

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
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Course format

See [Tutorpack v2 format](docs/TUTORPACK_V2_SCHEMA.md) for the portable course archive structure.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Please use the issue templates and keep Android, Rust, and documentation changes reproducible.

## Security

Report suspected vulnerabilities privately according to [SECURITY.md](SECURITY.md).

## License

Licensed under the [MIT License](LICENSE).
