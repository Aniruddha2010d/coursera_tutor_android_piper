import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../models/course_models.dart';
import 'math_ast.dart';

class StagePalette {
  final String id;
  final String name;
  final bool isLight;
  final Color bgTop;
  final Color bgBottom;
  final Color grid;
  final Color textPrimary;
  final Color textSecondary;
  final Color accentPrimary;
  final Color accentSecondary;
  final Color accentSuccess;
  final Color accentDanger;
  final Color cardBg;
  final Color cardBorder;
  final Color captionBg;
  final Color captionText;

  const StagePalette({
    required this.id,
    required this.name,
    required this.isLight,
    required this.bgTop,
    required this.bgBottom,
    required this.grid,
    required this.textPrimary,
    required this.textSecondary,
    required this.accentPrimary,
    required this.accentSecondary,
    required this.accentSuccess,
    required this.accentDanger,
    required this.cardBg,
    required this.cardBorder,
    required this.captionBg,
    required this.captionText,
  });

  static const Map<String, StagePalette> all = {
    '3b1b_slate': StagePalette(
      id: '3b1b_slate',
      name: '3B1B Slate',
      isLight: false,
      bgTop: Color(0xFF0B1120),
      bgBottom: Color(0xFF0F172A),
      grid: Color(0x1694A3B8),
      textPrimary: Color(0xFFF8FAFC),
      textSecondary: Color(0xFF94A3B8),
      accentPrimary: Color(0xFF58C4DD),
      accentSecondary: Color(0xFFF4B942),
      accentSuccess: Color(0xFF7EE081),
      accentDanger: Color(0xFFFF6B6B),
      cardBg: Color(0xE80F172A),
      cardBorder: Color(0x4094A3B8),
      captionBg: Color(0xDB020617),
      captionText: Color(0xFFF8FAFC),
    ),
    'coursera_light': StagePalette(
      id: 'coursera_light',
      name: 'Coursera Daylight',
      isLight: true,
      bgTop: Color(0xFFF8FBFF),
      bgBottom: Color(0xFFEEF4FF),
      grid: Color(0x160056D2),
      textPrimary: Color(0xFF0F172A),
      textSecondary: Color(0xFF475569),
      accentPrimary: Color(0xFF0056D2),
      accentSecondary: Color(0xFFD97706),
      accentSuccess: Color(0xFF15803D),
      accentDanger: Color(0xFFDC2626),
      cardBg: Color(0xF5FFFFFF),
      cardBorder: Color(0x380056D2),
      captionBg: Color(0xE00F172A),
      captionText: Color(0xFFFFFFFF),
    ),
    'midnight_oled': StagePalette(
      id: 'midnight_oled',
      name: 'Midnight OLED',
      isLight: false,
      bgTop: Color(0xFF000000),
      bgBottom: Color(0xFF05070D),
      grid: Color(0x1294A3B8),
      textPrimary: Color(0xFFF8FAFC),
      textSecondary: Color(0xFF94A3B8),
      accentPrimary: Color(0xFF38BDF8),
      accentSecondary: Color(0xFFFBBF24),
      accentSuccess: Color(0xFF4ADE80),
      accentDanger: Color(0xFFFB7185),
      cardBg: Color(0xF00A0E18),
      cardBorder: Color(0x4038BDF8),
      captionBg: Color(0xE8000000),
      captionText: Color(0xFFF8FAFC),
    ),
    'blueprint_pro': StagePalette(
      id: 'blueprint_pro',
      name: 'Blueprint Pro',
      isLight: false,
      bgTop: Color(0xFF0A2540),
      bgBottom: Color(0xFF0D325A),
      grid: Color(0x2093C5FD),
      textPrimary: Color(0xFFF0F9FF),
      textSecondary: Color(0xFFBAE6FD),
      accentPrimary: Color(0xFF38BDF8),
      accentSecondary: Color(0xFFFDE047),
      accentSuccess: Color(0xFF86EFAC),
      accentDanger: Color(0xFFFCA5A5),
      cardBg: Color(0xEC0A2540),
      cardBorder: Color(0x4D93C5FD),
      captionBg: Color(0xE007182C),
      captionText: Color(0xFFF0F9FF),
    ),
    'warm_paper': StagePalette(
      id: 'warm_paper',
      name: 'Warm Paper',
      isLight: true,
      bgTop: Color(0xFFFCF8EE),
      bgBottom: Color(0xFFF5EDD9),
      grid: Color(0x1A785A28),
      textPrimary: Color(0xFF1E293B),
      textSecondary: Color(0xFF57534E),
      accentPrimary: Color(0xFF0369A1),
      accentSecondary: Color(0xFFB45309),
      accentSuccess: Color(0xFF15803D),
      accentDanger: Color(0xFFB91C1C),
      cardBg: Color(0xF5FFFCF4),
      cardBorder: Color(0x3D785A28),
      captionBg: Color(0xE01C1917),
      captionText: Color(0xFFFEF9C3),
    ),
  };

  static StagePalette of(String id) => all[id] ?? all['3b1b_slate']!;
}

class SketchStroke {
  final Color color;
  final List<Offset> points;
  SketchStroke(this.color, this.points);
}

