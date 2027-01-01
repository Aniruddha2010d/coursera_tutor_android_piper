import 'dart:convert';
import 'dart:math' as math;
import '../models/course_models.dart';

class TmdCompiler {
  static const String _fence = '```';

  static const String aiAuthoringPrompt =
      'Write an offline interactive course in Tutor Markdown Deck (.tmd) format.\n'
      '1. Start with YAML frontmatter: course_id, title, subtitle, author, subject, total_hours, theme (3b1b_slate).\n'
      '2. Use `# Hour 1: Module Title` and `## L01: Lesson Title`.\n'
      '3. Add @duration, @formula, @trap, @note, @lab key=k label="Name" min=0 max=10 step=1 default=2 unit="".\n'
      '4. Add scenes with `### Scene 1: Title | Visual` (or | Lab | Array | Tree | Compare | Code).\n'
      '5. Use declarative visual blocks (ZERO coordinates): @memory, @array, @tree, @flow, @plot, @compare, @code c, @quiz.\n'
      '6. Write spoken narration as plain paragraphs (use [pause=350] for pauses).';

  static const String builtInSampleTmd =
      '---\n'
      'course_id: dsa_tmd_quickstart\n'
      'title: "DSA Memory & Trees (TMD Demo)"\n'
      'subtitle: "Zero-Coordinate Streaming Markdown Deck"\n'
      'author: "Offline Tutor Studio"\n'
      'subject: "cs"\n'
      'total_hours: 1.0\n'
      'theme: "3b1b_slate"\n'
      '---\n\n'
      '# Hour 1: Memory & Data Structures\n\n'
      '## L01: C Stack/Heap vs Python PyObject\n'
      '@duration 12 min\n'
      '@formula C: sizeof(int[n]) = 4n B  |  Python list = 56 + 8n + 28n B\n'
      '@trap Returning a pointer to a local stack array in C triggers Undefined Behavior.\n'
      '@note C packs 16 four-byte integers per 64-byte CPU cache line.\n'
      '@lab_title Memory Overhead Lab\n'
      '@lab key=k label="PyObject bytes" min=16 max=64 step=4 default=36 unit="B"\n'
      '@lab key=c_sz label="C int size" min=1 max=16 step=1 default=4 unit="B"\n\n'
      '### Scene 1: Stack vs Heap Memory | Visual\n'
      '```@memory\n'
      'C STACK: int n = 4 | int* p -> HEAP | LIFO auto-free\n'
      'C HEAP (64B Line): [10][20][30][40] | Contiguous 4B ints\n'
      'PYTHON HEAP: [ptr0, ptr1] | ptr -> PyLong(28B) | Refcount + Type\n'
      '```\n'
      'Before writing any algorithm, picture how the CPU fetches memory. [pause=320] C arrays sit side-by-side inside 64-byte cache lines, whereas Python lists chase pointers across the heap.\n\n'
      '### Scene 2: Live Memory Curve Lab | Lab\n'
      '```@plot\n'
      'x: 0..10\n'
      'y: 0..650\n'
      'eq: Mem(n) = k*n vs c_sz*n\n'
      'curve: k * x | #FF6B6B | Python Heap\n'
      'curve: c_sz * x | #58C4DD | C Contiguous | area\n'
      '```\n'
      'Open the Lab tab and drag the sliders to compare Python heap overhead against C contiguous arrays in real time!\n\n'
      '```@quiz\n'
      'Q: Why does C sum 10 million integers much faster than pure Python?\n'
      '- C skips integer addition\n'
      '* Contiguous 64-byte cache lines and zero PyObject boxing overhead\n'
      '- Python cannot use RAM\n'
      'EXP: Cache-line locality and native integer instructions avoid pointer chasing and dynamic type checks.\n'
      '```\n';

