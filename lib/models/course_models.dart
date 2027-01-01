import 'dart:convert';

enum PlayerFsmState { idle, loading, ready, buffering, playing, paused, ended, error }

enum PowerMode { eco, balanced, studio }

class CourseMeta {
  final String packId;
  final String format; // 'tmd' | 'tdeck_zip' | 'tutorpack_v2'
  final String title;
  final String subtitle;
  final String author;
  final String subject;
  final double totalHours;
  final int lessonCount;
  final String defaultTheme;
  final String storagePath;
  final int sizeBytes;
  final int importedAtMs;
  final bool starred;

  const CourseMeta({
    required this.packId,
    required this.format,
    required this.title,
    this.subtitle = '',
    this.author = '',
    this.subject = 'cs',
    this.totalHours = 0,
    this.lessonCount = 0,
    this.defaultTheme = '3b1b_slate',
    required this.storagePath,
    this.sizeBytes = 0,
    this.importedAtMs = 0,
    this.starred = false,
  });

  double get sizeKb => (sizeBytes / 1024.0);
  double get sizeMb => (sizeBytes / (1024.0 * 1024.0));

  CourseMeta copyWith({bool? starred, int? importedAtMs}) => CourseMeta(
        packId: packId,
        format: format,
        title: title,
        subtitle: subtitle,
        author: author,
        subject: subject,
        totalHours: totalHours,
        lessonCount: lessonCount,
        defaultTheme: defaultTheme,
        storagePath: storagePath,
        sizeBytes: sizeBytes,
        importedAtMs: importedAtMs ?? this.importedAtMs,
        starred: starred ?? this.starred,
      );

  Map<String, dynamic> toJson() => {
        'packId': packId,
        'format': format,
        'title': title,
        'subtitle': subtitle,
        'author': author,
        'subject': subject,
        'totalHours': totalHours,
        'lessonCount': lessonCount,
        'defaultTheme': defaultTheme,
        'storagePath': storagePath,
        'sizeBytes': sizeBytes,
        'importedAtMs': importedAtMs,
        'starred': starred,
      };

  factory CourseMeta.fromJson(Map<String, dynamic> j) => CourseMeta(
        packId: (j['packId'] ?? j['course_id'] ?? '').toString(),
        format: (j['format'] ?? 'tutorpack_v2').toString(),
        title: (j['title'] ?? 'Untitled Course').toString(),
        subtitle: (j['subtitle'] ?? '').toString(),
        author: (j['author'] ?? '').toString(),
        subject: (j['subject'] ?? 'cs').toString(),
        totalHours: (j['totalHours'] ?? j['total_hours'] ?? 0).toDouble(),
        lessonCount: (j['lessonCount'] ?? j['lesson_count'] ?? 0) as int,
        defaultTheme: (j['defaultTheme'] ?? j['default_stage_theme'] ?? '3b1b_slate').toString(),
        storagePath: (j['storagePath'] ?? '').toString(),
        sizeBytes: (j['sizeBytes'] ?? j['archive_bytes'] ?? j['file_bytes'] ?? 0) as int,
        importedAtMs: (j['importedAtMs'] ?? 0) as int,
        starred: j['starred'] == true,
      );
}

class ManifestLessonRef {
  final int index;
  final String id;
  final int hour;
  final String hourTitle;
  final String title;
  final String section;
  final String duration;
  final String entry;
  final int byteOffset;
  final int byteLength;

  const ManifestLessonRef({
    required this.index,
    required this.id,
    this.hour = 1,
    this.hourTitle = 'Module 1',
    required this.title,
    this.section = '1.1',
    this.duration = '15 min',
    this.entry = '',
    this.byteOffset = 0,
    this.byteLength = 0,
  });

