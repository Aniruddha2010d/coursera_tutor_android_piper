import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math' as math;
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import '../bridge/rust_ffi.dart';
import '../bridge/voice_channel.dart';
import '../engine/tmd_compiler.dart';
import '../models/course_models.dart';

class TutorController extends ChangeNotifier {
  final RustCoreFfi rust = RustCoreFfi.instance;
  final VoiceChannel voice = VoiceChannel();

  late Directory _dataRoot;
  late Directory _coursesDir;
  late Directory _stateDir;
  bool _initialized = false;

  int primaryTabIndex = 0; // 0: Desk, 1: Player, 2: Review, 3: Settings
  UserSettings settings = UserSettings();
  List<CourseMeta> catalog = [];
  List<VoiceModelInfo> models = [];
  TtsSnapshot ttsSnapshot = const TtsSnapshot();
  Map<String, dynamic> diagnostics = {};

  // Active course & 2-lesson LRU cache
  CourseMeta? activeCourse;
  CourseManifest? activeManifest;
  LessonData? activeLesson;
  int activeLessonIdx = 0;
  int activeSceneIdx = 0;
  final Map<String, LessonData> _lessonLru = {};

  // Player FSM
  PlayerFsmState playerState = PlayerFsmState.idle;
  int sessionId = 0;
  int segmentIndex = 0;
  double segmentFraction = 1.0;
  int scenePosMs = 0;
  int sceneDurMs = 1000;
  List<int> segDurationsMs = const [];
  String activeClause = '';
  int activeClauseWordIdx = -1;
  int activeSegmentWordIdx = -1;
  int audioLatencyMs = 0;
  bool hwSynced = false;

  // Seek-lock & pending seek target (fixes ended -> seek -> play jump)
  bool isScrubbing = false;
  int _pendingSeekUntilMs = 0;
  int? _pendingSeekSeg;
  int? _pendingSeekOffsetMs;

  // A-B Repeat Loop, Sleep Timer & Fullscreen
  int abLoopA = -1;
  int abLoopB = -1;
  Timer? _sleepTimer;
  int sleepMinutesActive = 0;
  bool isFullscreen = false;

  // Interactive Lab Sliders & Quiz answers
  Map<String, double> activeSliders = {};
  final Map<String, int> quizAnswers = {};

  // Progress, SM-2+ & Notes
  Map<String, dynamic> courseProgress = {'completedLessons': {}, 'completedScenes': {}, 'lastLessonId': '', 'lastSceneIdx': 0};
  Map<String, Sm2Card> sm2Cards = {};
  int sm2StreakDays = 0;
  int sm2LastDay = 0;
  Map<String, String> lessonNotes = {};
  List<BookmarkItem> bookmarks = [];

  // Import / bundled voice banner
  String? bannerMessage;
  int bannerPercent = 0;
  String? toastMessage;

  StreamSubscription<VoiceEvent>? _voiceSub;

  SceneData? get activeScene =>
      (activeLesson != null && activeSceneIdx < activeLesson!.scenes.length) ? activeLesson!.scenes[activeSceneIdx] : null;

  bool get isPlaying => playerState == PlayerFsmState.playing;
  bool get isBuffering => playerState == PlayerFsmState.buffering || playerState == PlayerFsmState.loading;

  Future<void> init() async {
    if (_initialized) return;
    _initialized = true;

    final appDir = await getApplicationSupportDirectory();
    _dataRoot = appDir;
    _coursesDir = Directory('${appDir.path}/courses_v8')..createSync(recursive: true);
    _stateDir = Directory('${appDir.path}/state_v8')..createSync(recursive: true);

    _loadPersistedState();
    voice.init();
    _voiceSub = voice.events.listen(_onVoiceEvent);

    await refreshNativeTelemetry();
    if (settings.lastPackId.isNotEmpty && catalog.any((c) => c.packId == settings.lastPackId)) {
      await openCourse(settings.lastPackId, focusPlayer: false);
    }
    notifyListeners();
  }

  @override
  void dispose() {
    _voiceSub?.cancel();
    _sleepTimer?.cancel();
    voice.dispose();
    super.dispose();
  }

  void setPrimaryTab(int idx) {
    primaryTabIndex = idx.clamp(0, 3);
    if (primaryTabIndex == 3) {
      refreshNativeTelemetry();
    }
    notifyListeners();
  }