  static LessonData compileLessonSlice({
    required String markdown,
    required ManifestLessonRef ref,
  }) {
    final lines = const LineSplitter().convert(markdown);
    String formula = '';
    String trap = '';
    String duration = ref.duration;
    String labTitle = 'Interactive Parameter Lab';
    final notes = <String>[];
    final sliders = <LabSlider>[];
    final quizzes = <QuizItem>[];

    final scenes = <_MutableScene>[];
    _MutableScene? activeScene;
    bool inFrontmatter = false;
    bool inFence = false;
    String fenceKind = '';
    String fenceArg = '';
    final fenceLines = <String>[];

    _MutableScene ensureScene() {
      if (activeScene == null) {
        activeScene = _MutableScene(
          stamp: '00:00',
          label: 'Visual',
          title: '${ref.id} · Scene 1: ${ref.title}',
          heading: ref.title,
          sub: 'Declarative Interactive Stage',
        );
        scenes.add(activeScene!);
      }
      return activeScene!;
    }

    for (int i = 0; i < lines.length; i++) {
      final raw = lines[i];
      final t = raw.trim();

      if (i == 0 && t == '---') { inFrontmatter = true; continue; }
      if (inFrontmatter) { if (t == '---') inFrontmatter = false; continue; }

      if (inFence) {
        if (t == _fence) {
          inFence = false;
          if (fenceKind == 'quiz') {
            final q = _parseQuiz(fenceLines);
            if (q != null) quizzes.add(q);
          } else {
            final sc = ensureScene();
            final segIdx = math.max(0, sc.segments.length);
            sc.timeline.addAll(_compileVisual(fenceKind, fenceArg, fenceLines, segIdx));
          }
          fenceLines.clear();
          fenceKind = '';
          fenceArg = '';
        } else {
          fenceLines.add(raw);
        }
        continue;
      }

      if (t.isEmpty || t.startsWith('## ')) continue;

      if (t.startsWith('$_fence@')) {
        inFence = true;
        final rest = t.substring(4).trim();
        final sp = rest.indexOf(' ');
        fenceKind = (sp > 0 ? rest.substring(0, sp) : rest).toLowerCase();
        fenceArg = sp > 0 ? rest.substring(sp + 1).trim() : '';
        fenceLines.clear();
        continue;
      }
      if (t.startsWith(_fence)) {
        inFence = true;
        fenceKind = 'code';
        fenceArg = t.substring(3).trim();
        fenceLines.clear();
        continue;
      }

      if (t.startsWith('@formula ')) { formula = t.substring(9).trim(); continue; }
      if (t.startsWith('@trap ')) { trap = t.substring(6).trim(); continue; }
      if (t.startsWith('@note ')) { notes.add(t.substring(6).trim()); continue; }
      if (t.startsWith('@duration ')) { duration = t.substring(10).trim(); continue; }
      if (t.startsWith('@lab_title ')) { labTitle = t.substring(11).trim(); continue; }
      if (t.startsWith('@lab ')) {
        final kv = _parseKv(t.substring(5));
        if (kv['key'] != null) {
          sliders.add(LabSlider(
            key: kv['key']!,
            label: kv['label'] ?? kv['key']!,
            min: double.tryParse(kv['min'] ?? '') ?? 0,
            max: double.tryParse(kv['max'] ?? '') ?? 10,
            step: double.tryParse(kv['step'] ?? '') ?? 1,
            defaultValue: double.tryParse(kv['default'] ?? '') ?? 1,
            unit: kv['unit'] ?? '',
          ));
        }
        continue;
      }
      if (t.startsWith('### ')) {
        final parts = t.substring(4).trim().split('|').map((s) => s.trim()).toList();
        final heading = parts[0].replaceFirst(RegExp(r'^Scene\s+\d+\s*[:·-]\s*', caseSensitive: false), '').trim();
        final label = parts.length > 1 ? parts[1] : 'Visual';
        activeScene = _MutableScene(
          stamp: '0${scenes.length}:00',
          label: label,
          title: '${ref.id} · ${parts[0]}',
          heading: heading.isEmpty ? parts[0] : heading,
          sub: parts.length > 2 ? parts[2] : '$label · Native GPU Stage',
          quizIdx: label.toLowerCase() == 'quiz' ? 0 : null,
        );
        scenes.add(activeScene!);
        continue;
      }
      if (t.startsWith('- ') || t.startsWith('* ')) {
        ensureScene().bullets.add(t.substring(2).trim());
        continue;
      }

      final sc = ensureScene();
      final sIdx = sc.segments.length;
      sc.segments.add(SceneSegment(
        index: sIdx,
        bullet: sc.bullets.isNotEmpty ? math.min(sIdx, sc.bullets.length - 1) : -1,
        stage: sIdx,
        text: t,
      ));
    }

    if (scenes.isEmpty) ensureScene();
    final builtScenes = scenes.map((sc) {
      if (sc.segments.isEmpty) {
        sc.segments.add(SceneSegment(index: 0, text: sc.heading));
      }
      final lastSeg = sc.segments.length - 1;
      final clampedTl = sc.timeline
          .map((tl) => tl.startSeg > lastSeg
              ? TimelineItem(
                  startSeg: lastSeg,
                  endSeg: lastSeg,
                  startFrac: tl.startFrac,
                  endFrac: tl.endFrac,
                  easing: tl.easing,
                  primitive: tl.primitive,
                )
              : tl)
          .toList();
      return SceneData(
        stamp: sc.stamp,
        label: sc.label,
        title: sc.title,
        heading: sc.heading,
        sub: sc.sub,
        bullets: sc.bullets,
        quizIdx: sc.quizIdx,
        segments: sc.segments,
        timeline: clampedTl,
      );
    }).toList();

    return LessonData(
      id: ref.id,
      hour: ref.hour,
      hourTitle: ref.hourTitle,
      title: ref.title,
      section: ref.section,
      duration: duration,
      formula: formula,
      trap: trap,
      notes: notes,
      labTitle: labTitle,
      labSliders: sliders,
      scenes: builtScenes,
      quizzes: quizzes,
    );
  }