  factory ManifestLessonRef.fromJson(Map<String, dynamic> j, int fallbackIdx) => ManifestLessonRef(
        index: (j['index'] is num) ? (j['index'] as num).toInt() : fallbackIdx,
        id: (j['id'] ?? 'L${(fallbackIdx + 1).toString().padLeft(2, '0')}').toString(),
        hour: (j['hour'] is num) ? (j['hour'] as num).toInt() : 1,
        hourTitle: (j['hourTitle'] ?? j['hour_title'] ?? 'Module 1').toString(),
        title: (j['title'] ?? 'Lesson').toString(),
        section: (j['section'] ?? '1.${fallbackIdx + 1}').toString(),
        duration: (j['duration'] ?? '15 min').toString(),
        entry: (j['entry'] ?? '').toString(),
        byteOffset: (j['byteOffset'] ?? j['byte_offset'] ?? 0) as int,
        byteLength: (j['byteLength'] ?? j['byte_length'] ?? 0) as int,
      );

  Map<String, dynamic> toJson() => {
        'index': index,
        'id': id,
        'hour': hour,
        'hourTitle': hourTitle,
        'title': title,
        'section': section,
        'duration': duration,
        'entry': entry,
        'byteOffset': byteOffset,
        'byteLength': byteLength,
      };
}

class CourseManifest {
  final String courseId;
  final String title;
  final String subtitle;
  final String defaultTheme;
  final String format;
  final List<ManifestLessonRef> lessons;

  const CourseManifest({
    required this.courseId,
    required this.title,
    this.subtitle = '',
    this.defaultTheme = '3b1b_slate',
    this.format = 'tutorpack_v2',
    required this.lessons,
  });

  factory CourseManifest.fromJson(Map<String, dynamic> j) {
    final rawLessons = (j['lessons'] as List?) ?? const [];
    final list = <ManifestLessonRef>[];
    for (int i = 0; i < rawLessons.length; i++) {
      final item = rawLessons[i];
      if (item is Map<String, dynamic>) {
        list.add(ManifestLessonRef.fromJson(item, i));
      }
    }
    return CourseManifest(
      courseId: (j['course_id'] ?? j['courseId'] ?? j['id'] ?? '').toString(),
      title: (j['title'] ?? 'Course').toString(),
      subtitle: (j['subtitle'] ?? '').toString(),
      defaultTheme: (j['default_stage_theme'] ?? j['defaultTheme'] ?? '3b1b_slate').toString(),
      format: (j['format'] ?? 'tutorpack_v2').toString(),
      lessons: list,
    );
  }
}

class LabSlider {
  final String key;
  final String label;
  final double min;
  final double max;
  final double step;
  final double defaultValue;
  final String unit;

  const LabSlider({
    required this.key,
    required this.label,
    required this.min,
    required this.max,
    required this.step,
    required this.defaultValue,
    this.unit = '',
  });

  factory LabSlider.fromJson(Map<String, dynamic> j) => LabSlider(
        key: (j['key'] ?? 'k').toString(),
        label: (j['label'] ?? j['key'] ?? 'Param').toString(),
        min: (j['min'] is num) ? (j['min'] as num).toDouble() : 0.0,
        max: (j['max'] is num) ? (j['max'] as num).toDouble() : 10.0,
        step: (j['step'] is num) ? (j['step'] as num).toDouble() : 1.0,
        defaultValue: (j['default'] is num) ? (j['default'] as num).toDouble() : 1.0,
        unit: (j['unit'] ?? '').toString(),
      );
}

class SceneSegment {
  final int index;
  final int bullet;
  final int stage;
  final String text;

  const SceneSegment({
    required this.index,
    this.bullet = -1,
    this.stage = 0,
    required this.text,
  });

  Map<String, dynamic> toJson() => {
        'index': index,
        'bullet': bullet,
        'stage': stage,
        'text': text,
      };

  factory SceneSegment.fromJson(Map<String, dynamic> j, int idx) => SceneSegment(
        index: (j['index'] is num) ? (j['index'] as num).toInt() : idx,
        bullet: (j['bullet'] is num) ? (j['bullet'] as num).toInt() : -1,
        stage: (j['stage'] is num) ? (j['stage'] as num).toInt() : idx,
        text: (j['text'] ?? '').toString(),
      );
}

