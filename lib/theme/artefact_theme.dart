import 'package:flutter/material.dart';

class ArtefactTones extends ThemeExtension<ArtefactTones> {
  final Color deskBg;
  final Color surface;
  final Color surfaceAlt;
  final Color border;
  final Color paperBg;
  final Color paperBorder;
  final Color skyBg;
  final Color skyBorder;
  final Color sageBg;
  final Color sageBorder;
  final Color sageInk;
  final Color lavenderBg;
  final Color lavenderBorder;
  final Color butterBg;
  final Color butterBorder;
  final Color butterInk;
  final Color blushBg;
  final Color blushBorder;
  final Color blushInk;

  const ArtefactTones({
    required this.deskBg,
    required this.surface,
    required this.surfaceAlt,
    required this.border,
    required this.paperBg,
    required this.paperBorder,
    required this.skyBg,
    required this.skyBorder,
    required this.sageBg,
    required this.sageBorder,
    required this.sageInk,
    required this.lavenderBg,
    required this.lavenderBorder,
    required this.butterBg,
    required this.butterBorder,
    required this.butterInk,
    required this.blushBg,
    required this.blushBorder,
    required this.blushInk,
  });

  static const light = ArtefactTones(
    deskBg: Color(0xFFF6F7F9),
    surface: Color(0xFFFFFFFF),
    surfaceAlt: Color(0xFFF1F3F6),
    border: Color(0xFFE2E8F0),
    paperBg: Color(0xFFFAF8F3),
    paperBorder: Color(0xFFE5DFD0),
    skyBg: Color(0xFFEFF6FF),
    skyBorder: Color(0xFFBFDBFE),
    sageBg: Color(0xFFF0F7F2),
    sageBorder: Color(0xFFC4DEC9),
    sageInk: Color(0xFF16522B),
    lavenderBg: Color(0xFFF4F2FA),
    lavenderBorder: Color(0xFFD8D0EE),
    butterBg: Color(0xFFFEF9E7),
    butterBorder: Color(0xFFF3DF9B),
    butterInk: Color(0xFF714B08),
    blushBg: Color(0xFFFDF2F2),
    blushBorder: Color(0xFFF5C2C2),
    blushInk: Color(0xFF8C1D1D),
  );

  static const dark = ArtefactTones(
    deskBg: Color(0xFF0D1117),
    surface: Color(0xFF141922),
    surfaceAlt: Color(0xFF1B222E),
    border: Color(0xFF242E3F),
    paperBg: Color(0xFF1B1A16),
    paperBorder: Color(0xFF333026),
    skyBg: Color(0xFF122136),
    skyBorder: Color(0xFF213D63),
    sageBg: Color(0xFF12241A),
    sageBorder: Color(0xFF224432),
    sageInk: Color(0xFFBBF7D0),
    lavenderBg: Color(0xFF1D182C),
    lavenderBorder: Color(0xFF362C52),
    butterBg: Color(0xFF262010),
    butterBorder: Color(0xFF4A3D1B),
    butterInk: Color(0xFFFDE68A),
    blushBg: Color(0xFF2A1417),
    blushBorder: Color(0xFF52242A),
    blushInk: Color(0xFFFECACA),
  );

  @override
  ArtefactTones copyWith() => this;

  @override
  ArtefactTones lerp(covariant ThemeExtension<ArtefactTones>? other, double t) {
    if (other is! ArtefactTones) return this;
    return t < 0.5 ? this : other;
  }

  static ArtefactTones of(BuildContext context) =>
      Theme.of(context).extension<ArtefactTones>() ?? light;
}

ThemeData buildArtefactTheme(Brightness brightness) {
  final isDark = brightness == Brightness.dark;
  final tones = isDark ? ArtefactTones.dark : ArtefactTones.light;
  final cobalt = isDark ? const Color(0xFF3B82F6) : const Color(0xFF0056D2);

  return ThemeData(
    useMaterial3: true,
    brightness: brightness,
    scaffoldBackgroundColor: tones.deskBg,
    colorScheme: ColorScheme.fromSeed(
      seedColor: cobalt,
      brightness: brightness,
      primary: cobalt,
      surface: tones.surface,
    ),
    appBarTheme: AppBarTheme(
      elevation: 0,
      scrolledUnderElevation: 0,
      backgroundColor: tones.surface,
      foregroundColor: isDark ? const Color(0xFFF1F5F9) : const Color(0xFF111827),
      surfaceTintColor: Colors.transparent,
      shape: Border(bottom: BorderSide(color: tones.border, width: 1)),
    ),
    cardTheme: CardThemeData(
      elevation: 0,
      color: tones.surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: tones.border, width: 1),
      ),
    ),
    navigationBarTheme: NavigationBarThemeData(
      elevation: 0,
      backgroundColor: tones.surface,
      surfaceTintColor: Colors.transparent,
      indicatorColor: tones.skyBg,
    ),
    extensions: [tones],
  );
}