  Future<void> refreshNativeTelemetry() async {
    ttsSnapshot = await voice.getSnapshot();
    models = await voice.listModels();
    final nativeDiag = await voice.getDiagnostics();
    diagnostics = {
      ...nativeDiag,
      'rustCore': rust.coreInfo(),
    };
    notifyListeners();
  }

  // ---- Course Import & Lazy Loading ----

  Future<String?> importCourseFile(String sourcePath) async {
    final src = File(sourcePath);
    if (!src.existsSync()) return 'File not found';
    bannerMessage = 'Indexing ${src.uri.pathSegments.last}…';
    bannerPercent = 30;
    notifyListeners();

    try {
      final rawName = src.uri.pathSegments.last.replaceAll(RegExp(r'[^A-Za-z0-9._-]'), '_');
      final dst = File('${_coursesDir.path}/$rawName');
      if (src.path != dst.path) await src.copy(dst.path);
      final isZip = rawName.toLowerCase().endsWith('.zip');

      CourseMeta meta;
      if (isZip) {
        final rep = rust.validateZipPack(dst.path);
        if (rep == null) {
          dst.deleteSync();
          bannerMessage = null;
          notifyListeners();
          return 'Invalid .tutorpack.zip archive';
        }
        meta = CourseMeta(
          packId: (rep['course_id'] ?? rawName).toString(),
          format: 'tutorpack_v2',
          title: (rep['title'] ?? rawName).toString(),
          subtitle: (rep['subtitle'] ?? '').toString(),
          author: (rep['author'] ?? '').toString(),
          subject: (rep['subject'] ?? 'cs').toString(),
          totalHours: (rep['total_hours'] is num) ? (rep['total_hours'] as num).toDouble() : 0.0,
          lessonCount: (rep['lesson_count'] is num) ? (rep['lesson_count'] as num).toInt() : 0,
          defaultTheme: (rep['default_stage_theme'] ?? '3b1b_slate').toString(),
          storagePath: dst.path,
          sizeBytes: dst.lengthSync(),
          importedAtMs: DateTime.now().millisecondsSinceEpoch,
        );
      } else {
        final toc = rust.indexTmdFile(dst.path);
        if (toc == null) {
          dst.deleteSync();
          bannerMessage = null;
          notifyListeners();
          return 'Invalid .tmd course file';
        }
        final pid = (toc['course_id'] ?? 'tmd_course').toString();
        _writeStateJson('toc_$pid.json', jsonEncode(toc));
        meta = CourseMeta(
          packId: pid,
          format: 'tmd',
          title: (toc['title'] ?? pid).toString(),
          subtitle: (toc['subtitle'] ?? '').toString(),
          author: (toc['author'] ?? 'Offline Tutor').toString(),
          subject: (toc['subject'] ?? 'cs').toString(),
          totalHours: (toc['total_hours'] is num) ? (toc['total_hours'] as num).toDouble() : 1.0,
          lessonCount: (toc['lessons'] as List?)?.length ?? 0,
          defaultTheme: (toc['default_stage_theme'] ?? '3b1b_slate').toString(),
          storagePath: dst.path,
          sizeBytes: dst.lengthSync(),
          importedAtMs: DateTime.now().millisecondsSinceEpoch,
        );
      }

      catalog.removeWhere((c) => c.packId == meta.packId);
      catalog.insert(0, meta);
      _persistCatalog();
      bannerMessage = null;
      notifyListeners();
      await openCourse(meta.packId, focusPlayer: true);
      return null;
    } catch (e) {
      bannerMessage = null;
      notifyListeners();
      return e.toString();
    }
  }

  Future<String?> importPastedTmd(String fileName, String content) async {
    final safe = fileName.replaceAll(RegExp(r'[^A-Za-z0-9._-]'), '_');
    final name = safe.endsWith('.tmd') || safe.endsWith('.md') ? safe : '$safe.tmd';
    final f = File('${_coursesDir.path}/$name');
    await f.writeAsString(content);
    return importCourseFile(f.path);
  }

  void toggleStar(String packId) {
    final i = catalog.indexWhere((c) => c.packId == packId);
    if (i < 0) return;
    catalog[i] = catalog[i].copyWith(starred: !catalog[i].starred);
    catalog.sort((a, b) {
      if (a.starred != b.starred) return a.starred ? -1 : 1;
      return b.importedAtMs.compareTo(a.importedAtMs);
    });
    _persistCatalog();
    notifyListeners();
  }

