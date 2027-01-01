{ lib, stdenv, autoPatchelfHook, wrapGAppsHook3, makeWrapper
, gtk3, glib, cairo, pango, gdk-pixbuf, atk, harfbuzz, libepoxy
, fontconfig, freetype, libGL, libxkbcommon, wayland, xorg
, alsa-lib, pipewire, pulseaudio, espeak-ng, zenity, zlib, xz, src
}:

stdenv.mkDerivation rec {
  pname = "coursera-tutor";
  version = "8.0.0";
  inherit src;

  nativeBuildInputs = [ autoPatchelfHook wrapGAppsHook3 makeWrapper ];
  buildInputs = [
    stdenv.cc.cc.lib gtk3 glib cairo pango gdk-pixbuf atk harfbuzz libepoxy
    fontconfig freetype libGL libxkbcommon wayland
    xorg.libX11 xorg.libXcursor xorg.libXi xorg.libXrandr
    alsa-lib pipewire pulseaudio zlib xz
  ];

  dontBuild = true;
  dontWrapGApps = true;

  installPhase = ''
    runHook preInstall
    mkdir -p $out/opt/coursera-tutor $out/bin $out/share/applications $out/share/icons/hicolor/scalable/apps
    cp -r ./* $out/opt/coursera-tutor/
    chmod +x $out/opt/coursera-tutor/coursera_tutor
    if [ -f $out/opt/coursera-tutor/com.tutor.coursera.desktop ]; then
      sed "s|Exec=.*|Exec=$out/bin/coursera-tutor %f|g" \
        $out/opt/coursera-tutor/com.tutor.coursera.desktop > $out/share/applications/com.tutor.coursera.desktop
    fi
    if [ -f $out/opt/coursera-tutor/com.tutor.coursera.svg ]; then
      cp $out/opt/coursera-tutor/com.tutor.coursera.svg $out/share/icons/hicolor/scalable/apps/com.tutor.coursera.svg
    fi
    makeWrapper $out/opt/coursera-tutor/coursera_tutor $out/bin/coursera-tutor \
      "''${gappsWrapperArgs[@]}" \
      --prefix PATH : "${lib.makeBinPath [ espeak-ng zenity ]}" \
      --prefix LD_LIBRARY_PATH : "$out/opt/coursera-tutor/lib:${lib.makeLibraryPath buildInputs}"
    runHook postInstall
  '';

  meta = with lib; {
    description = "100% Offline Rust + Flutter Course Studio (Artefact Desk + YouTube Player)";
    license = licenses.mit;
    platforms = [ "x86_64-linux" "aarch64-linux" ];
    mainProgram = "coursera-tutor";
  };
}