  static Map<String, String> _parseKv(String s) {
    final out = <String, String>{};
    final re = RegExp(r'([A-Za-z0-9_]+)\s*=\s*(?:"([^"]*)"|' "'" r"([^']*)'|(\S+))");
    for (final m in re.allMatches(s)) {
      out[m.group(1)!] = m.group(2) ?? m.group(3) ?? m.group(4) ?? '';
    }
    return out;
  }

  static QuizItem? _parseQuiz(List<String> lines) {
    String q = '';
    String exp = '';
    int ans = 0;
    final opts = <String>[];
    for (final r in lines) {
      final t = r.trim();
      if (t.isEmpty) continue;
      if (RegExp(r'^Q\s*:', caseSensitive: false).hasMatch(t)) {
        q = t.substring(t.indexOf(':') + 1).trim();
      } else if (RegExp(r'^EXP\s*:', caseSensitive: false).hasMatch(t)) {
        exp = t.substring(t.indexOf(':') + 1).trim();
      } else if (t.startsWith('* ')) {
        ans = opts.length;
        opts.add(t.substring(2).trim());
      } else if (t.startsWith('- ')) {
        opts.add(t.substring(2).trim());
      }
    }
    return (q.isNotEmpty && opts.length >= 2) ? QuizItem(q: q, opts: opts, ans: ans, exp: exp) : null;
  }