class TimelineItem {
  final int startSeg;
  final int endSeg;
  final double startFrac;
  final double endFrac;
  final String easing;
  final Map<String, dynamic> primitive;

  const TimelineItem({
    required this.startSeg,
    required this.endSeg,
    required this.startFrac,
    required this.endFrac,
    this.easing = 'easeOutCubic',
    required this.primitive,
  });

  factory TimelineItem.fromJson(Map<String, dynamic> j) => TimelineItem(
        startSeg: (j['startSeg'] is num) ? (j['startSeg'] as num).toInt() : 0,
        endSeg: (j['endSeg'] is num) ? (j['endSeg'] as num).toInt() : ((j['startSeg'] is num) ? (j['startSeg'] as num).toInt() : 0),
        startFrac: (j['startFrac'] is num) ? (j['startFrac'] as num).toDouble() : 0.0,
        endFrac: (j['endFrac'] is num) ? (j['endFrac'] as num).toDouble() : 1.0,
        easing: (j['easing'] ?? 'easeOutCubic').toString(),
        primitive: (j['primitive'] is Map<String, dynamic>)
            ? Map<String, dynamic>.from(j['primitive'] as Map<String, dynamic>)
            : <String, dynamic>{},
      );
}

class SceneData {
  final String stamp;
  final String label;
  final String title;
  final String heading;
  final String sub;
  final List<String> bullets;
  final int? quizIdx;
  final List<SceneSegment> segments;
  final List<TimelineItem> timeline;

  const SceneData({
    this.stamp = '00:00',
    this.label = 'Visual',
    required this.title,
    required this.heading,
    this.sub = '',
    this.bullets = const [],
    this.quizIdx,
    required this.segments,
    this.timeline = const [],
  });

  factory SceneData.fromJson(Map<String, dynamic> j, int idx) {
    final segList = <SceneSegment>[];
    final rawSegs = (j['segments'] as List?) ?? const [];
    for (int i = 0; i < rawSegs.length; i++) {
      if (rawSegs[i] is Map<String, dynamic>) {
        segList.add(SceneSegment.fromJson(rawSegs[i] as Map<String, dynamic>, i));
      }
    }
    final tlList = <TimelineItem>[];
    final rawTl = (j['timeline'] as List?) ?? const [];
    for (final item in rawTl) {
      if (item is Map<String, dynamic>) tlList.add(TimelineItem.fromJson(item));
    }
    return SceneData(
      stamp: (j['stamp'] ?? '0$idx:00').toString(),
      label: (j['label'] ?? 'Visual').toString(),
      title: (j['title'] ?? 'Scene ${idx + 1}').toString(),
      heading: (j['heading'] ?? j['title'] ?? 'Scene ${idx + 1}').toString(),
      sub: (j['sub'] ?? '').toString(),
      bullets: ((j['bullets'] as List?) ?? const []).map((e) => e.toString()).toList(),
      quizIdx: (j['quizIdx'] is num) ? (j['quizIdx'] as num).toInt() : null,
      segments: segList,
      timeline: tlList,
    );
  }
}

class QuizItem {
  final String q;
  final List<String> opts;
  final int ans;
  final String exp;

  const QuizItem({required this.q, required this.opts, required this.ans, this.exp = ''});

  factory QuizItem.fromJson(Map<String, dynamic> j) => QuizItem(
        q: (j['q'] ?? '').toString(),
        opts: ((j['opts'] as List?) ?? const []).map((e) => e.toString()).toList(),
        ans: (j['ans'] is num) ? (j['ans'] as num).toInt() : 0,
        exp: (j['exp'] ?? '').toString(),
      );
}

class LessonData {
  final String id;
  final int hour;
  final String hourTitle;
  final String title;
  final String section;
  final String duration;
  final String formula;
  final String trap;
  final List<String> notes;
  final String labTitle;
  final List<LabSlider> labSliders;
  final List<SceneData> scenes;
  final List<QuizItem> quizzes;