  void deleteCourse(String packId) {
    final idx = catalog.indexWhere((c) => c.packId == packId);
    if (idx < 0) return;
    final c = catalog.removeAt(idx);
    rust.closeArchive(c.storagePath);
    try { File(c.storagePath).deleteSync(); } catch (_) {}
    if (activeCourse?.packId == packId) {
      stop();
      activeCourse = null;
      activeManifest = null;
      activeLesson = null;
    }
    _persistCatalog();
    notifyListeners();
  }

  Future<void> openCourse(String packId, {bool focusPlayer = true}) async {
    final meta = catalog.where((c) => c.packId == packId).firstOrNull;
    if (meta == null) return;

    await stop();
    String? manifestRaw;
    if (meta.format == 'tmd') {
      manifestRaw = _readStateJson('toc_${meta.packId}.json');
    } else {
      manifestRaw = rust.readPackText(meta.storagePath, 'manifest.json');
    }
    if (manifestRaw == null || manifestRaw.trim().isEmpty) return;

    final manifest = CourseManifest.fromJson(jsonDecode(manifestRaw) as Map<String, dynamic>);
    if (manifest.lessons.isEmpty) return;

    activeCourse = meta;
    activeManifest = manifest;
    settings.lastPackId = packId;
    _persistSettings();

    final rawProg = _readStateJson('progress_$packId.json');
    courseProgress = rawProg != null
        ? (jsonDecode(rawProg) as Map<String, dynamic>)
        : {'completedLessons': <String, dynamic>{}, 'completedScenes': <String, dynamic>{}, 'lastLessonId': '', 'lastSceneIdx': 0};

    int startLesson = 0;
    int startScene = 0;
    final lastLid = (courseProgress['lastLessonId'] ?? '').toString();
    if (lastLid.isNotEmpty) {
      final found = manifest.lessons.indexWhere((l) => l.id == lastLid);
      if (found >= 0) {
        startLesson = found;
        startScene = (courseProgress['lastSceneIdx'] is num) ? (courseProgress['lastSceneIdx'] as num).toInt() : 0;
      }
    }

    loadLessonByIndex(startLesson, startScene);
    if (focusPlayer) primaryTabIndex = 1;
    notifyListeners();
  }

  void loadLessonByIndex(int lessonIdx, int sceneIdx, {bool autoPlay = false}) {
    final manifest = activeManifest;
    final course = activeCourse;
    if (manifest == null || course == null || manifest.lessons.isEmpty) return;
    final idx = lessonIdx.clamp(0, manifest.lessons.length - 1);
    final ref = manifest.lessons[idx];

    stop();
    clearAbLoop();

    final cacheKey = '${course.packId}::${ref.id}';
    LessonData? lesson = _lessonLru.remove(cacheKey);
    if (lesson == null) {
      if (course.format == 'tmd') {
        final md = rust.readTmdSlice(course.storagePath, ref.byteOffset, ref.byteLength);
        lesson = TmdCompiler.compileLessonSlice(markdown: md, ref: ref);
      } else {
        final raw = rust.readLessonJson(course.storagePath, ref.id);
        if (raw != null && raw.trim().startsWith('{')) {
          lesson = LessonData.fromJson(jsonDecode(raw) as Map<String, dynamic>);
        }
      }
    }
    if (lesson == null || lesson.scenes.isEmpty) return;

    while (_lessonLru.length >= 2) {
      _lessonLru.remove(_lessonLru.keys.first);
    }
    _lessonLru[cacheKey] = lesson;

    activeLessonIdx = idx;
    activeLesson = lesson;
    courseProgress['lastLessonId'] = lesson.id;
    activeSliders = {for (final sl in lesson.labSliders) sl.key: sl.defaultValue};

    loadSceneByIndex(sceneIdx.clamp(0, lesson.scenes.length - 1), autoPlay: autoPlay);
  }

  void loadSceneByIndex(int sIdx, {bool autoPlay = false}) {
    final lesson = activeLesson;
    if (lesson == null || lesson.scenes.isEmpty) return;
    final clamped = sIdx.clamp(0, lesson.scenes.length - 1);
    final sc = lesson.scenes[clamped];

    stop();
    clearAbLoop();
    activeSceneIdx = clamped;
    courseProgress['lastSceneIdx'] = clamped;
    _saveCourseProgress();

    _recomputeSceneDurations(sc);
    playerState = PlayerFsmState.ready;
    segmentIndex = 0;
    segmentFraction = autoPlay ? 0.0 : 1.0;
    scenePosMs = 0;
    activeClause = '';
    activeClauseWordIdx = -1;
    activeSegmentWordIdx = -1;
    _pendingSeekSeg = null;
    _pendingSeekOffsetMs = null;

    voice.setNowPlayingMetadata(activeCourse?.title ?? 'Coursera Tutor', '${lesson.id} · ${lesson.title}', sc.heading);
    notifyListeners();
    if (autoPlay) playFrom(0, 0);
  }

