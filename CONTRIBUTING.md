# Contributing

## Development setup

Use JDK 17 and Android SDK/NDK with Rust stable. Build the native ARM64 library before assembling the app:

```sh
rustup target add aarch64-linux-android
cargo install cargo-ndk

cd rust_core
cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release
cd ..
gradle assembleDebug
```

## Making changes

- Keep Android changes compatible with API 26 and `arm64-v8a`.
- Keep native Rust behavior and JNI names synchronized.
- Use descriptive commit messages and explain Android/Rust side effects.
- Do not commit API keys, private voices, course content, or generated build outputs.
- Update `README.md` or `docs/` when changing public formats or build steps.

## Pull requests

Before submitting:

1. Run `cargo test` in `rust_core`.
2. Run `gradle assembleDebug`.
3. Confirm the affected Android UI on an ARM64 device or emulator.
4. Include screenshots or APK details for visible or packaging changes.