  static List<TimelineItem> _compileVisual(String kind, String arg, List<String> lines, int segIdx) {
    if (kind == 'plot') {
      double xMin = 0, xMax = 10, yMin = 0, yMax = 100;
      String eq = '';
      final curves = <Map<String, dynamic>>[];
      for (final l in lines) {
        final t = l.trim();
        final low = t.toLowerCase();
        if (low.startsWith('x:')) {
          final p = t.substring(2).split('..');
          if (p.length == 2) { xMin = double.tryParse(p[0].trim()) ?? 0; xMax = double.tryParse(p[1].trim()) ?? 10; }
        } else if (low.startsWith('y:')) {
          final p = t.substring(2).split('..');
          if (p.length == 2) { yMin = double.tryParse(p[0].trim()) ?? 0; yMax = double.tryParse(p[1].trim()) ?? 100; }
        } else if (low.startsWith('eq:') || low.startsWith('title:')) {
          eq = t.substring(t.indexOf(':') + 1).trim();
        } else if (low.startsWith('curve:')) {
          final p = t.substring(6).split('|').map((e) => e.trim()).toList();
          curves.add({
            'expr': p[0],
            'color': p.length > 1 ? p[1] : (curves.isEmpty ? '#FF6B6B' : '#58C4DD'),
            'label': p.length > 2 ? p[2] : p[0],
            'area': p.any((e) => e.toLowerCase() == 'area'),
          });
        }
      }
      final out = <TimelineItem>[
        TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.35, primitive: {'type': 'line', 'x1': 78, 'y1': 372, 'x2': 560, 'y2': 372, 'color': '#94A3B8', 'lineWidth': 2.0}),
        TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.35, primitive: {'type': 'line', 'x1': 78, 'y1': 372, 'x2': 78, 'y2': 108, 'color': '#94A3B8', 'lineWidth': 2.0}),
      ];
      for (int i = 0; i < curves.length; i++) {
        final cv = curves[i];
        final prim = <String, dynamic>{
          'type': 'curve', 'expr': cv['expr'], 'xMin': xMin, 'xMax': xMax, 'yMin': yMin, 'yMax': yMax,
          'plot': {'x': 78, 'y': 108, 'width': 482, 'height': 264},
          'color': cv['color'], 'lineWidth': 3.4, 'samples': 160,
        };
        if (cv['area'] == true) prim['area'] = {'rectangles': 16, 'baseline': math.max(0.0, yMin), 'color': cv['color']};
        out.add(TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: math.min(0.6, 0.12 + i * 0.18), endFrac: 0.95, easing: 'easeInOutCubic', primitive: prim));
        out.add(TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0.3, endFrac: 0.85, primitive: {'type': 'dot', 'x': 590, 'y': 196 + i * 38, 'radius': 6, 'color': cv['color'], 'fill': cv['color'], 'label': cv['label']}));
      }
      if (eq.isNotEmpty) {
        out.add(TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0.15, endFrac: 0.8, primitive: {'type': 'equation', 'x': 582, 'y': 138, 'fontSize': 17, 'box': true, 'boxColor': '#F4B942', 'parts': [{'text': eq, 'color': '#F4B942'}]}));
      }
      return out;
    }

    if (kind == 'memory') {
      final regions = <Map<String, dynamic>>[];
      for (final l in lines) {
        final t = l.trim();
        final col = t.indexOf(':');
        if (col > 0) {
          regions.add({
            'name': t.substring(0, col).trim(),
            'cells': t.substring(col + 1).split('|').map((s) => s.trim()).where((s) => s.isNotEmpty).toList(),
          });
        }
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.88, primitive: {'type': 'smart_memory', 'regions': regions})];
    }

    if (kind == 'array') {
      var values = <String>[];
      final pointers = <String, int>{};
      List<int>? hl;
      String caption = '';
      for (final l in lines) {
        final t = l.trim();
        final low = t.toLowerCase();
        if (low.startsWith('values:')) values = t.substring(7).split(',').map((e) => e.trim()).where((e) => e.isNotEmpty).toList();
        else if (low.startsWith('pointers:')) {
          for (final p in t.substring(9).split(',')) {
            final eq = p.indexOf('=');
            if (eq > 0) pointers[p.substring(0, eq).trim()] = int.tryParse(p.substring(eq + 1).trim()) ?? 0;
          }
        } else if (low.startsWith('highlight:')) {
          final p = t.substring(10).trim().split('..');
          hl = p.length == 2 ? [int.tryParse(p[0]) ?? 0, int.tryParse(p[1]) ?? 0] : [int.tryParse(p[0]) ?? 0, int.tryParse(p[0]) ?? 0];
        } else if (low.startsWith('caption:')) caption = t.substring(8).trim();
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.85, primitive: {'type': 'smart_array', 'values': values, 'pointers': pointers, 'highlight': hl, 'caption': caption})];
    }

    if (kind == 'tree') {
      var nodes = <String>[];
      var hl = <String>[];
      for (final l in lines) {
        final t = l.trim();
        final low = t.toLowerCase();
        if (low.startsWith('nodes:')) nodes = t.substring(6).split(',').map((e) => e.trim()).toList();
        else if (low.startsWith('highlight:')) hl = t.substring(10).split(',').map((e) => e.trim()).toList();
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.9, primitive: {'type': 'smart_tree', 'nodes': nodes, 'highlight': hl})];
    }

    if (kind == 'flow') {
      final steps = <String>[];
      for (final l in lines) {
        for (final s in l.split('->').map((e) => e.trim()).where((e) => e.isNotEmpty)) steps.add(s);
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.9, primitive: {'type': 'smart_flow', 'steps': steps})];
    }

    if (kind == 'compare') {
      String lt = 'Option A', rt = 'Option B';
      final li = <String>[], ri = <String>[];
      bool isLeft = true;
      for (final l in lines) {
        final t = l.trim();
        if (t.isEmpty) continue;
        if (RegExp(r'^LEFT\s*:', caseSensitive: false).hasMatch(t)) { isLeft = true; lt = t.substring(t.indexOf(':') + 1).trim(); }
        else if (RegExp(r'^RIGHT\s*:', caseSensitive: false).hasMatch(t)) { isLeft = false; rt = t.substring(t.indexOf(':') + 1).trim(); }
        else { (isLeft ? li : ri).add(t.replaceFirst(RegExp(r'^[-*]\s*'), '')); }
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.88, primitive: {'type': 'smart_compare', 'leftTitle': lt, 'rightTitle': rt, 'leftItems': li, 'rightItems': ri})];
    }

    if (kind == 'code') {
      final codeLines = <String>[];
      final hl = <int>[];
      for (final l in lines) {
        final t = l.trim();
        if (t.toLowerCase().startsWith('@highlight ')) {
          for (final n in t.substring(11).split(',')) {
            final v = int.tryParse(n.trim());
            if (v != null) hl.add(v);
          }
        } else {
          codeLines.add(l);
        }
      }
      return [TimelineItem(startSeg: segIdx, endSeg: segIdx, startFrac: 0, endFrac: 0.9, primitive: {'type': 'code_block', 'x': 48, 'y': 106, 'width': 864, 'height': 296, 'lang': arg, 'lines': codeLines, 'highlightLines': hl, 'color': '#58C4DD'})];
    }

    return const [];
  }
}

class _MutableScene {
  final String stamp;
  final String label;
  final String title;
  final String heading;
  final String sub;
  final int? quizIdx;
  final List<String> bullets = [];
  final List<SceneSegment> segments = [];
  final List<TimelineItem> timeline = [];

  _MutableScene({
    required this.stamp,
    required this.label,
    required this.title,
    required this.heading,
    required this.sub,
    this.quizIdx,
  });
}
