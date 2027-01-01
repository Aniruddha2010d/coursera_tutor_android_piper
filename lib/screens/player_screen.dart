import 'dart:async';
import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../engine/stage_painter.dart';
import '../state/tutor_controller.dart';
import '../theme/artefact_theme.dart';

class PlayerScreen extends StatefulWidget {
  final TutorController ctrl;
  const PlayerScreen({super.key, required this.ctrl});

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen> with SingleTickerProviderStateMixin {
  late TabController _tabCtrl;
  final TextEditingController _noteCtrl = TextEditingController();
  final TextEditingController _syllabusFilter = TextEditingController();
  bool _hudVisible = true;
  Timer? _hudTimer;
  bool _sketchMode = false;
  Color _sketchColor = const Color(0xFFF4B942);
  final List<SketchStroke> _annotations = [];
  Offset? _probeWorld;
  String? _rippleLabel;
  bool _rippleLeft = true;
  String _lastNoteKey = '';

  @override
  void initState() {
    super.initState();
    _tabCtrl = TabController(length: 5, vsync: this);
  }

  @override
  void dispose() {
    _hudTimer?.cancel();
    _tabCtrl.dispose();
    _noteCtrl.dispose();
    _syllabusFilter.dispose();
    super.dispose();
  }

  void _showHud({bool autoHide = true}) {
    setState(() => _hudVisible = true);
    _hudTimer?.cancel();
    if (autoHide && widget.ctrl.isPlaying && !_sketchMode) {
      _hudTimer = Timer(const Duration(milliseconds: 3200), () {
        if (mounted && widget.ctrl.isPlaying && !widget.ctrl.isScrubbing) {
          setState(() => _hudVisible = false);
        }
      });
    }
  }

  void _flashSeek(int deltaMs, bool left) {
    setState(() {
      _rippleLeft = left;
      _rippleLabel = '${deltaMs < 0 ? "↺ -" : "↻ +"}${(deltaMs.abs() / 1000).round()}s';
    });
    widget.ctrl.seekRelativeMs(deltaMs);
    Future<void>.delayed(const Duration(milliseconds: 450), () {
      if (mounted) setState(() => _rippleLabel = null);
    });
  }

  String _fmtMs(int ms) {
    final s = math.max(0, ms ~/ 1000);
    return '${s ~/ 60}:${(s % 60).toString().padLeft(2, '0')}';
  }

  void _syncNoteController() {
    final key = '${widget.ctrl.activeCourse?.packId}::${widget.ctrl.activeLesson?.id}';
    if (key != _lastNoteKey) {
      _lastNoteKey = key;
      _noteCtrl.text = widget.ctrl.currentLessonNote;
    }
  }

  @override
  Widget build(BuildContext context) {
    final ctrl = widget.ctrl;
    final lesson = ctrl.activeLesson;
    final scene = ctrl.activeScene;
    final tones = ArtefactTones.of(context);

    if (lesson == null || scene == null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Text('No Lesson Loaded', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800)),
              const SizedBox(height: 8),
              const Text('Open any course from your Study Desk to start.'),
              const SizedBox(height: 16),
              FilledButton(onPressed: () => ctrl.setPrimaryTab(0), child: const Text('Go to Study Desk')),
            ],
          ),
        ),
      );
    }

    _syncNoteController();

    return Focus(
      autofocus: true,
      onKeyEvent: (_, ev) {
        if (ev is! KeyDownEvent) return KeyEventResult.ignored;
        final k = ev.logicalKey;
        if (k == LogicalKeyboardKey.space || k == LogicalKeyboardKey.keyK) {
          ctrl.togglePlayPause();
          return KeyEventResult.handled;
        }
        if (k == LogicalKeyboardKey.keyJ) { _flashSeek(-10000, true); return KeyEventResult.handled; }
        if (k == LogicalKeyboardKey.keyL) { _flashSeek(10000, false); return KeyEventResult.handled; }
        if (k == LogicalKeyboardKey.keyA) { ctrl.cycleAbLoop(); return KeyEventResult.handled; }
        if (k == LogicalKeyboardKey.keyC) { ctrl.updateSettings((s) => s.captionsEnabled = !s.captionsEnabled); return KeyEventResult.handled; }
        return KeyEventResult.ignored;
      },
      child: LayoutBuilder(
        builder: (context, cons) {
          final isWide = cons.maxWidth >= 900 && !ctrl.isFullscreen;
          final stagePane = Column(
            children: [
              _buildStagePlayer(context, tones),
              if (!ctrl.isFullscreen) _buildSceneStrip(tones),
            ],
          );
          final workspacePane = _buildWorkspaceCard(context, tones);

          if (ctrl.isFullscreen) return stagePane;
          if (isWide) {
            return Padding(
              padding: const EdgeInsets.all(14),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(flex: 6, child: stagePane),
                  const SizedBox(width: 14),
                  Expanded(flex: 4, child: workspacePane),
                ],
              ),
            );
          }
          return ListView(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 24),
            children: [
              stagePane,
              const SizedBox(height: 10),
              SizedBox(height: math.max(420, cons.maxHeight * 0.54), child: workspacePane),
            ],
          );
        },
      ),
    );
  }

  Widget _buildStagePlayer(BuildContext context, ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final palette = StagePalette.of(ctrl.settings.stageTheme);
    final frac = (ctrl.scenePosMs / math.max(1, ctrl.sceneDurMs)).clamp(0.0, 1.0);

    return ClipRRect(
      borderRadius: BorderRadius.circular(ctrl.isFullscreen ? 0 : 14),
      child: AspectRatio(
        aspectRatio: ctrl.isFullscreen ? MediaQuery.of(context).size.aspectRatio : (960 / 460),
        child: Container(
          color: palette.bgTop,
          child: Stack(
            fit: StackFit.expand,
            children: [
              // Native GPU Impeller/Skia Canvas + Gesture Layer
              LayoutBuilder(
                builder: (context, box) {
                  Offset toWorld(Offset local) {
                    final sc = math.min(box.maxWidth / StagePainter.worldW, box.maxHeight / StagePainter.worldH);
                    final ox = (box.maxWidth - StagePainter.worldW * sc) * 0.5;
                    final oy = (box.maxHeight - StagePainter.worldH * sc) * 0.5;
                    return Offset((local.dx - ox) / sc, (local.dy - oy) / sc);
                  }

                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () {
                      if (_sketchMode) return;
                      if (_hudVisible && ctrl.isPlaying) {
                        setState(() => _hudVisible = false);
                      } else {
                        _showHud();
                      }
                    },
                    onDoubleTapDown: (d) {
                      if (_sketchMode) return;
                      final relX = d.localPosition.dx / math.max(1, box.maxWidth);
                      if (relX < 0.36) _flashSeek(-10000, true);
                      else if (relX > 0.64) _flashSeek(10000, false);
                      else ctrl.togglePlayPause();
                    },
                    onPanStart: (d) {
                      final w = toWorld(d.localPosition);
                      if (_sketchMode) {
                        setState(() => _annotations.add(SketchStroke(_sketchColor, [w])));
                      } else {
                        setState(() => _probeWorld = w);
                      }
                    },
                    onPanUpdate: (d) {
                      final w = toWorld(d.localPosition);
                      if (_sketchMode && _annotations.isNotEmpty) {
                        setState(() => _annotations.last.points.add(w));
                      } else if (_probeWorld != null) {
                        setState(() => _probeWorld = w);
                      }
                    },
                    onPanEnd: (_) {
                      if (!_sketchMode && _probeWorld != null) {
                        Future<void>.delayed(const Duration(seconds: 2), () {
                          if (mounted) setState(() => _probeWorld = null);
                        });
                      }
                    },
                    child: CustomPaint(
                      painter: StagePainter(
                        scene: ctrl.activeScene,
                        lesson: ctrl.activeLesson,
                        palette: palette,
                        sliders: ctrl.activeSliders,
                        segmentIndex: ctrl.segmentIndex,
                        segmentFraction: ctrl.segmentFraction,
                        captionsEnabled: ctrl.settings.captionsEnabled,
                        activeClause: ctrl.activeClause,
                        activeWordIndex: ctrl.activeClauseWordIdx,
                        probeWorld: _probeWorld,
                        annotations: _annotations,
                      ),
                    ),
                  );
                },
              ),

              if (_rippleLabel != null)
                Align(
                  alignment: _rippleLeft ? Alignment.centerLeft : Alignment.centerRight,
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 28),
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
                      decoration: BoxDecoration(color: const Color(0xEE111827), borderRadius: BorderRadius.circular(999)),
                      child: Text(_rippleLabel!, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w800)),
                    ),
                  ),
                ),

              // 3-ZONE YOUTUBE MATTE HUD (ZERO BLUR!)
              if (_hudVisible && !_sketchMode)
                Column(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    // Zone 1: Top bar
                    Container(
                      color: const Color(0xE00B1120),
                      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                      child: Row(
                        children: [
                          Expanded(
                            child: Text(
                              '${ctrl.activeLesson!.id} · ${ctrl.activeScene!.heading}',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 13),
                            ),
                          ),
                          _HudBtn(label: 'CC', active: ctrl.settings.captionsEnabled, onTap: () => ctrl.updateSettings((s) => s.captionsEnabled = !s.captionsEnabled)),
                          _HudBtn(label: ctrl.abLoopA >= 0 ? (ctrl.abLoopB >= 0 ? 'A-B✓' : 'A-…') : 'A-B', active: ctrl.abLoopA >= 0, onTap: ctrl.cycleAbLoop),
                          _HudBtn(label: ctrl.sleepMinutesActive > 0 ? '${ctrl.sleepMinutesActive}m' : '⏱', active: ctrl.sleepMinutesActive > 0, onTap: () => _pickSleep(context)),
                          _HudBtn(label: '✎', active: _sketchMode, onTap: () { ctrl.pause(); setState(() => _sketchMode = true); }),
                          _HudBtn(label: '⧉', onTap: ctrl.voice.enterPictureInPicture),
                          _HudBtn(
                            label: ctrl.isFullscreen ? '⤢' : '⛶',
                            active: ctrl.isFullscreen,
                            onTap: () {
                              ctrl.isFullscreen = !ctrl.isFullscreen;
                              ctrl.voice.setFullscreen(ctrl.isFullscreen);
                              setState(() {});
                            },
                          ),
                        ],
                      ),
                    ),

                    // Zone 2: Center transport circles
                    Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        _CircleCtrl(label: '⏮', size: 38, onTap: () => ctrl.prevScene()),
                        const SizedBox(width: 12),
                        _CircleCtrl(label: '-10s', size: 46, onTap: () => _flashSeek(-10000, true)),
                        const SizedBox(width: 14),
                        _CircleCtrl(
                          label: ctrl.isBuffering ? '⏳' : (ctrl.isPlaying ? '❚❚' : '▶'),
                          size: 56,
                          primary: true,
                          onTap: () { ctrl.togglePlayPause(); _showHud(); },
                        ),
                        const SizedBox(width: 14),
                        _CircleCtrl(label: '+10s', size: 46, onTap: () => _flashSeek(10000, false)),
                        const SizedBox(width: 12),
                        _CircleCtrl(label: '⏭', size: 38, onTap: () => ctrl.nextScene()),
                      ],
                    ),

                    // Zone 3: Bottom GPU scrub bar + speed chip
                    Container(
                      color: const Color(0xE00B1120),
                      padding: const EdgeInsets.fromLTRB(12, 2, 12, 6),
                      child: Column(
                        children: [
                          SliderTheme(
                            data: SliderTheme.of(context).copyWith(
                              trackHeight: 4,
                              thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 6),
                              overlayShape: const RoundSliderOverlayShape(overlayRadius: 12),
                              activeTrackColor: const Color(0xFF38BDF8),
                              inactiveTrackColor: Colors.white24,
                              thumbColor: Colors.white,
                            ),
                            child: Slider(
                              value: frac,
                              onChangeStart: (v) { _hudTimer?.cancel(); ctrl.scrubPreview(v); },
                              onChanged: ctrl.scrubPreview,
                              onChangeEnd: (v) { ctrl.scrubCommit(v); _showHud(); },
                            ),
                          ),
                          Row(
                            children: [
                              Text('${_fmtMs(ctrl.scenePosMs)} / ${_fmtMs(ctrl.sceneDurMs)}', style: const TextStyle(color: Colors.white, fontFamily: 'monospace', fontSize: 12)),
                              const SizedBox(width: 10),
                              Text(ctrl.hwSynced ? 'HW Sync ${ctrl.audioLatencyMs}ms' : '', style: const TextStyle(color: Color(0xFF94A3B8), fontSize: 11)),
                              const Spacer(),
                              InkWell(
                                onTap: () => _pickSpeed(context),
                                child: Container(
                                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                                  decoration: BoxDecoration(color: const Color(0xFF1E293B), borderRadius: BorderRadius.circular(999)),
                                  child: Text('${ctrl.settings.speed}×', style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 12)),
                                ),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  ],
                ),

              // Pause-and-Sketch Toolbar
              if (_sketchMode)
                Positioned(
                  left: 10,
                  right: 10,
                  bottom: 10,
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                    decoration: BoxDecoration(color: const Color(0xEE111827), borderRadius: BorderRadius.circular(10)),
                    child: Row(
                      children: [
                        for (final c in const [Color(0xFFF4B942), Color(0xFF58C4DD), Color(0xFF7EE081), Color(0xFFFF6B6B), Colors.white])
                          GestureDetector(
                            onTap: () => setState(() => _sketchColor = c),
                            child: Container(
                              width: 22,
                              height: 22,
                              margin: const EdgeInsets.only(right: 8),
                              decoration: BoxDecoration(
                                color: c,
                                shape: BoxShape.circle,
                                border: Border.all(color: _sketchColor == c ? Colors.white : Colors.transparent, width: 2),
                              ),
                            ),
                          ),
                        const Spacer(),
                        TextButton(onPressed: () { if (_annotations.isNotEmpty) setState(() => _annotations.removeLast()); }, child: const Text('Undo', style: TextStyle(color: Colors.white))),
                        TextButton(onPressed: () => setState(() => _annotations.clear()), child: const Text('Clear', style: TextStyle(color: Colors.white))),
                        FilledButton(onPressed: () => setState(() => _sketchMode = false), child: const Text('Done')),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildSceneStrip(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final scenes = ctrl.activeLesson!.scenes;
    final doneMap = (ctrl.courseProgress['completedScenes'] as Map?) ?? {};
    return SizedBox(
      height: 44,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.only(top: 8),
        itemCount: scenes.length,
        separatorBuilder: (_, __) => const SizedBox(width: 8),
        itemBuilder: (context, i) {
          final isAct = i == ctrl.activeSceneIdx;
          final isDone = doneMap['${ctrl.activeLesson!.id}:$i'] == true;
          return ChoiceChip(
            selected: isAct,
            label: Text('${isDone ? "✓ " : "${i + 1}. "}${scenes[i].label}'),
            onSelected: (_) => ctrl.loadSceneByIndex(i, autoPlay: ctrl.isPlaying),
          );
        },
      ),
    );
  }

  Widget _buildWorkspaceCard(BuildContext context, ArtefactTones tones) {
    return Container(
      decoration: BoxDecoration(
        color: tones.surface,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: tones.border),
      ),
      child: Column(
        children: [
          TabBar(
            controller: _tabCtrl,
            isScrollable: true,
            tabAlignment: TabAlignment.start,
            tabs: const [
              Tab(text: 'Transcript'),
              Tab(text: 'Lab'),
              Tab(text: 'Quiz'),
              Tab(text: 'Notes'),
              Tab(text: 'Syllabus'),
            ],
          ),
          Expanded(
            child: TabBarView(
              controller: _tabCtrl,
              children: [
                _buildTranscriptTab(tones),
                _buildLabTab(tones),
                _buildQuizTab(tones),
                _buildNotesTab(tones),
                _buildSyllabusTab(tones),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildTranscriptTab(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final lesson = ctrl.activeLesson!;
    final segs = ctrl.activeScene!.segments;
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        if (lesson.formula.isNotEmpty)
          Container(
            padding: const EdgeInsets.all(11),
            margin: const EdgeInsets.only(bottom: 8),
            decoration: BoxDecoration(color: tones.butterBg, borderRadius: BorderRadius.circular(10), border: Border.all(color: tones.butterBorder)),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('KEY FORMULA / INVARIANT', style: TextStyle(fontSize: 10.5, fontWeight: FontWeight.w800, color: tones.butterInk)),
                const SizedBox(height: 3),
                Text(lesson.formula, style: TextStyle(fontFamily: 'monospace', fontSize: 12.5, fontWeight: FontWeight.w600, color: tones.butterInk)),
              ],
            ),
          ),
        if (lesson.trap.isNotEmpty)
          Container(
            padding: const EdgeInsets.all(11),
            margin: const EdgeInsets.only(bottom: 12),
            decoration: BoxDecoration(color: tones.blushBg, borderRadius: BorderRadius.circular(10), border: Border.all(color: tones.blushBorder)),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('COMMON EXAM / CODE TRAP', style: TextStyle(fontSize: 10.5, fontWeight: FontWeight.w800, color: tones.blushInk)),
                const SizedBox(height: 3),
                Text(lesson.trap, style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: tones.blushInk)),
              ],
            ),
          ),
        for (int i = 0; i < segs.length; i++)
          InkWell(
            borderRadius: BorderRadius.circular(10),
            onTap: () => ctrl.seekToSegment(i, autoPlay: true),
            child: Container(
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.all(11),
              decoration: BoxDecoration(
                color: i == ctrl.segmentIndex ? tones.skyBg : tones.surfaceAlt,
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: i == ctrl.segmentIndex ? Theme.of(context).colorScheme.primary : tones.border),
              ),
              child: _buildKaraokeRichText(segs[i].text, isActiveSeg: i == ctrl.segmentIndex),
            ),
          ),
      ],
    );
  }

  Widget _buildKaraokeRichText(String raw, {required bool isActiveSeg}) {
    final clean = raw.replaceAll(RegExp(r'\[pause\s*=\s*\d{2,4}\]', caseSensitive: false), ' · ').trim();
    final words = clean.split(RegExp(r'\s+')).where((w) => w.isNotEmpty).toList();
    final activeWord = widget.ctrl.activeSegmentWordIdx;
    return Text.rich(
      TextSpan(
        children: [
          for (int w = 0; w < words.length; w++)
            TextSpan(
              text: w < words.length - 1 ? '${words[w]} ' : words[w],
              style: TextStyle(
                fontSize: 13.5,
                height: 1.48,
                fontWeight: (isActiveSeg && w == activeWord) ? FontWeight.w700 : FontWeight.w400,
                backgroundColor: (isActiveSeg && w == activeWord) ? Theme.of(context).colorScheme.primary.withOpacity(0.22) : null,
              ),
            ),
        ],
      ),
    );
  }

  Widget _buildLabTab(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final sliders = ctrl.activeLesson!.labSliders;
    if (sliders.isEmpty) return const Center(child: Text('No interactive sliders in this lesson.'));
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        Row(
          children: [
            Expanded(child: Text(ctrl.activeLesson!.labTitle, style: const TextStyle(fontWeight: FontWeight.w700))),
            OutlinedButton(onPressed: ctrl.resetSliders, child: const Text('Reset')),
          ],
        ),
        const SizedBox(height: 8),
        for (final sl in sliders)
          Container(
            margin: const EdgeInsets.only(bottom: 10),
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(color: tones.surfaceAlt, borderRadius: BorderRadius.circular(10), border: Border.all(color: tones.border)),
            child: Column(
              children: [
                Row(
                  children: [
                    Text(sl.label, style: const TextStyle(fontWeight: FontWeight.w600)),
                    const Spacer(),
                    Text('${(ctrl.activeSliders[sl.key] ?? sl.defaultValue).toStringAsFixed(1)} ${sl.unit}', style: const TextStyle(fontFamily: 'monospace', fontWeight: FontWeight.w700)),
                  ],
                ),
                Slider(
                  min: sl.min,
                  max: sl.max,
                  value: (ctrl.activeSliders[sl.key] ?? sl.defaultValue).clamp(sl.min, sl.max),
                  onChanged: (v) => ctrl.updateSlider(sl.key, v),
                ),
              ],
            ),
          ),
      ],
    );
  }

  Widget _buildQuizTab(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final qs = ctrl.activeLesson!.quizzes;
    if (qs.isEmpty) return const Center(child: Text('No quiz questions in this lesson.'));
    return ListView.separated(
      padding: const EdgeInsets.all(14),
      itemCount: qs.length,
      separatorBuilder: (_, __) => const SizedBox(height: 12),
      itemBuilder: (context, qi) {
        final q = qs[qi];
        final key = '${ctrl.activeLesson!.id}::$qi';
        final chosen = ctrl.quizAnswers[key];
        final answered = chosen != null;
        return Container(
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(color: tones.surfaceAlt, borderRadius: BorderRadius.circular(12), border: Border.all(color: tones.border)),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('Q${qi + 1}. ${q.q}', style: const TextStyle(fontWeight: FontWeight.w700)),
              const SizedBox(height: 8),
              for (int oi = 0; oi < q.opts.length; oi++)
                Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: SizedBox(
                    width: double.infinity,
                    child: OutlinedButton(
                      style: OutlinedButton.styleFrom(
                        alignment: Alignment.centerLeft,
                        backgroundColor: answered ? (oi == q.ans ? tones.sageBg : (oi == chosen ? tones.blushBg : tones.surface)) : tones.surface,
                      ),
                      onPressed: answered ? null : () => ctrl.answerQuiz(qi, oi),
                      child: Text('${String.fromCharCode(65 + oi)}. ${q.opts[oi]}'),
                    ),
                  ),
                ),
              if (answered) ...[
                const SizedBox(height: 6),
                Text(q.exp, style: const TextStyle(fontSize: 12.5)),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  children: [
                    for (final entry in const [('Again', 1), ('Hard', 3), ('Good', 4), ('Easy', 5)])
                      ActionChip(
                        label: Text(entry.$1),
                        onPressed: () {
                          final days = ctrl.reviewSm2(key, ctrl.activeCourse?.packId ?? '', ctrl.activeLesson!.id, entry.$2, preview: q.q);
                          ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('SM-2 scheduled +${days}d')));
                        },
                      ),
                  ],
                ),
              ],
            ],
          ),
        );
      },
    );
  }

  Widget _buildNotesTab(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final bms = ctrl.bookmarks.where((b) => b.packId == ctrl.activeCourse?.packId).toList();
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        Row(
          children: [
            const Text('Bookmarks', style: TextStyle(fontWeight: FontWeight.w700)),
            const Spacer(),
            FilledButton.tonal(onPressed: ctrl.addCurrentBookmark, child: const Text('+ Pin Moment')),
          ],
        ),
        const SizedBox(height: 8),
        for (final b in bms)
          ListTile(
            dense: true,
            tileColor: tones.paperBg,
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10), side: BorderSide(color: tones.paperBorder)),
            title: Text('${b.lessonId} · S${b.sceneIdx + 1}', style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 12.5)),
            subtitle: Text(b.label, maxLines: 2, overflow: TextOverflow.ellipsis),
            onTap: () {
              ctrl.loadLessonByIndex(b.lessonIdx, b.sceneIdx);
              ctrl.seekToSegment(b.segmentIndex, autoPlay: true);
            },
            trailing: IconButton(icon: const Icon(Icons.close, size: 17), onPressed: () => ctrl.removeBookmark(b.id)),
          ),
        const SizedBox(height: 14),
        const Text('Lesson Scratchpad (Auto-saved Offline)', style: TextStyle(fontWeight: FontWeight.w700)),
        const SizedBox(height: 8),
        TextField(
          controller: _noteCtrl,
          maxLines: 6,
          onChanged: ctrl.setLessonNote,
          decoration: InputDecoration(filled: true, fillColor: tones.paperBg, border: const OutlineInputBorder(), hintText: 'Write derivations or code notes…'),
        ),
      ],
    );
  }

  Widget _buildSyllabusTab(ArtefactTones tones) {
    final ctrl = widget.ctrl;
    final lessons = ctrl.activeManifest?.lessons ?? const [];
    final q = _syllabusFilter.text.trim().toLowerCase();
    final filtered = [
      for (int i = 0; i < lessons.length; i++)
        if (q.isEmpty || '${lessons[i].id} ${lessons[i].title} ${lessons[i].hourTitle}'.toLowerCase().contains(q)) (i, lessons[i])
    ];
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.all(10),
          child: TextField(
            controller: _syllabusFilter,
            onChanged: (_) => setState(() {}),
            decoration: const InputDecoration(prefixIcon: Icon(Icons.search), hintText: 'Filter lessons…', isDense: true, border: OutlineInputBorder()),
          ),
        ),
        Expanded(
          child: ListView.builder(
            itemCount: filtered.length,
            itemBuilder: (context, idx) {
              final (realIdx, l) = filtered[idx];
              final active = realIdx == ctrl.activeLessonIdx;
              return ListTile(
                selected: active,
                leading: CircleAvatar(radius: 14, child: Text(l.id, style: const TextStyle(fontSize: 10))),
                title: Text(l.title, style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 13.5)),
                subtitle: Text('Hour ${l.hour} · ${l.duration}', style: const TextStyle(fontSize: 11.5)),
                onTap: () {
                  ctrl.loadLessonByIndex(realIdx, 0);
                  _tabCtrl.animateTo(0);
                },
              );
            },
          ),
        ),
      ],
    );
  }

  void _pickSpeed(BuildContext context) {
    showModalBottomSheet<void>(
      context: context,
      builder: (ctx) => Padding(
        padding: const EdgeInsets.all(16),
        child: Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            for (final sp in const [0.75, 0.9, 1.0, 1.15, 1.25, 1.5, 1.75, 2.0])
              ChoiceChip(
                selected: (sp - widget.ctrl.settings.speed).abs() < 0.02,
                label: Text('${sp}×'),
                onSelected: (_) { widget.ctrl.setSpeed(sp); Navigator.pop(ctx); },
              ),
          ],
        ),
      ),
    );
  }

  void _pickSleep(BuildContext context) {
    showModalBottomSheet<void>(
      context: context,
      builder: (ctx) => Padding(
        padding: const EdgeInsets.all(16),
        child: Wrap(
          spacing: 8,
          children: [
            for (final m in const [0, 15, 30, 45])
              ChoiceChip(
                selected: widget.ctrl.sleepMinutesActive == m,
                label: Text(m == 0 ? 'Off' : '$m min'),
                onSelected: (_) { widget.ctrl.setSleepTimer(m); Navigator.pop(ctx); },
              ),
          ],
        ),
      ),
    );
  }
}

class _HudBtn extends StatelessWidget {
  final String label;
  final bool active;
  final VoidCallback onTap;
  const _HudBtn({required this.label, this.active = false, required this.onTap});

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(6),
      child: Container(
        margin: const EdgeInsets.only(left: 4),
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
        decoration: BoxDecoration(
          color: active ? Theme.of(context).colorScheme.primary : Colors.transparent,
          borderRadius: BorderRadius.circular(6),
        ),
        child: Text(label, style: const TextStyle(color: Colors.white, fontSize: 12, fontWeight: FontWeight.w700)),
      ),
    );
  }
}

class _CircleCtrl extends StatelessWidget {
  final String label;
  final double size;
  final bool primary;
  final VoidCallback onTap;
  const _CircleCtrl({required this.label, required this.size, this.primary = false, required this.onTap});

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      customBorder: const CircleBorder(),
      child: Container(
        width: size,
        height: size,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          color: primary ? Theme.of(context).colorScheme.primary : const Color(0xD80B1120),
          border: Border.all(color: Colors.white24),
        ),
        child: Text(label, style: TextStyle(color: Colors.white, fontWeight: FontWeight.w800, fontSize: primary ? 20 : 12)),
      ),
    );
  }
}