class StagePainter extends CustomPainter {
  static const double worldW = 960.0;
  static const double worldH = 460.0;

  final SceneData? scene;
  final LessonData? lesson;
  final StagePalette palette;
  final Map<String, double> sliders;
  final int segmentIndex;
  final double segmentFraction;
  final bool captionsEnabled;
  final String activeClause;
  final int activeWordIndex;
  final bool showGrid;
  final Offset? probeWorld;
  final List<SketchStroke> annotations;

  StagePainter({
    required this.scene,
    required this.lesson,
    required this.palette,
    required this.sliders,
    required this.segmentIndex,
    required this.segmentFraction,
    required this.captionsEnabled,
    required this.activeClause,
    required this.activeWordIndex,
    this.showGrid = true,
    this.probeWorld,
    this.annotations = const [],
  });

  @override
  void paint(Canvas canvas, Size size) {
    if (size.width <= 0 || size.height <= 0) return;

    // 1. Matte background gradient
    final bgPaint = Paint()
      ..shader = LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [palette.bgTop, palette.bgBottom],
      ).createShader(Offset.zero & size);
    canvas.drawRect(Offset.zero & size, bgPaint);

    // 2. Fit 960x460 logical world cleanly inside viewport
    final scale = math.min(size.width / worldW, size.height / worldH);
    final ox = (size.width - worldW * scale) * 0.5;
    final oy = (size.height - worldH * scale) * 0.5;

    canvas.save();
    canvas.translate(ox, oy);
    canvas.scale(scale, scale);

    if (showGrid) _drawGrid(canvas);
    _drawSceneHeader(canvas);

    final activeCurves = <Map<String, dynamic>>[];
    final tl = scene?.timeline ?? const [];
    if (tl.isNotEmpty) {
      for (final item in tl) {
        final rawP = _timelineProgress(item);
        if (rawP <= 0.001) continue;
        final eased = _ease(item.easing, rawP);
        _drawPrimitive(canvas, item.primitive, eased, rawP, activeCurves);
      }
    } else {
      _drawFallbackCard(canvas);
    }

    if (probeWorld != null && activeCurves.isNotEmpty) {
      _drawCurveProbe(canvas, probeWorld!, activeCurves);
    }

    // Whiteboard annotations
    for (final st in annotations) {
      if (st.points.length < 2) continue;
      final p = Paint()
        ..color = st.color
        ..strokeWidth = 3.2
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round
        ..style = PaintingStyle.stroke;
      final path = Path()..moveTo(st.points.first.dx, st.points.first.dy);
      for (int i = 1; i < st.points.length; i++) {
        path.lineTo(st.points[i].dx, st.points[i].dy);
      }
      canvas.drawPath(path, p);
    }

    if (captionsEnabled && activeClause.trim().isNotEmpty) {
      _drawKaraokeCaption(canvas, activeClause.trim());
    }