  const LessonData({
    required this.id,
    this.hour = 1,
    this.hourTitle = 'Module 1',
    required this.title,
    this.section = '1.1',
    this.duration = '15 min',
    this.formula = '',
    this.trap = '',
    this.notes = const [],
    this.labTitle = 'Interactive Parameter Lab',
    this.labSliders = const [],
    required this.scenes,
    this.quizzes = const [],
  });

  factory LessonData.fromJson(Map<String, dynamic> j) {
    final scList = <SceneData>[];
    final rawSc = (j['scenes'] as List?) ?? const [];
    for (int i = 0; i < rawSc.length; i++) {
      if (rawSc[i] is Map<String, dynamic>) {
        scList.add(SceneData.fromJson(rawSc[i] as Map<String, dynamic>, i));
      }
    }
    final qList = ((j['quizzes'] as List?) ?? const [])
        .whereType<Map<String, dynamic>>()
        .map(QuizItem.fromJson)
        .toList();
    final slList = ((j['lab_sliders'] as List?) ?? const [])
        .whereType<Map<String, dynamic>>()
        .map(LabSlider.fromJson)
        .toList();
    return LessonData(
      id: (j['id'] ?? 'L01').toString(),
      hour: (j['hour'] is num) ? (j['hour'] as num).toInt() : 1,
      hourTitle: (j['hourTitle'] ?? 'Module 1').toString(),
      title: (j['title'] ?? 'Lesson').toString(),
      section: (j['section'] ?? '1.1').toString(),
      duration: (j['duration'] ?? '15 min').toString(),
      formula: (j['formula'] ?? '').toString(),
      trap: (j['trap'] ?? '').toString(),
      notes: ((j['notes'] as List?) ?? const []).map((e) => e.toString()).toList(),
      labTitle: (j['lab_title'] ?? 'Interactive Lab').toString(),
      labSliders: slList,
      scenes: scList,
      quizzes: qList,
    );
  }
}

class VoiceModelInfo {
  final String id;
  final String displayName;
  final String backend;
  final String rootDir;
  final bool isInt8;
  final bool isShredded;
  final bool isBundled;
  final double sizeMb;
  final List<String> speakerLabels;

  const VoiceModelInfo({
    required this.id,
    required this.displayName,
    required this.backend,
    required this.rootDir,
    this.isInt8 = true,
    this.isShredded = false,
    this.isBundled = false,
    this.sizeMb = 0,
    this.speakerLabels = const [],
  });

  factory VoiceModelInfo.fromJson(Map<String, dynamic> j) => VoiceModelInfo(
        id: (j['id'] ?? '').toString(),
        displayName: (j['displayName'] ?? 'Voice Model').toString(),
        backend: (j['backend'] ?? 'kokoro').toString(),
        rootDir: (j['rootDir'] ?? '').toString(),
        isInt8: j['isInt8'] == true,
        isShredded: j['isShredded'] == true,
        isBundled: j['isBundled'] == true,
        sizeMb: (j['sizeMb'] is num) ? (j['sizeMb'] as num).toDouble() : 0.0,
        speakerLabels: ((j['speakerLabels'] as List?) ?? const []).map((e) => e.toString()).toList(),
      );
}

class TtsSnapshot {
  final int sessionId;
  final String state;
  final String backend;
  final String modelName;
  final bool isInt8Model;
  final bool isBundledModel;
  final int speakerId;
  final int numSpeakers;
  final List<String> speakerLabels;
  final double speed;
  final double volume;
  final int audioLatencyMs;
  final int syncOffsetMs;
  final bool hwTimestampSynced;
  final double cacheDiskMb;
  final int cacheHits;
  final int cacheMisses;
  final int nativeHeapMb;

