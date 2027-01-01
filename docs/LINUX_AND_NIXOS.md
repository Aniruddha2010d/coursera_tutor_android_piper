# Linux Desktop & NixOS Guide

Coursera Tutor v8 runs natively on Linux using **Flutter GTK3** + the shared **`libtutor_core.so`** Rust FFI library—no Electron, no Chromium WebView, and no background network daemon.

---

## NixOS (First-Class Support)

### Option 1: Build & Run in Reproducible Flake DevShell
```zsh
nix develop -c ./scripts/run_linux.sh
```

### Option 2: Run Prebuilt CI Tarball Without Compiling
Download `coursera-tutor-v8-linux-x86_64.tar.gz` from GitHub Actions/Releases, extract it, and run:
```zsh
tar -xzf coursera-tutor-v8-linux-x86_64.tar.gz
./coursera-tutor-linux/coursera-tutor
```

On NixOS, use `nix run . -- ./coursera-tutor-linux` instead so the flake supplies the required host libraries.

### Option 3: Declarative Install in `configuration.nix` or `home.nix`
`packaging/nixos/package.nix` uses `autoPatchelfHook` and `wrapGAppsHook3` to patch all shared libraries and wire `espeak-ng` + `zenity` cleanly:
```nix
environment.systemPackages = [
  (pkgs.callPackage ./packaging/nixos/package.nix {
    src = ./coursera-tutor-v8-linux-x86_64.tar.gz;
  })
];
```

### Option 4: Universal AppImage on NixOS
```zsh
nix-shell -p appimage-run --run "appimage-run CourseraTutor-v8-x86_64.AppImage"
```

---

## Other Linux Distributions

| Distro Family | Install Command |
| :--- | :--- |
| **Universal (Offline Sandbox)** | `flatpak install --user CourseraTutor-v8-x86_64.flatpak` |
| **Universal (Portable Single File)** | `chmod +x CourseraTutor-v8-x86_64.AppImage && ./CourseraTutor-v8-x86_64.AppImage` |
| **Debian / Ubuntu / Mint / Pop!_OS** | `sudo apt install ./coursera-tutor-v8-amd64.deb` |
| **Fedora / RHEL / openSUSE** | `sudo dnf install ./coursera-tutor-v8-x86_64.rpm` *(or `sudo zypper install`)* |
| **Arch / EndeavourOS / Manjaro** | `sudo pacman -U ./coursera-tutor-v8-x86_64.pkg.tar.zst` *(or `makepkg -si` in `packaging/arch/`)* |
| **Alpine Linux** | `sudo apk add --allow-untrusted ./coursera-tutor-v8-x86_64.apk` (Alpine package, not Android APK) |

---

## Optional Runtime Tools on Linux
- **`espeak-ng`:** Provides instant zero-config offline voice synthesis on Linux desktop.
- **`zenity` / `kdialog`:** Native file chooser dialog for importing `.tmd` and `.tutorpack.zip` files.