  void _recomputeSceneDurations(SceneData sc) {
    final sp = settings.speed.clamp(0.5, 2.25);
    final durs = <int>[];
    int total = 0;
    for (final s in sc.segments) {
      int pauseMs = 0;
      final clean = s.text.replaceAllMapped(RegExp(r'\[pause\s*=\s*(\d{2,4})\]', caseSensitive: false), (m) {
        pauseMs += int.tryParse(m.group(1) ?? '') ?? 300;
        return ' ';
      }).trim();
      final wc = clean.isEmpty ? 1 : clean.split(RegExp(r'\s+')).length;
      final d = math.max(900, ((wc * 385 + pauseMs) / sp).round());
      durs.add(d);
      total += d;
    }
    segDurationsMs = durs;
    sceneDurMs = math.max(1000, total);
  }

  // ---- Playback FSM ----

  Future<void> togglePlayPause() async {
    if (playerState == PlayerFsmState.playing || playerState == PlayerFsmState.buffering) {
      await pause();
    } else if (playerState == PlayerFsmState.paused) {
      if (_pendingSeekSeg != null) {
        final s = _pendingSeekSeg!, o = _pendingSeekOffsetMs ?? 0;
        _pendingSeekSeg = null; _pendingSeekOffsetMs = null;
        await playFrom(s, o);
      } else {
        await resume();
      }
    } else if (playerState == PlayerFsmState.ended) {
      final s = _pendingSeekSeg ?? 0, o = _pendingSeekOffsetMs ?? 0;
      _pendingSeekSeg = null; _pendingSeekOffsetMs = null;
      await playFrom(s, o);
    } else {
      final s = _pendingSeekSeg ?? segmentIndex, o = _pendingSeekOffsetMs ?? 0;
      _pendingSeekSeg = null; _pendingSeekOffsetMs = null;
      await playFrom(s, o);
    }
  }

  Future<void> playFrom(int segIdx, int offsetMs) async {
    final sc = activeScene;
    if (sc == null || sc.segments.isEmpty) return;
    final start = segIdx.clamp(0, sc.segments.length - 1);
    playerState = PlayerFsmState.buffering;
    segmentIndex = start;
    segmentFraction = 0.0;
    _pendingSeekUntilMs = DateTime.now().millisecondsSinceEpoch + 340;
    notifyListeners();

    final sid = await voice.speakSegments(sc.segments, start, settings.speed, settings.speakerId);
    if (sid > 0) sessionId = sid;
    if (offsetMs > 120) {
      final s2 = await voice.seekToSegment(start, offsetMs);
      if (s2 > 0) sessionId = s2;
    }
  }

  Future<void> pause() async {
    if (playerState == PlayerFsmState.playing || playerState == PlayerFsmState.buffering) {
      playerState = PlayerFsmState.paused;
      await voice.pause();
      notifyListeners();
    }
  }

  Future<void> resume() async {
    if (playerState == PlayerFsmState.paused) {
      playerState = PlayerFsmState.playing;
      await voice.resume();
      notifyListeners();
    } else {
      await togglePlayPause();
    }
  }

  Future<void> stop() async {
    await voice.stop();
    if (playerState != PlayerFsmState.idle) playerState = PlayerFsmState.ready;
    notifyListeners();
  }

  void scrubPreview(double fraction) {
    isScrubbing = true;
    _applySeekPosition(fraction, commit: false);
  }

  Future<void> scrubCommit(double fraction) async {
    isScrubbing = false;
    await _applySeekPosition(fraction, commit: true);
  }