  const TtsSnapshot({
    this.sessionId = 0,
    this.state = 'ready',
    this.backend = 'none',
    this.modelName = 'Loading TTS…',
    this.isInt8Model = true,
    this.isBundledModel = false,
    this.speakerId = 0,
    this.numSpeakers = 1,
    this.speakerLabels = const [],
    this.speed = 1.0,
    this.volume = 1.0,
    this.audioLatencyMs = 0,
    this.syncOffsetMs = 0,
    this.hwTimestampSynced = false,
    this.cacheDiskMb = 0,
    this.cacheHits = 0,
    this.cacheMisses = 0,
    this.nativeHeapMb = 0,
  });

  factory TtsSnapshot.fromJson(Map<String, dynamic> j) => TtsSnapshot(
        sessionId: (j['sessionId'] is num) ? (j['sessionId'] as num).toInt() : 0,
        state: (j['state'] ?? 'ready').toString(),
        backend: (j['backend'] ?? 'none').toString(),
        modelName: (j['modelName'] ?? 'TTS').toString(),
        isInt8Model: j['isInt8Model'] == true,
        isBundledModel: j['isBundledModel'] == true,
        speakerId: (j['speakerId'] is num) ? (j['speakerId'] as num).toInt() : 0,
        numSpeakers: (j['numSpeakers'] is num) ? (j['numSpeakers'] as num).toInt() : 1,
        speakerLabels: ((j['speakerLabels'] as List?) ?? const []).map((e) => e.toString()).toList(),
        speed: (j['speed'] is num) ? (j['speed'] as num).toDouble() : 1.0,
        volume: (j['volume'] is num) ? (j['volume'] as num).toDouble() : 1.0,
        audioLatencyMs: (j['audioLatencyMs'] is num) ? (j['audioLatencyMs'] as num).toInt() : 0,
        syncOffsetMs: (j['syncOffsetMs'] is num) ? (j['syncOffsetMs'] as num).toInt() : 0,
        hwTimestampSynced: j['hwTimestampSynced'] == true,
        cacheDiskMb: (j['cacheDiskMb'] is num) ? (j['cacheDiskMb'] as num).toDouble() : 0.0,
        cacheHits: (j['cacheHits'] is num) ? (j['cacheHits'] as num).toInt() : 0,
        cacheMisses: (j['cacheMisses'] is num) ? (j['cacheMisses'] as num).toInt() : 0,
        nativeHeapMb: (j['nativeHeapMb'] is num) ? (j['nativeHeapMb'] as num).toInt() : 0,
      );
}

class Sm2Card {
  final String cardId;
  final String courseId;
  final String lessonId;
  final String preview;
  final double ease;
  final int intervalDays;
  final int reps;
  final int lapses;
  final int dueAtMs;

  const Sm2Card({
    required this.cardId,
    required this.courseId,
    required this.lessonId,
    required this.preview,
    this.ease = 2.5,
    this.intervalDays = 0,
    this.reps = 0,
    this.lapses = 0,
    this.dueAtMs = 0,
  });

  Map<String, dynamic> toJson() => {
        'card_id': cardId,
        'course_id': courseId,
        'lesson_id': lessonId,
        'preview': preview,
        'ease_factor': ease,
        'interval_days': intervalDays,
        'repetitions': reps,
        'lapses': lapses,
        'due_at_ms': dueAtMs,
      };

  factory Sm2Card.fromJson(Map<String, dynamic> j) => Sm2Card(
        cardId: (j['card_id'] ?? j['cardId'] ?? '').toString(),
        courseId: (j['course_id'] ?? j['courseId'] ?? '').toString(),
        lessonId: (j['lesson_id'] ?? j['lessonId'] ?? '').toString(),
        preview: (j['preview'] ?? j['card_id'] ?? '').toString(),
        ease: (j['ease_factor'] ?? j['ease'] ?? 2.5).toDouble(),
        intervalDays: (j['interval_days'] ?? j['intervalDays'] ?? 0) as int,
        reps: (j['repetitions'] ?? j['reps'] ?? 0) as int,
        lapses: (j['lapses'] ?? 0) as int,
        dueAtMs: (j['due_at_ms'] ?? j['dueAtMs'] ?? 0) as int,
      );
}

