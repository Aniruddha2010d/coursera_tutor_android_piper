# Coursera Tutor Android

Coursera Tutor is an Android whiteboard study app for course packs, synchronized spoken lessons, quizzes, and revision notes. Bundled course packs and Piper voice playback work offline.

## Download and install

Download the APK from the repository's [GitHub Releases](https://github.com/Aniruddha2010d/coursera_tutor_android_piper/releases/latest). Open the downloaded APK on an Android device and approve installation if Android asks for permission to install apps from that source.

The first release is tagged `v1.0.0`. The Android app's internal version is `2.4.0-batch-c`.

## Study tools

- Animated whiteboard visuals, including Class XI Gravitation and Organic Chemistry diagrams.
- Narration synchronized to lesson segments, with offline Piper speech, captions, and playback-speed controls.
- Session notes, formula and trap review, quizzes, a missed-question deck, and Cram Mode.
- Search across lesson text and export/import of course progress as JSON.
- Importable `.course.json` packs and ZIP archives.

## Build from source

The Android APK workflow builds the Rust native core and Android app for `arm64-v8a`. To build locally, use JDK 17, Android SDK/NDK, Rust with the `aarch64-linux-android` target, `cargo-ndk`, and Gradle 8.10.2. The GitHub Actions workflow can also be run manually from the Actions tab.

```sh
cd rust_core
cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release
cd ..
gradle assembleDebug
```
