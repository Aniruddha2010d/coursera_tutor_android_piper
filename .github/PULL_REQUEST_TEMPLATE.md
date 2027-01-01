## Summary
<!-- Briefly describe what changed and why. -->

## Type of Change
- [ ] Bug fix
- [ ] New feature / `.tmd` primitive
- [ ] Performance / memory optimization
- [ ] Packaging / CI / documentation

## Verification Checklist
- [ ] Zero `INTERNET` permission in `android/app/src/main/AndroidManifest.xml` and no `--share=network` in Flatpak
- [ ] Zero blur/glass overhead added to `lib/theme/` or screens
- [ ] `(cd rust_core && cargo test)` passes
- [ ] `flutter analyze` and `flutter test` pass
- [ ] Updated relevant `.md` documentation (if behavior or CLI flags changed)