class BookmarkItem {
  final String id;
  final String packId;
  final String lessonId;
  final int lessonIdx;
  final int sceneIdx;
  final int segmentIndex;
  final String label;

  const BookmarkItem({
    required this.id,
    required this.packId,
    required this.lessonId,
    required this.lessonIdx,
    required this.sceneIdx,
    required this.segmentIndex,
    required this.label,
  });

  Map<String, dynamic> toJson() => {
        'id': id,
        'packId': packId,
        'lessonId': lessonId,
        'lessonIdx': lessonIdx,
        'sceneIdx': sceneIdx,
        'segmentIndex': segmentIndex,
        'label': label,
      };

  factory BookmarkItem.fromJson(Map<String, dynamic> j) => BookmarkItem(
        id: (j['id'] ?? '').toString(),
        packId: (j['packId'] ?? '').toString(),
        lessonId: (j['lessonId'] ?? '').toString(),
        lessonIdx: (j['lessonIdx'] is num) ? (j['lessonIdx'] as num).toInt() : 0,
        sceneIdx: (j['sceneIdx'] is num) ? (j['sceneIdx'] as num).toInt() : 0,
        segmentIndex: (j['segmentIndex'] is num) ? (j['segmentIndex'] as num).toInt() : 0,
        label: (j['label'] ?? '').toString(),
      );
}

class UserSettings {
  double speed;
  double volume;
  int speakerId;
  int syncOffsetMs;
  String stageTheme;
  PowerMode powerMode;
  bool captionsEnabled;
  bool autoAdvance;
  bool autoPip;
  bool hapticsEnabled;
  String examDate;
  String modelDir;
  String lastPackId;

  UserSettings({
    this.speed = 1.0,
    this.volume = 1.0,
    this.speakerId = 0,
    this.syncOffsetMs = 0,
    this.stageTheme = '3b1b_slate',
    this.powerMode = PowerMode.balanced,
    this.captionsEnabled = true,
    this.autoAdvance = true,
    this.autoPip = true,
    this.hapticsEnabled = true,
    this.examDate = '',
    this.modelDir = '',
    this.lastPackId = '',
  });

  Map<String, dynamic> toJson() => {
        'speed': speed,
        'volume': volume,
        'speakerId': speakerId,
        'syncOffsetMs': syncOffsetMs,
        'stageTheme': stageTheme,
        'powerMode': powerMode.name,
        'captionsEnabled': captionsEnabled,
        'autoAdvance': autoAdvance,
        'autoPip': autoPip,
        'hapticsEnabled': hapticsEnabled,
        'examDate': examDate,
        'modelDir': modelDir,
        'lastPackId': lastPackId,
      };

  factory UserSettings.fromJson(Map<String, dynamic> j) => UserSettings(
        speed: (j['speed'] is num) ? (j['speed'] as num).toDouble() : 1.0,
        volume: (j['volume'] is num) ? (j['volume'] as num).toDouble() : 1.0,
        speakerId: (j['speakerId'] is num) ? (j['speakerId'] as num).toInt() : 0,
        syncOffsetMs: (j['syncOffsetMs'] is num) ? (j['syncOffsetMs'] as num).toInt() : 0,
        stageTheme: (j['stageTheme'] ?? '3b1b_slate').toString(),
        powerMode: PowerMode.values.firstWhere(
          (p) => p.name == j['powerMode'],
          orElse: () => PowerMode.balanced,
        ),
        captionsEnabled: j['captionsEnabled'] != false,
        autoAdvance: j['autoAdvance'] != false,
        autoPip: j['autoPip'] != false,
        hapticsEnabled: j['hapticsEnabled'] != false,
        examDate: (j['examDate'] ?? '').toString(),
        modelDir: (j['modelDir'] ?? '').toString(),
        lastPackId: (j['lastPackId'] ?? '').toString(),
      );

  String encode() => jsonEncode(toJson());
}