    canvas.restore();
  }

  double _timelineProgress(TimelineItem item) {
    final nowPos = segmentIndex + segmentFraction.clamp(0.0, 1.0);
    final startPos = item.startSeg + item.startFrac.clamp(0.0, 1.0);
    final endPos = math.max(startPos + 0.001, item.endSeg + item.endFrac.clamp(0.0, 1.0));
    if (nowPos <= startPos) return 0.0;
    if (nowPos >= endPos) return 1.0;
    return (nowPos - startPos) / (endPos - startPos);
  }

  double _ease(String name, double rawT) {
    final t = rawT.clamp(0.0, 1.0);
    if (name == 'easeInOutCubic') {
      return t < 0.5 ? 4 * t * t * t : 1 - math.pow(-2 * t + 2, 3) / 2;
    }
    if (name == 'spring') {
      if (t <= 0) return 0;
      if (t >= 1) return 1;
      return (math.pow(2, -9 * t) * math.sin((t * 10 - 0.75) * (2 * math.pi / 3.2)) + 1).clamp(0.0, 1.06);
    }
    final u = 1.0 - t;
    return 1.0 - u * u * u;
  }

  Color _parseColor(dynamic raw, Color fallback) {
    if (raw is! String || raw.isEmpty) return fallback;
    final s = raw.trim();
    if (s.startsWith('#')) {
      final hex = s.substring(1);
      if (hex.length == 6) {
        final v = int.tryParse(hex, radix: 16);
        if (v != null) return _adaptLight(Color(0xFF000000 | v));
      }
    }
    return fallback;
  }

  Color _adaptLight(Color c) {
    if (!palette.isLight) return c;
    if (c.computeLuminance() > 0.72) return const Color(0xFF0F172A);
    return c;
  }

  void _drawGrid(Canvas canvas) {
    final p = Paint()
      ..color = palette.grid
      ..strokeWidth = 1.0;
    for (double x = 80; x < worldW; x += 80) {
      canvas.drawLine(Offset(x, 0), Offset(x, worldH), p);
    }
    for (double y = 80; y < worldH; y += 80) {
      canvas.drawLine(Offset(0, y), Offset(worldW, y), p);
    }
  }

  void _drawSceneHeader(Canvas canvas) {
    if (scene == null && lesson == null) return;
    final badge = (scene?.label ?? 'STAGE').toUpperCase();
    final heading = scene?.heading ?? lesson?.title ?? '';
    final sub = scene?.sub ?? '';

    final badgeTp = _layoutText(badge, 11, FontWeight.w700, palette.accentPrimary);
    final bw = badgeTp.width + 18;
    final pillRect = RRect.fromRectAndRadius(Rect.fromLTWH(28, 22, bw, 22), const Radius.circular(11));
    canvas.drawRRect(pillRect, Paint()..color = palette.accentPrimary.withOpacity(0.16));
    badgeTp.paint(canvas, Offset(37, 22 + (22 - badgeTp.height) * 0.5));

    final headTp = _layoutText(heading, 19, FontWeight.w700, palette.textPrimary, maxWidth: worldW - bw - 72);
    headTp.paint(canvas, Offset(36 + bw, 22));

    if (sub.isNotEmpty) {
      final subTp = _layoutText(sub, 12.5, FontWeight.w500, palette.textSecondary, maxWidth: worldW - 64);
      subTp.paint(canvas, const Offset(30, 50));
    }

    canvas.drawLine(
      const Offset(28, 74),
      const Offset(worldW - 28, 74),
      Paint()..color = palette.grid..strokeWidth = 1.2,
    );
  }

  void _drawPrimitive(Canvas canvas, Map<String, dynamic> p, double t, double rawP, List<Map<String, dynamic>> activeCurves) {
    final type = (p['type'] ?? '').toString();
    final alpha = (rawP * 1.4).clamp(0.0, 1.0);

    switch (type) {
      case 'rect':
        _drawRect(canvas, p, t, alpha);
      case 'line':
        _drawLine(canvas, p, t, alpha);
      case 'curve':
        _drawCurve(canvas, p, t, alpha, activeCurves);
      case 'equation':
        _drawEquation(canvas, p, t, alpha);
      case 'callout':
        _drawCallout(canvas, p, t, alpha);
      case 'dot':
        _drawDot(canvas, p, t, alpha);
      case 'code_block':
        _drawCodeBlock(canvas, p, t, alpha);
      case 'smart_memory':
        _drawSmartMemory(canvas, p, t, alpha);
      case 'smart_array':
        _drawSmartArray(canvas, p, t, alpha);
      case 'smart_tree':
        _drawSmartTree(canvas, p, t, alpha);
      case 'smart_flow':
        _drawSmartFlow(canvas, p, t, alpha);
      case 'smart_compare':
        _drawSmartCompare(canvas, p, t, alpha);
      default:
        break;
    }
  }

  void _drawRect(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final w = _d(p['width'], 200), h = _d(p['height'], 120);
    final cx = _d(p['x'], 480), cy = _d(p['y'], 230);
    final col = _parseColor(p['color'], palette.accentPrimary);
    final rrect = RRect.fromRectAndRadius(Rect.fromCenter(center: Offset(cx, cy), width: w, height: h), const Radius.circular(12));
    canvas.drawRRect(rrect, Paint()..color = col.withOpacity(0.10 * alpha));
    canvas.drawRRect(rrect, Paint()..color = col.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = _d(p['lineWidth'], 2.2));
  }

  void _drawLine(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final x1 = _d(p['x1'], 80), y1 = _d(p['y1'], 370), x2 = _d(p['x2'], 550), y2 = _d(p['y2'], 370);
    final prog = t.clamp(0.0, 1.0);
    final col = _parseColor(p['color'], palette.textSecondary).withOpacity(alpha);
    canvas.drawLine(
      Offset(x1, y1),
      Offset(x1 + (x2 - x1) * prog, y1 + (y2 - y1) * prog),
      Paint()..color = col..strokeWidth = _d(p['lineWidth'], 2.0)..strokeCap = StrokeCap.round,
    );
  }

  void _drawCurve(Canvas canvas, Map<String, dynamic> p, double t, double alpha, List<Map<String, dynamic>> activeCurves) {
    final plot = (p['plot'] is Map) ? Map<String, dynamic>.from(p['plot'] as Map) : <String, dynamic>{};
    final px = _d(plot['x'], 80), py = _d(plot['y'], 108), pw = _d(plot['width'], 470), ph = _d(plot['height'], 262);
    final xMin = _d(p['xMin'], 0), xMax = _d(p['xMax'], 10), yMin = _d(p['yMin'], 0), yMax = _d(p['yMax'], 100);
    final xSpan = math.max(1e-6, xMax - xMin);
    final ySpan = math.max(1e-6, yMax - yMin);
    final expr = (p['expr'] ?? 'x').toString();
    final col = _parseColor(p['color'], palette.accentPrimary);
    final prog = t.clamp(0.0, 1.0);
    final samples = _d(p['samples'], 160).round().clamp(32, 200);

    activeCurves.add({'expr': expr, 'color': col, 'px': px, 'py': py, 'pw': pw, 'ph': ph, 'xMin': xMin, 'xMax': xMax, 'yMin': yMin, 'yMax': yMax});

    double toX(double xv) => px + ((xv - xMin) / xSpan) * pw;
    double toY(double yv) => py + ph - ((yv - yMin) / ySpan) * ph;

    canvas.save();
    canvas.clipRect(Rect.fromLTWH(px - 2, py - 6, pw + 4, ph + 10));

    final vars = Map<String, double>.from(sliders);

    // Optional Riemann area rectangles
    if (p['area'] is Map) {
      final a = p['area'] as Map;
      final rects = _d(a['rectangles'], 16).round().clamp(4, 48);
      final baseVal = _d(a['baseline'], yMin);
      final baseY = toY(baseVal).clamp(py, py + ph);
      final barW = pw / rects;
      final dx = xSpan / rects;
      final visible = (rects * prog).floor();
      final fillP = Paint()..color = col.withOpacity(0.18 * alpha);
      final strokeP = Paint()..color = col.withOpacity(0.42 * alpha)..style = PaintingStyle.stroke..strokeWidth = 1.0;

      for (int i = 0; i <= visible && i < rects; i++) {
        vars['x'] = xMin + (i + 0.5) * dx;
        final yv = MathExprEngine.evaluate(expr, vars);
        if (!yv.isFinite) continue;
        final topY = toY(yv).clamp(py, py + ph);
        final rect = Rect.fromLTRB(px + i * barW + 1, math.min(topY, baseY), px + (i + 1) * barW - 1, math.max(topY, baseY));
        if (rect.height > 0.5) {
          canvas.drawRect(rect, fillP);
          canvas.drawRect(rect, strokeP);
        }
      }
    }

    // Main vector path with asymptote jump guard
    final path = Path();
    bool down = false;
    double lastSy = 0;
    final maxStep = math.max(1, (samples * prog).floor());
    for (int i = 0; i <= maxStep; i++) {
      final xv = xMin + (i / samples) * xSpan;
      vars['x'] = xv;
      final yv = MathExprEngine.evaluate(expr, vars);
      if (!yv.isFinite || yv < yMin - ySpan * 2 || yv > yMax + ySpan * 2) {
        down = false;
        continue;
      }
      final sx = toX(xv);
      final sy = toY(yv).clamp(py - 4, py + ph + 4);
      if (down && (sy - lastSy).abs() > ph * 0.75) down = false;
      if (!down) { path.moveTo(sx, sy); down = true; } else { path.lineTo(sx, sy); }
      lastSy = sy;
    }
    canvas.drawPath(
      path,
      Paint()
        ..color = col.withOpacity(alpha)
        ..strokeWidth = _d(p['lineWidth'], 3.2)
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round
        ..style = PaintingStyle.stroke,
    );
    canvas.restore();
  }

  void _drawEquation(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final x = _d(p['x'], 64), y = _d(p['y'], 130);
    final fs = _d(p['fontSize'], 18).clamp(12.0, 30.0);
    final parts = (p['parts'] is List && (p['parts'] as List).isNotEmpty)
        ? (p['parts'] as List)
        : [
            {'text': (p['text'] ?? '').toString(), 'color': p['color']}
          ];
    final text = parts.map((e) => (e is Map ? e['text'] ?? '' : e).toString()).join();
    final col = _parseColor(parts.first is Map ? (parts.first as Map)['color'] : p['color'], palette.textPrimary);
    final maxW = math.max(120.0, worldW - x - 24);
    final tp = _layoutText(text, fs, FontWeight.w600, col.withOpacity(alpha), maxWidth: maxW, mono: true);

    if (p['box'] == true) {
      final boxCol = _parseColor(p['boxColor'], palette.accentPrimary);
      final rect = RRect.fromRectAndRadius(
        Rect.fromLTWH(x - 6, y - tp.height * 0.5 - 8, math.min(maxW + 16, tp.width + 24), tp.height + 16),
        const Radius.circular(10),
      );
      canvas.drawRRect(rect, Paint()..color = palette.cardBg.withOpacity(alpha));
      canvas.drawRRect(rect, Paint()..color = boxCol.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 1.6);
      tp.paint(canvas, Offset(x + 6, y - tp.height * 0.5));
    } else {
      tp.paint(canvas, Offset(x, y - tp.height * 0.5));
    }
  }

  void _drawCallout(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final x = _d(p['x'], 518), y = _d(p['y'], 190);
    final w = math.min(_d(p['width'], 360), worldW - x - 16);
    final h = _d(p['height'], 50);
    final col = _parseColor(p['color'], palette.accentSuccess);

    if (p['targetX'] is num && p['targetY'] is num) {
      final tx = (p['targetX'] as num).toDouble(), ty = (p['targetY'] as num).toDouble();
      final ax = tx < x ? x : (tx > x + w ? x + w : x + w * 0.5);
      final ay = ty < y ? y : (ty > y + h ? y + h : y + h * 0.5);
      canvas.drawLine(Offset(ax, ay), Offset(tx, ty), Paint()..color = col.withOpacity(0.8 * alpha)..strokeWidth = 1.6);
      canvas.drawCircle(Offset(tx, ty), 3.6, Paint()..color = col.withOpacity(alpha));
    }

    final rrect = RRect.fromRectAndRadius(Rect.fromLTWH(x, y, w, h), const Radius.circular(10));
    canvas.drawRRect(rrect, Paint()..color = palette.cardBg.withOpacity(alpha));
    canvas.drawRRect(rrect, Paint()..color = col.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 1.6);
    canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(x, y, 4.5, h), const Radius.circular(3)), Paint()..color = col.withOpacity(alpha));

    final tp = _layoutText((p['text'] ?? '').toString(), 13.5, FontWeight.w600, palette.textPrimary.withOpacity(alpha), maxWidth: w - 24, maxLines: 2);
    tp.paint(canvas, Offset(x + 14, y + (h - tp.height) * 0.5));
  }

  void _drawDot(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final x = _d(p['x'], 0), y = _d(p['y'], 0), r = _d(p['radius'], 6);
    final col = _parseColor(p['color'], palette.accentPrimary);
    canvas.drawCircle(Offset(x, y), r, Paint()..color = col.withOpacity(alpha));
    final lbl = (p['label'] ?? '').toString();
    if (lbl.isNotEmpty) {
      final tp = _layoutText(lbl, 13.5, FontWeight.w600, palette.textPrimary.withOpacity(alpha), maxWidth: math.max(80, worldW - x - 28));
      tp.paint(canvas, Offset(x + r + 10, y - tp.height * 0.5));
    }
  }

  void _drawCodeBlock(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final x = _d(p['x'], 48), y = _d(p['y'], 106), w = _d(p['width'], 864), h = _d(p['height'], 280);
    final lines = ((p['lines'] as List?) ?? const []).map((e) => e.toString()).toList();
    final hl = ((p['highlightLines'] as List?) ?? const []).whereType<num>().map((e) => e.toInt()).toSet();
    final accent = _parseColor(p['color'], palette.accentPrimary);

    final rrect = RRect.fromRectAndRadius(Rect.fromLTWH(x, y, w, h), const Radius.circular(10));
    canvas.drawRRect(rrect, Paint()..color = const Color(0xFF0A0F1E).withOpacity(alpha));
    canvas.drawRRect(rrect, Paint()..color = accent.withOpacity(0.65 * alpha)..style = PaintingStyle.stroke..strokeWidth = 1.6);

    final vis = (lines.length * t.clamp(0.0, 1.0)).ceil();
    for (int i = 0; i < vis && i < lines.length; i++) {
      final ly = y + 14 + i * 21.0;
      if (ly + 20 > y + h - 8) break;
      if (hl.contains(i + 1)) {
        canvas.drawRect(Rect.fromLTWH(x + 4, ly - 2, w - 8, 20), Paint()..color = accent.withOpacity(0.20 * alpha));
      }
      final numTp = _layoutText('${i + 1}'.padLeft(2), 12.5, FontWeight.w500, const Color(0xFF64748B), mono: true);
      numTp.paint(canvas, Offset(x + 12, ly));
      final codeTp = _layoutText(lines[i], 12.5, FontWeight.w500, hl.contains(i + 1) ? Colors.white : const Color(0xFFE2E8F0), maxWidth: w - 52, mono: true);
      codeTp.paint(canvas, Offset(x + 38, ly));
    }
  }

  void _drawSmartMemory(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final regions = ((p['regions'] as List?) ?? const []).whereType<Map>().toList();
    if (regions.isEmpty) return;
    final cols = math.min(3, regions.length);
    const gap = 20.0;
    final cardW = (880.0 - gap * (cols - 1)) / cols;
    const cardH = 264.0;
    final startX = (worldW - (cardW * cols + gap * (cols - 1))) * 0.5;
    const startY = 108.0;
    final colors = [palette.accentPrimary, palette.accentSecondary, palette.accentSuccess];

    for (int i = 0; i < cols; i++) {
      final reg = regions[i];
      final col = colors[i % colors.length];
      final rx = startX + i * (cardW + gap);
      final rr = RRect.fromRectAndRadius(Rect.fromLTWH(rx, startY, cardW, cardH), const Radius.circular(12));
      canvas.drawRRect(rr, Paint()..color = palette.cardBg.withOpacity(alpha));
      canvas.drawRRect(rr, Paint()..color = col.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 2.0);
      canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(rx, startY, cardW, 34), const Radius.circular(12)), Paint()..color = col.withOpacity(0.18 * alpha));

      final hTp = _layoutText((reg['name'] ?? 'REGION').toString(), 12.5, FontWeight.w700, col, maxWidth: cardW - 22, mono: true);
      hTp.paint(canvas, Offset(rx + 12, startY + 9));

      final cells = ((reg['cells'] as List?) ?? const []).map((e) => e.toString()).toList();
      final show = (cells.length * t.clamp(0.0, 1.0)).ceil();
      final cellH = ((cardH - 54) / math.max(1, cells.length) - 6).clamp(28.0, 46.0);
      for (int c = 0; c < show && c < cells.length; c++) {
        final cy = startY + 46 + c * (cellH + 6);
        if (cy + cellH > startY + cardH - 8) break;
        final crr = RRect.fromRectAndRadius(Rect.fromLTWH(rx + 12, cy, cardW - 24, cellH), const Radius.circular(7));
        canvas.drawRRect(crr, Paint()..color = col.withOpacity(0.10 * alpha));
        canvas.drawRRect(crr, Paint()..color = col.withOpacity(0.45 * alpha)..style = PaintingStyle.stroke..strokeWidth = 1.2);
        final cTp = _layoutText(cells[c], 12.0, FontWeight.w600, palette.textPrimary, maxWidth: cardW - 40, mono: true);
        cTp.paint(canvas, Offset(rx + 20, cy + (cellH - cTp.height) * 0.5));
      }
    }
  }

  void _drawSmartArray(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final vals = ((p['values'] as List?) ?? const []).map((e) => e.toString()).toList();
    if (vals.isEmpty) return;
    final n = vals.length;
    const gap = 8.0;
    final boxW = ((840.0 - gap * (n - 1)) / n).clamp(44.0, 96.0);
    const boxH = 68.0;
    final totalW = n * boxW + (n - 1) * gap;
    final startX = (worldW - totalW) * 0.5;
    const y = 205.0;
    final hl = (p['highlight'] is List && (p['highlight'] as List).length == 2)
        ? [(p['highlight'][0] as num).toInt(), (p['highlight'][1] as num).toInt()]
        : null;

    if (hl != null && hl[0] >= 0 && hl[1] < n && hl[1] >= hl[0]) {
      final wx = startX + hl[0] * (boxW + gap) - 6;
      final ww = (hl[1] - hl[0] + 1) * boxW + (hl[1] - hl[0]) * gap + 12;
      final wr = RRect.fromRectAndRadius(Rect.fromLTWH(wx, y - 10, ww, boxH + 20), const Radius.circular(12));
      canvas.drawRRect(wr, Paint()..color = palette.accentPrimary.withOpacity(0.14 * alpha));
      canvas.drawRRect(wr, Paint()..color = palette.accentPrimary.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 2.0);
    }

    final vis = math.max(1, (n * t.clamp(0.0, 1.0)).ceil());
    for (int i = 0; i < vis; i++) {
      final bx = startX + i * (boxW + gap);
      final inHl = hl != null && i >= hl[0] && i <= hl[1];
      final rr = RRect.fromRectAndRadius(Rect.fromLTWH(bx, y, boxW, boxH), const Radius.circular(10));
      canvas.drawRRect(rr, Paint()..color = (inHl ? palette.accentPrimary.withOpacity(0.22) : palette.cardBg).withOpacity(alpha));
      canvas.drawRRect(rr, Paint()..color = (inHl ? palette.accentPrimary : palette.cardBorder).withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = inHl ? 2.2 : 1.5);
      final vTp = _layoutText(vals[i], 19, FontWeight.w700, palette.textPrimary, mono: true);
      vTp.paint(canvas, Offset(bx + (boxW - vTp.width) * 0.5, y + (boxH - vTp.height) * 0.5));
      final iTp = _layoutText('[$i]', 11, FontWeight.w600, palette.textSecondary, mono: true);
      iTp.paint(canvas, Offset(bx + (boxW - iTp.width) * 0.5, y + boxH + 8));
    }

    if (p['pointers'] is Map && t > 0.35) {
      final ptrs = p['pointers'] as Map;
      final colors = [palette.accentSecondary, palette.accentSuccess, palette.accentDanger, palette.accentPrimary];
      int ci = 0;
      for (final e in ptrs.entries) {
        final idx = (e.value is num) ? (e.value as num).toInt() : -1;
        if (idx < 0 || idx >= n) continue;
        final cx = startX + idx * (boxW + gap) + boxW * 0.5;
        final col = colors[ci++ % colors.length];
        final py = y - 46 - ((ci - 1) % 2) * 18;
        final pTp = _layoutText(e.key.toString(), 13, FontWeight.w700, col, mono: true);
        pTp.paint(canvas, Offset(cx - pTp.width * 0.5, py - 8));
        canvas.drawLine(Offset(cx, py + 8), Offset(cx, y - 10), Paint()..color = col..strokeWidth = 2.0);
      }
    }
  }

  void _drawSmartTree(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final nodes = ((p['nodes'] as List?) ?? const []).map((e) => e.toString()).toList();
    if (nodes.isEmpty) return;
    final hlSet = ((p['highlight'] as List?) ?? const []).map((e) => e.toString()).toSet();
    final vis = math.max(1, (nodes.length * t.clamp(0.0, 1.0)).ceil());
    final levels = (math.log(nodes.length) / math.ln2).floor() + 1;
    final levelGap = (240.0 / math.max(1, levels)).clamp(56.0, 84.0);
    final r = (24.0 - levels * 2).clamp(16.0, 24.0);

    final coords = <Offset?>[];
    for (int i = 0; i < nodes.length; i++) {
      if (nodes[i].isEmpty || nodes[i].toLowerCase() == 'null') { coords.add(null); continue; }
      final depth = (math.log(i + 1) / math.ln2).floor();
      final idxInLevel = i - ((1 << depth) - 1);
      final slots = 1 << depth;
      final x = (worldW - 780) * 0.5 + ((idxInLevel + 0.5) / slots) * 780;
      coords.add(Offset(x, 126.0 + depth * levelGap));
    }

    for (int i = 1; i < vis; i++) {
      final c = coords[i], par = coords[(i - 1) >> 1];
      if (c == null || par == null) continue;
      final active = hlSet.contains(nodes[i]) && hlSet.contains(nodes[(i - 1) >> 1]);
      canvas.drawLine(par, c, Paint()..color = (active ? palette.accentSecondary : palette.cardBorder).withOpacity(alpha)..strokeWidth = active ? 2.6 : 1.7);
    }
    for (int i = 0; i < vis; i++) {
      final c = coords[i];
      if (c == null) continue;
      final isHl = hlSet.contains(nodes[i]);
      canvas.drawCircle(c, r, Paint()..color = (isHl ? palette.accentPrimary.withOpacity(0.28) : palette.cardBg).withOpacity(alpha));
      canvas.drawCircle(c, r, Paint()..color = (isHl ? palette.accentPrimary : palette.textSecondary).withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = isHl ? 2.5 : 1.6);
      final tp = _layoutText(nodes[i], 14, FontWeight.w700, palette.textPrimary, mono: true);
      tp.paint(canvas, Offset(c.dx - tp.width * 0.5, c.dy - tp.height * 0.5));
    }
  }

  void _drawSmartFlow(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final steps = ((p['steps'] as List?) ?? const []).map((e) => e.toString()).toList();
    if (steps.isEmpty) return;
    final n = math.min(6, steps.length);
    const arrowW = 32.0;
    final boxW = ((880.0 - arrowW * (n - 1)) / n).clamp(110.0, 195.0);
    const boxH = 82.0;
    final startX = (worldW - (n * boxW + (n - 1) * arrowW)) * 0.5;
    const y = 200.0;
    final show = math.max(1, (n * t.clamp(0.0, 1.0)).ceil());

    for (int i = 0; i < show; i++) {
      final bx = startX + i * (boxW + arrowW);
      final col = (i == show - 1) ? palette.accentSecondary : palette.accentPrimary;
      final rr = RRect.fromRectAndRadius(Rect.fromLTWH(bx, y, boxW, boxH), const Radius.circular(12));
      canvas.drawRRect(rr, Paint()..color = palette.cardBg.withOpacity(alpha));
      canvas.drawRRect(rr, Paint()..color = col.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 2.0);
      final tp = _layoutText(steps[i], 13, FontWeight.w700, palette.textPrimary, maxWidth: boxW - 18, maxLines: 2, align: TextAlign.center);
      tp.paint(canvas, Offset(bx + (boxW - tp.width) * 0.5, y + (boxH - tp.height) * 0.5));
      if (i < show - 1) {
        canvas.drawLine(Offset(bx + boxW + 4, y + boxH * 0.5), Offset(bx + boxW + arrowW - 4, y + boxH * 0.5), Paint()..color = palette.accentPrimary..strokeWidth = 2.2);
      }
    }
  }

  void _drawSmartCompare(Canvas canvas, Map<String, dynamic> p, double t, double alpha) {
    final sides = [
      (46.0, (p['leftTitle'] ?? 'Approach A').toString(), ((p['leftItems'] as List?) ?? const []).map((e) => e.toString()).toList(), palette.accentPrimary),
      (494.0, (p['rightTitle'] ?? 'Approach B').toString(), ((p['rightItems'] as List?) ?? const []).map((e) => e.toString()).toList(), palette.accentSecondary),
    ];
    for (final s in sides) {
      final rr = RRect.fromRectAndRadius(Rect.fromLTWH(s.$1, 108, 420, 266), const Radius.circular(12));
      canvas.drawRRect(rr, Paint()..color = palette.cardBg.withOpacity(alpha));
      canvas.drawRRect(rr, Paint()..color = s.$4.withOpacity(alpha)..style = PaintingStyle.stroke..strokeWidth = 2.0);
      _layoutText(s.$2, 16.5, FontWeight.w700, s.$4, maxWidth: 388).paint(canvas, Offset(s.$1 + 18, 124));
      final show = (s.$3.length * t.clamp(0.0, 1.0)).ceil();
      for (int i = 0; i < show && i < s.$3.length; i++) {
        final iy = 162.0 + i * 44.0;
        if (iy + 36 > 372) break;
        canvas.drawCircle(Offset(s.$1 + 24, iy + 9), 3.5, Paint()..color = s.$4);
        _layoutText(s.$3[i], 13.0, FontWeight.w500, palette.textPrimary, maxWidth: 368, maxLines: 2).paint(canvas, Offset(s.$1 + 36, iy));
      }
    }
  }

  void _drawFallbackCard(Canvas canvas) {
    final rr = RRect.fromRectAndRadius(const Rect.fromLTWH(56, 102, worldW - 112, 286), const Radius.circular(16));
    canvas.drawRRect(rr, Paint()..color = palette.cardBg);
    canvas.drawRRect(rr, Paint()..color = palette.cardBorder..style = PaintingStyle.stroke..strokeWidth = 1.6);
    _layoutText(scene?.heading ?? lesson?.title ?? 'Coursera Tutor Stage', 21, FontWeight.w700, palette.textPrimary, maxWidth: worldW - 160).paint(canvas, const Offset(84, 126));
    final bullets = scene?.bullets ?? const [];
    for (int i = 0; i < math.min(bullets.length, 4); i++) {
      final by = 184.0 + i * 44.0;
      canvas.drawCircle(Offset(92, by + 9), 3.5, Paint()..color = palette.accentPrimary);
      _layoutText(bullets[i], 14.5, FontWeight.w500, palette.textSecondary, maxWidth: worldW - 196).paint(canvas, Offset(108, by));
    }
  }

  void _drawCurveProbe(Canvas canvas, Offset pt, List<Map<String, dynamic>> curves) {
    final c0 = curves.first;
    final px = c0['px'] as double, py = c0['py'] as double, pw = c0['pw'] as double, ph = c0['ph'] as double;
    if (pt.dx < px || pt.dx > px + pw || pt.dy < py || pt.dy > py + ph) return;
    final xMin = c0['xMin'] as double, xMax = c0['xMax'] as double;
    final xVal = xMin + ((pt.dx - px) / pw).clamp(0.0, 1.0) * (xMax - xMin);
    final vars = Map<String, double>.from(sliders)..['x'] = xVal;

    canvas.drawLine(Offset(pt.dx, py), Offset(pt.dx, py + ph), Paint()..color = palette.textSecondary.withOpacity(0.6)..strokeWidth = 1.2);
    final rows = <String>['x = ${xVal.toStringAsFixed(2)}'];
    for (int i = 0; i < curves.length; i++) {
      final cv = curves[i];
      final yv = MathExprEngine.evaluate(cv['expr'] as String, vars);
      if (!yv.isFinite) continue;
      final sy = (py + ph - ((yv - (cv['yMin'] as double)) / math.max(1e-6, (cv['yMax'] as double) - (cv['yMin'] as double))) * ph).clamp(py, py + ph);
      canvas.drawCircle(Offset(pt.dx, sy), 5, Paint()..color = cv['color'] as Color);
      rows.add('f${i + 1} = ${yv.toStringAsFixed(1)}');
    }
    final tipW = 124.0, tipH = 14.0 + rows.length * 16.0;
    final tx = (pt.dx + 12 + tipW > px + pw) ? pt.dx - tipW - 12 : pt.dx + 12;
    final ty = (pt.dy - tipH * 0.5).clamp(py + 4, py + ph - tipH - 4);
    canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(tx, ty, tipW, tipH), const Radius.circular(8)), Paint()..color = palette.captionBg);
    for (int i = 0; i < rows.length; i++) {
      _layoutText(rows[i], 11.5, FontWeight.w600, i == 0 ? Colors.white : (curves[i - 1]['color'] as Color), mono: true).paint(canvas, Offset(tx + 9, ty + 7 + i * 16.0));
    }
  }

  void _drawKaraokeCaption(Canvas canvas, String clause) {
    final words = clause.split(RegExp(r'\s+')).where((w) => w.isNotEmpty).toList();
    if (words.isEmpty) return;
    final spans = <InlineSpan>[];
    for (int i = 0; i < words.length; i++) {
      final spoken = activeWordIndex >= 0 && i == activeWordIndex;
      spans.add(TextSpan(
        text: i < words.length - 1 ? '${words[i]} ' : words[i],
        style: TextStyle(
          fontSize: 13.5,
          fontWeight: spoken ? FontWeight.w700 : FontWeight.w500,
          color: spoken ? Colors.white : palette.captionText,
          backgroundColor: spoken ? palette.accentPrimary.withOpacity(0.55) : null,
        ),
      ));
    }
    final tp = TextPainter(
      text: TextSpan(children: spans),
      textAlign: TextAlign.center,
      textDirection: TextDirection.ltr,
      maxLines: 2,
      ellipsis: '…',
    )..layout(maxWidth: worldW - 120);

    final pillW = tp.width + 28;
    final pillH = tp.height + 14;
    final px = (worldW - pillW) * 0.5;
    final py = worldH - pillH - 12;
    canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(px, py, pillW, pillH), const Radius.circular(10)), Paint()..color = palette.captionBg);
    tp.paint(canvas, Offset(px + 14, py + 7));
  }

  TextPainter _layoutText(
    String text,
    double size,
    FontWeight weight,
    Color color, {
    double maxWidth = double.infinity,
    int maxLines = 1,
    bool mono = false,
    TextAlign align = TextAlign.left,
  }) {
    final tp = TextPainter(
      text: TextSpan(
        text: text,
        style: TextStyle(
          fontSize: size,
          fontWeight: weight,
          color: color,
          fontFamily: mono ? 'monospace' : null,
        ),
      ),
      textDirection: TextDirection.ltr,
      textAlign: align,
      maxLines: maxLines,
      ellipsis: '…',
    )..layout(maxWidth: maxWidth);
    return tp;
  }

  double _d(dynamic v, double fb) => (v is num) ? v.toDouble() : fb;

  @override
  bool shouldRepaint(covariant StagePainter old) {
    return old.scene != scene ||
        old.lesson != lesson ||
        old.palette.id != palette.id ||
        old.segmentIndex != segmentIndex ||
        (old.segmentFraction - segmentFraction).abs() > 0.002 ||
        old.activeWordIndex != activeWordIndex ||
        old.activeClause != activeClause ||
        old.captionsEnabled != captionsEnabled ||
        old.probeWorld != probeWorld ||
        old.annotations.length != annotations.length ||
        old.sliders != sliders;
  }
}