  Future<void> _applySeekPosition(double fraction, {required bool commit}) async {
    final f = fraction.clamp(0.0, 1.0);
    final targetMs = (sceneDurMs * f).round();
    int acc = 0, targetSeg = 0, offInSeg = 0;
    for (int i = 0; i < segDurationsMs.length; i++) {
      final d = math.max(250, segDurationsMs[i]);
      if (targetMs < acc + d || i == segDurationsMs.length - 1) {
        targetSeg = i;
        offInSeg = (targetMs - acc).clamp(0, math.max(0, d - 50));
        break;
      }
      acc += d;
    }

    segmentIndex = targetSeg;
    final dur = segDurationsMs.isNotEmpty ? math.max(250, segDurationsMs[targetSeg]) : 1000;
    segmentFraction = (offInSeg / dur).clamp(0.0, 1.0);
    scenePosMs = targetMs;
    if (playerState == PlayerFsmState.ended) playerState = PlayerFsmState.paused;
    notifyListeners();

    if (!commit) return;
    _pendingSeekUntilMs = DateTime.now().millisecondsSinceEpoch + 340;
    if (settings.hapticsEnabled) voice.haptic('seek');
    if (playerState == PlayerFsmState.playing || playerState == PlayerFsmState.buffering) {
      final sid = await voice.seekToSceneFraction(f);
      if (sid > 0) sessionId = sid;
      _pendingSeekSeg = null;
      _pendingSeekOffsetMs = null;
    } else {
      _pendingSeekSeg = targetSeg;
      _pendingSeekOffsetMs = offInSeg;
    }
  }

  Future<void> seekRelativeMs(int deltaMs) async {
    final next = (scenePosMs + deltaMs).clamp(0, math.max(0, sceneDurMs - 120));
    await scrubCommit(next / math.max(1, sceneDurMs));
  }

  Future<void> seekToSegment(int idx, {bool autoPlay = true}) async {
    final sc = activeScene;
    if (sc == null || idx < 0 || idx >= sc.segments.length) return;
    if (autoPlay || isPlaying || isBuffering) {
      await playFrom(idx, 0);
    } else {
      playerState = PlayerFsmState.paused;
      segmentIndex = idx;
      segmentFraction = 0.0;
      scenePosMs = segDurationsMs.take(idx).fold<int>(0, (a, b) => a + b);
      _pendingSeekSeg = idx;
      _pendingSeekOffsetMs = 0;
      notifyListeners();
    }
  }

  void nextScene({bool autoPlay = true}) {
    if (activeLesson == null) return;
    if (activeSceneIdx + 1 < activeLesson!.scenes.length) {
      loadSceneByIndex(activeSceneIdx + 1, autoPlay: autoPlay);
    } else if (activeManifest != null && activeLessonIdx + 1 < activeManifest!.lessons.length) {
      loadLessonByIndex(activeLessonIdx + 1, 0, autoPlay: autoPlay);
    }
  }

  void prevScene({bool autoPlay = true}) {
    if (activeLesson == null) return;
    if (scenePosMs > 3000) {
      scrubCommit(0.0);
      return;
    }
    if (activeSceneIdx > 0) {
      loadSceneByIndex(activeSceneIdx - 1, autoPlay: autoPlay);
    } else if (activeLessonIdx > 0) {
      loadLessonByIndex(activeLessonIdx - 1, 0, autoPlay: autoPlay);
    }
  }

  // ---- A-B Loop, Sleep Timer, Sliders, Settings ----

  void cycleAbLoop() {
    if (abLoopA < 0) {
      abLoopA = scenePosMs;
      abLoopB = -1;
    } else if (abLoopB < 0 && scenePosMs > abLoopA + 500) {
      abLoopB = scenePosMs;
      voice.setAbLoop(abLoopA, abLoopB);
    } else {
      clearAbLoop();
    }
    notifyListeners();
  }

  void clearAbLoop() {
    abLoopA = -1;
    abLoopB = -1;
    voice.clearAbLoop();
  }

  void setSleepTimer(int minutes) {
    _sleepTimer?.cancel();
    sleepMinutesActive = minutes;
    if (minutes > 0) {
      _sleepTimer = Timer(Duration(minutes: minutes), () {
        sleepMinutesActive = 0;
        pause();
        notifyListeners();
      });
    }
    notifyListeners();
  }

  void updateSlider(String key, double val) {
    activeSliders = {...activeSliders, key: val};
    notifyListeners();
  }

  void resetSliders() {
    if (activeLesson == null) return;
    activeSliders = {for (final sl in activeLesson!.labSliders) sl.key: sl.defaultValue};
    notifyListeners();
  }

  Future<void> setSpeed(double sp) async {
    settings.speed = (sp * 20).round() / 20.0;
    await voice.setSpeed(settings.speed);
    if (activeScene != null) _recomputeSceneDurations(activeScene!);
    _persistSettings();
    notifyListeners();
  }

