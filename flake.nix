{
  description = "Coursera Tutor v8 — 100% Offline Rust + Flutter Study Studio (NixOS & Linux)";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { self, nixpkgs, flake-utils }:
    flake-utils.lib.eachSystem [ "x86_64-linux" "aarch64-linux" ] (system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config = {
            allowUnfree = true;
            android_sdk.accept_license = true;
          };
        };

        runtimeLibs = with pkgs; [
          gtk3 glib cairo pango gdk-pixbuf atk harfbuzz libepoxy
          fontconfig freetype libGL libxkbcommon wayland
          xorg.libX11 xorg.libXcursor xorg.libXi xorg.libXrandr
          alsa-lib pipewire pulseaudio zlib xz stdenv.cc.cc.lib
        ];

        tutorCore = pkgs.rustPlatform.buildRustPackage {
          pname = "tutor-core";
          version = "8.0.0";
          src = ./rust_core;
          cargoLock = {
            lockFile = ./rust_core/Cargo.lock;
            allowBuiltinFetchGit = true;
          };
          doCheck = true;
          installPhase = ''
            mkdir -p $out/lib
            cp target/*/release/libtutor_core.so $out/lib/
          '';
        };

        runBundleScript = pkgs.writeShellApplication {
          name = "coursera-tutor-nixos";
          runtimeInputs = with pkgs; [ patchelf espeak-ng zenity pipewire pulseaudio alsa-utils ];
          text = ''
            set -euo pipefail
            BUNDLE_DIR="''${1:-./build/linux/x64/release/bundle}"
            if [ ! -x "$BUNDLE_DIR/coursera_tutor" ]; then
              echo "Bundle not found at $BUNDLE_DIR."
              echo "Run 'nix develop -c ./scripts/run_linux.sh' or pass extracted tarball dir:"
              echo "  nix run . -- /path/to/coursera-tutor-linux"
              exit 1
            fi
            export LD_LIBRARY_PATH="$BUNDLE_DIR/lib:${pkgs.lib.makeLibraryPath runtimeLibs}:''${LD_LIBRARY_PATH:-}"
            export XDG_DATA_DIRS="${pkgs.gsettings-desktop-schemas}/share/gsettings-schemas/${pkgs.gsettings-desktop-schemas.name}:${pkgs.gtk3}/share/gsettings-schemas/${pkgs.gtk3.name}:''${XDG_DATA_DIRS:-}"
            export GIO_MODULE_DIR="${pkgs.glib-networking}/lib/gio/modules"
            exec "${pkgs.stdenv.cc.bintools.dynamicLinker}" "$BUNDLE_DIR/coursera_tutor"
          '';
        };
      in
      {
        packages = {
          default = runBundleScript;
          tutor-core = tutorCore;
        };
        apps.default = {
          type = "app";
          program = "${runBundleScript}/bin/coursera-tutor-nixos";
        };
        devShells.default = pkgs.mkShell {
          name = "coursera-tutor-dev";
          nativeBuildInputs = with pkgs; [
            flutter rustc cargo cargo-ndk clang cmake ninja pkg-config
            patchelf jdk17 python3 espeak-ng zenity appimage-run
          ];
          buildInputs = runtimeLibs;
          LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath runtimeLibs;
          JAVA_HOME = "${pkgs.jdk17}/lib/openjdk";
          shellHook = ''
            echo "Coursera Tutor v8 NixOS DevShell ready (Flutter + Rust + GTK3 + espeak-ng)"
          '';
        };
      }
    );
}