  Future<void> setSyncOffsetMs(int ms) async {
    settings.syncOffsetMs = ms.clamp(-300, 300);
    await voice.setSyncOffsetMs(settings.syncOffsetMs);
    _persistSettings();
    notifyListeners();
  }

  Future<void> setSpeakerId(int sid) async {
    settings.speakerId = sid;
    await voice.setSpeakerId(sid);
    _persistSettings();
    notifyListeners();
  }

  void setStageTheme(String id) {
    settings.stageTheme = id;
    _persistSettings();
    notifyListeners();
  }

  void setPowerMode(PowerMode m) {
    settings.powerMode = m;
    _persistSettings();
    notifyListeners();
  }

  void updateSettings(void Function(UserSettings s) mutator) {
    mutator(settings);
    _persistSettings();
    notifyListeners();
  }

  // ---- Quizzes, SM-2+, Bookmarks, Notes & Backup ----

  void answerQuiz(int quizIdx, int optIdx) {
    if (activeLesson == null) return;
    quizAnswers['${activeLesson!.id}::$quizIdx'] = optIdx;
    if (settings.hapticsEnabled) voice.haptic('tick');
    notifyListeners();
  }

  int reviewSm2(String cardId, String courseId, String lessonId, int quality, {String preview = ''}) {
    final now = DateTime.now().millisecondsSinceEpoch;
    final prev = sm2Cards[cardId] ?? Sm2Card(cardId: cardId, courseId: courseId, lessonId: lessonId, preview: preview.isEmpty ? cardId : preview, dueAtMs: now);
    double ease = prev.ease;
    int reps = prev.reps;
    int interval = prev.intervalDays;
    int lapses = prev.lapses;

    if (quality < 3) {
      reps = 0; interval = 1; lapses++; ease = math.max(1.3, ease - 0.2);
    } else {
      reps++;
      interval = reps == 1 ? 1 : (reps == 2 ? 6 : (interval * ease * (quality == 5 ? 1.15 : (quality == 3 ? 0.85 : 1.0))).round().clamp(1, 365));
      ease = (ease + (0.1 - (5 - quality) * (0.08 + (5 - quality) * 0.02))).clamp(1.3, 3.0);
    }
    const dayMs = 86400000;
    final updated = Sm2Card(
      cardId: cardId,
      courseId: courseId,
      lessonId: lessonId,
      preview: preview.isNotEmpty ? preview : prev.preview,
      ease: ease,
      intervalDays: interval,
      reps: reps,
      lapses: lapses,
      dueAtMs: now + interval * dayMs,
    );
    sm2Cards[cardId] = updated;

    final today = now ~/ dayMs;
    if (sm2LastDay == 0) sm2StreakDays = 1;
    else if (today == sm2LastDay + 1) sm2StreakDays++;
    else if (today > sm2LastDay + 1) sm2StreakDays = 1;
    sm2LastDay = today;

    _persistSm2();
    notifyListeners();
    return interval;
  }

  List<Sm2Card> get dueSm2Cards {
    final now = DateTime.now().millisecondsSinceEpoch;
    return sm2Cards.values.where((c) => c.dueAtMs <= now).toList()..sort((a, b) => a.dueAtMs.compareTo(b.dueAtMs));
  }

  int get sm2MasteryPercent {
    if (sm2Cards.isEmpty) return 0;
    final mastered = sm2Cards.values.where((c) => c.reps >= 2 && c.ease >= 2.0).length;
    return ((mastered / sm2Cards.length) * 100).round();
  }

  void addCurrentBookmark() {
    if (activeCourse == null || activeLesson == null) return;
    final segText = (activeScene != null && segmentIndex < activeScene!.segments.length)
        ? activeScene!.segments[segmentIndex].text
        : activeLesson!.title;
    final clean = segText.replaceAll(RegExp(r'\[pause=\d+\]', caseSensitive: false), ' ').trim();
    bookmarks.insert(
      0,
      BookmarkItem(
        id: 'bm_${DateTime.now().millisecondsSinceEpoch}',
        packId: activeCourse!.packId,
        lessonId: activeLesson!.id,
        lessonIdx: activeLessonIdx,
        sceneIdx: activeSceneIdx,
        segmentIndex: segmentIndex,
        label: clean.length > 90 ? '${clean.substring(0, 87)}…' : clean,
      ),
    );
    _persistNotes();
    notifyListeners();
  }

  void removeBookmark(String id) {
    bookmarks.removeWhere((b) => b.id == id);
    _persistNotes();
    notifyListeners();
  }

  void setLessonNote(String text) {
    if (activeCourse == null || activeLesson == null) return;
    lessonNotes['${activeCourse!.packId}::${activeLesson!.id}'] = text;
    _persistNotes();
  }

  String get currentLessonNote {
    if (activeCourse == null || activeLesson == null) return '';
    return lessonNotes['${activeCourse!.packId}::${activeLesson!.id}'] ?? '';
  }

  String exportBackupJson() => jsonEncode({
        'version': 8,
        'exportedAtMs': DateTime.now().millisecondsSinceEpoch,
        'settings': settings.toJson(),
        'sm2': {'streakDays': sm2StreakDays, 'lastDay': sm2LastDay, 'cards': sm2Cards.map((k, v) => MapEntry(k, v.toJson()))},
        'notes': {'notes': lessonNotes, 'bookmarks': bookmarks.map((b) => b.toJson()).toList()},
      });

  bool importBackupJson(String raw) {
    try {
      final root = jsonDecode(raw) as Map<String, dynamic>;
      if (root['settings'] is Map<String, dynamic>) {
        settings = UserSettings.fromJson(root['settings'] as Map<String, dynamic>);
        _persistSettings();
      }
      if (root['sm2'] is Map<String, dynamic>) {
        _writeStateJson('sm2_v8.json', jsonEncode(root['sm2']));
        _loadSm2();
      }
      if (root['notes'] is Map<String, dynamic>) {
        _writeStateJson('notes_v8.json', jsonEncode(root['notes']));
        _loadNotes();
      }
      notifyListeners();
      return true;
    } catch (_) {
      return false;
    }
  }

  // ---- Native Voice Event Handler ----

  void _onVoiceEvent(VoiceEvent ev) {
    final d = ev.data;
    switch (ev.type) {
      case 'bundledVoiceProgress':
        if (d['done'] == true) {
          bannerMessage = null;
          refreshNativeTelemetry();
        } else {
          bannerMessage = (d['message'] ?? 'Setting up built-in Kokoro voice…').toString();
          bannerPercent = (d['percent'] is num) ? (d['percent'] as num).toInt() : 20;
        }
        notifyListeners();
      case 'ttsReady':
        if (d['snapshot'] is Map<String, dynamic>) {
          ttsSnapshot = TtsSnapshot.fromJson(d['snapshot'] as Map<String, dynamic>);
        }
        refreshNativeTelemetry();
      case 'ttsState':
        ttsSnapshot = TtsSnapshot.fromJson(d);
        final st = ttsSnapshot.state;
        if (st == 'playing') playerState = PlayerFsmState.playing;
        else if (st == 'buffering' || st == 'initializing') playerState = PlayerFsmState.buffering;
        else if (st == 'paused') playerState = PlayerFsmState.paused;
        else if (st == 'error') playerState = PlayerFsmState.error;
        notifyListeners();
      case 'ttsProgress':
        if (isScrubbing) return;
        final evSid = (d['sessionId'] is num) ? (d['sessionId'] as num).toInt() : 0;
        if (evSid > 0 && sessionId > 0 && evSid < sessionId) return;
        if (DateTime.now().millisecondsSinceEpoch < _pendingSeekUntilMs && evSid != sessionId) return;
        if (evSid > 0) sessionId = evSid;
        segmentIndex = (d['segmentIndex'] is num) ? (d['segmentIndex'] as num).toInt() : segmentIndex;
        segmentFraction = (d['segmentFraction'] is num) ? (d['segmentFraction'] as num).toDouble().clamp(0.0, 1.0) : segmentFraction;
        scenePosMs = (d['scenePositionMs'] is num) ? (d['scenePositionMs'] as num).toInt() : scenePosMs;
        sceneDurMs = math.max(250, (d['sceneDurationMs'] is num) ? (d['sceneDurationMs'] as num).toInt() : sceneDurMs);
        activeClause = (d['activeClause'] ?? activeClause).toString();
        activeClauseWordIdx = (d['activeWordIndex'] is num) ? (d['activeWordIndex'] as num).toInt() : -1;
        activeSegmentWordIdx = (d['segmentWordIndex'] is num) ? (d['segmentWordIndex'] as num).toInt() : activeClauseWordIdx;
        audioLatencyMs = (d['audioLatencyMs'] is num) ? (d['audioLatencyMs'] as num).toInt() : audioLatencyMs;
        hwSynced = d['hwSynced'] == true;
        notifyListeners();
      case 'ttsQueueDone':
        playerState = PlayerFsmState.ended;
        segmentFraction = 1.0;
        scenePosMs = sceneDurMs;
        _markCurrentSceneDone();
        notifyListeners();
        if (settings.autoAdvance) {
          Future<void>.delayed(const Duration(seconds: 2), () {
            if (playerState == PlayerFsmState.ended) nextScene(autoPlay: true);
          });
        }
      default:
        break;
    }
  }

  void _markCurrentSceneDone() {
    if (activeLesson == null) return;
    final cs = Map<String, dynamic>.from((courseProgress['completedScenes'] as Map?) ?? {});
    final cl = Map<String, dynamic>.from((courseProgress['completedLessons'] as Map?) ?? {});
    cs['${activeLesson!.id}:$activeSceneIdx'] = true;
    final allDone = List.generate(activeLesson!.scenes.length, (i) => cs['${activeLesson!.id}:$i'] == true).every((v) => v);
    if (allDone) cl[activeLesson!.id] = true;
    courseProgress['completedScenes'] = cs;
    courseProgress['completedLessons'] = cl;
    _saveCourseProgress();
  }

  // ---- Atomic Local JSON Persistence ----

  void _loadPersistedState() {
    final sRaw = _readStateJson('settings_v8.json');
    if (sRaw != null) {
      try { settings = UserSettings.fromJson(jsonDecode(sRaw) as Map<String, dynamic>); } catch (_) {}
    }
    final cRaw = _readStateJson('catalog_v8.json');
    if (cRaw != null) {
      try {
        final arr = (jsonDecode(cRaw) as Map<String, dynamic>)['courses'] as List? ?? const [];
        catalog = arr.whereType<Map<String, dynamic>>().map(CourseMeta.fromJson).where((c) => File(c.storagePath).existsSync()).toList();
      } catch (_) {}
    }
    _loadSm2();
    _loadNotes();
  }

  void _loadSm2() {
    final raw = _readStateJson('sm2_v8.json');
    if (raw == null) return;
    try {
      final m = jsonDecode(raw) as Map<String, dynamic>;
      sm2StreakDays = (m['streakDays'] is num) ? (m['streakDays'] as num).toInt() : 0;
      sm2LastDay = (m['lastDay'] is num) ? (m['lastDay'] as num).toInt() : 0;
      final cards = (m['cards'] as Map?) ?? {};
      sm2Cards = {for (final e in cards.entries) if (e.value is Map<String, dynamic>) e.key.toString(): Sm2Card.fromJson(e.value as Map<String, dynamic>)};
    } catch (_) {}
  }

  void _loadNotes() {
    final raw = _readStateJson('notes_v8.json');
    if (raw == null) return;
    try {
      final m = jsonDecode(raw) as Map<String, dynamic>;
      lessonNotes = Map<String, String>.from((m['notes'] as Map?) ?? {});
      bookmarks = ((m['bookmarks'] as List?) ?? const []).whereType<Map<String, dynamic>>().map(BookmarkItem.fromJson).toList();
    } catch (_) {}
  }

  void _persistSettings() => _writeStateJson('settings_v8.json', settings.encode());
  void _persistCatalog() => _writeStateJson('catalog_v8.json', jsonEncode({'courses': catalog.map((c) => c.toJson()).toList()}));
  void _saveCourseProgress() { if (activeCourse != null) _writeStateJson('progress_${activeCourse!.packId}.json', jsonEncode(courseProgress)); }
  void _persistSm2() => _writeStateJson('sm2_v8.json', jsonEncode({'streakDays': sm2StreakDays, 'lastDay': sm2LastDay, 'cards': sm2Cards.map((k, v) => MapEntry(k, v.toJson()))}));
  void _persistNotes() => _writeStateJson('notes_v8.json', jsonEncode({'notes': lessonNotes, 'bookmarks': bookmarks.map((b) => b.toJson()).toList()}));

  String? _readStateJson(String fileName) {
    final f = File('${_stateDir.path}/$fileName');
    return f.existsSync() ? f.readAsStringSync() : null;
  }

  void _writeStateJson(String fileName, String content) {
    final tmp = File('${_stateDir.path}/$fileName.tmp');
    final dst = File('${_stateDir.path}/$fileName');
    tmp.writeAsStringSync(content, flush: true);
    tmp.renameSync(dst.path);
  }
}
