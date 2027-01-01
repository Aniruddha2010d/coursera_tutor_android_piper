import 'dart:convert';
import 'dart:ffi' as ffi;
import 'dart:io';
import 'package:archive/archive_io.dart';
import 'package:ffi/ffi.dart';

typedef _FreeStrNative = ffi.Void Function(ffi.Pointer<Utf8>);
typedef _FreeStrDart = void Function(ffi.Pointer<Utf8>);

typedef _CoreInfoNative = ffi.Pointer<Utf8> Function();
typedef _CoreInfoDart = ffi.Pointer<Utf8> Function();

typedef _Str1Native = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>);
typedef _Str1Dart = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>);

typedef _Str2Native = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, ffi.Pointer<Utf8>);
typedef _Str2Dart = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, ffi.Pointer<Utf8>);

typedef _TmdSliceNative = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, ffi.Int64, ffi.Int64);
typedef _TmdSliceDart = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, int, int);

typedef _SearchNative = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, ffi.Pointer<Utf8>, ffi.Int32);
typedef _SearchDart = ffi.Pointer<Utf8> Function(ffi.Pointer<Utf8>, ffi.Pointer<Utf8>, int);

typedef _CloseNative = ffi.Int32 Function(ffi.Pointer<Utf8>);
typedef _CloseDart = int Function(ffi.Pointer<Utf8>);

typedef _TrimNative = ffi.Pointer<Utf8> Function(ffi.Int32);
typedef _TrimDart = ffi.Pointer<Utf8> Function(int);

typedef _Sm2ReviewNative = ffi.Pointer<Utf8> Function(
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  ffi.Int32,
  ffi.Int64,
);
typedef _Sm2ReviewDart = ffi.Pointer<Utf8> Function(
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  ffi.Pointer<Utf8>,
  int,
  int,
);

/// Direct zero-codegen `dart:ffi` bridge to `libtutor_core.so` on Android and
/// Linux Desktop, with pure-Dart bounded fallback if the native `.so` is absent.
class RustCoreFfi {
  RustCoreFfi._internal() {
    _loadLibrary();
  }

  static final RustCoreFfi instance = RustCoreFfi._internal();

  bool _loaded = false;
  String? _loadError;
  int _nativeCalls = 0;

  late _FreeStrDart _freeStr;
  late _CoreInfoDart _coreInfo;
  late _Str1Dart _validatePack;
  late _Str2Dart _readPackText;
  late _Str2Dart _readLessonJson;
  late _Str1Dart _indexTmd;
  late _TmdSliceDart _readTmdSlice;
  late _SearchDart _searchPack;
  late _CloseDart _closeArchive;
  late _TrimDart _trimMemory;
  late _Sm2ReviewDart _sm2Review;

  bool get isNativeLoaded => _loaded;
  String? get loadError => _loadError;
  int get nativeCallCount => _nativeCalls;

  void _loadLibrary() {
    final candidates = <String>[
      'libtutor_core.so',
      if (Platform.isLinux) '${File(Platform.resolvedExecutable).parent.path}/lib/libtutor_core.so',
      if (Platform.isLinux) '${File(Platform.resolvedExecutable).parent.path}/libtutor_core.so',
      if (Platform.isLinux) 'rust_core/target/release/libtutor_core.so',
    ];
    for (final path in candidates) {
      try {
        final lib = ffi.DynamicLibrary.open(path);
        _freeStr = lib.lookupFunction<_FreeStrNative, _FreeStrDart>('tutor_free_string');
        _coreInfo = lib.lookupFunction<_CoreInfoNative, _CoreInfoDart>('tutor_core_info');
        _validatePack = lib.lookupFunction<_Str1Native, _Str1Dart>('tutor_validate_pack');
        _readPackText = lib.lookupFunction<_Str2Native, _Str2Dart>('tutor_read_pack_text');
        _readLessonJson = lib.lookupFunction<_Str2Native, _Str2Dart>('tutor_read_lesson_json');
        _indexTmd = lib.lookupFunction<_Str1Native, _Str1Dart>('tutor_index_tmd');
        _readTmdSlice = lib.lookupFunction<_TmdSliceNative, _TmdSliceDart>('tutor_read_tmd_slice');
        _searchPack = lib.lookupFunction<_SearchNative, _SearchDart>('tutor_search_pack');
        _closeArchive = lib.lookupFunction<_CloseNative, _CloseDart>('tutor_close_archive');
        _trimMemory = lib.lookupFunction<_TrimNative, _TrimDart>('tutor_trim_memory');
        _sm2Review = lib.lookupFunction<_Sm2ReviewNative, _Sm2ReviewDart>('tutor_sm2_review');
        _loaded = true;
        _loadError = null;
        return;
      } catch (e) {
        _loadError = e.toString();
      }
    }
    _loaded = false;
  }

  String _consume(ffi.Pointer<Utf8> ptr) {
    if (ptr == ffi.nullptr) return '';
    try {
      _nativeCalls++;
      return ptr.toDartString();
    } finally {
      _freeStr(ptr);
    }
  }

  Map<String, dynamic> coreInfo() {
    if (_loaded) {
      final raw = _consume(_coreInfo());
      final dec = jsonDecode(raw) as Map<String, dynamic>;
      if (dec['ok'] == true && dec['data'] is Map<String, dynamic>) {
        return {
          'nativeLoaded': true,
          'nativeCalls': _nativeCalls,
          ...(dec['data'] as Map<String, dynamic>),
        };
      }
    }
    return {
      'nativeLoaded': false,
      'version': '8.0.0-dart-fallback',
      'nativeCalls': _nativeCalls,
      'loadError': _loadError ?? 'libtutor_core.so not bundled',
    };
  }

  Map<String, dynamic>? validateZipPack(String zipPath) {
    if (_loaded) {
      final p = zipPath.toNativeUtf8();
      try {
        final raw = _consume(_validatePack(p));
        final env = jsonDecode(raw) as Map<String, dynamic>;
        if (env['ok'] == true && env['data'] is Map<String, dynamic>) {
          return env['data'] as Map<String, dynamic>;
        }
      } finally {
        calloc.free(p);
      }
    }
    return _fallbackValidateZip(zipPath);
  }

  String? readPackText(String zipPath, String entryPath) {
    if (_loaded) {
      final p1 = zipPath.toNativeUtf8();
      final p2 = entryPath.toNativeUtf8();
      try {
        final raw = _consume(_readPackText(p1, p2));
        if (!raw.startsWith('{"ok":false,')) return raw;
      } finally {
        calloc.free(p1);
        calloc.free(p2);
      }
    }
    return _fallbackReadZipText(zipPath, entryPath);
  }

  String? readLessonJson(String zipPath, String lessonId) {
    if (_loaded) {
      final p1 = zipPath.toNativeUtf8();
      final p2 = lessonId.toNativeUtf8();
      try {
        final raw = _consume(_readLessonJson(p1, p2));
        if (!raw.startsWith('{"ok":false,')) return raw;
      } finally {
        calloc.free(p1);
        calloc.free(p2);
      }
    }
    return _fallbackReadZipText(zipPath, 'lessons/$lessonId.json') ?? _fallbackReadZipText(zipPath, lessonId);
  }

  Map<String, dynamic>? indexTmdFile(String tmdPath) {
    if (_loaded) {
      final p = tmdPath.toNativeUtf8();
      try {
        final raw = _consume(_indexTmd(p));
        final env = jsonDecode(raw) as Map<String, dynamic>;
        if (env['ok'] == true && env['data'] is Map<String, dynamic>) {
          return env['data'] as Map<String, dynamic>;
        }
      } finally {
        calloc.free(p);
      }
    }
    return _fallbackIndexTmd(tmdPath);
  }

  String readTmdSlice(String tmdPath, int byteOffset, int byteLength) {
    if (_loaded) {
      final p = tmdPath.toNativeUtf8();
      try {
        final raw = _consume(_readTmdSlice(p, byteOffset, byteLength));
        if (!raw.startsWith('{"ok":false,')) return raw;
      } finally {
        calloc.free(p);
      }
    }
    final raf = File(tmdPath).openSync(mode: FileMode.read);
    try {
      raf.setPositionSync(byteOffset);
      final bytes = raf.readSync(byteLength.clamp(0, 12 * 1024 * 1024));
      return utf8.decode(bytes, allowMalformed: true);
    } finally {
      raf.closeSync();
    }
  }

  List<Map<String, dynamic>> searchPack(String zipPath, String query, {int limit = 20}) {
    if (!_loaded || query.trim().isEmpty) return const [];
    final p1 = zipPath.toNativeUtf8();
    final p2 = query.toNativeUtf8();
    try {
      final raw = _consume(_searchPack(p1, p2, limit));
      final env = jsonDecode(raw) as Map<String, dynamic>;
      if (env['ok'] == true && env['data'] is List) {
        return (env['data'] as List).whereType<Map<String, dynamic>>().toList();
      }
    } finally {
      calloc.free(p1);
      calloc.free(p2);
    }
    return const [];
  }

  Map<String, dynamic>? sm2Review({
    required String deckJson,
    required String cardId,
    required String courseId,
    required String lessonId,
    required int quality,
    required int nowMs,
  }) {
    if (!_loaded) return null;
    final pDeck = deckJson.toNativeUtf8();
    final pCid = cardId.toNativeUtf8();
    final pCourse = courseId.toNativeUtf8();
    final pLesson = lessonId.toNativeUtf8();
    try {
      final raw = _consume(_sm2Review(pDeck, pCid, pCourse, pLesson, quality, nowMs));
      final env = jsonDecode(raw) as Map<String, dynamic>;
      if (env['ok'] == true && env['data'] is Map<String, dynamic>) {
        return env['data'] as Map<String, dynamic>;
      }
    } finally {
      calloc.free(pDeck);
      calloc.free(pCid);
      calloc.free(pCourse);
      calloc.free(pLesson);
    }
    return null;
  }

  void closeArchive(String zipPath) {
    if (!_loaded) return;
    final p = zipPath.toNativeUtf8();
    try {
      _closeArchive(p);
    } finally {
      calloc.free(p);
    }
  }

  void trimMemory(int level) {
    if (!_loaded) return;
    _consume(_trimMemory(level));
  }

  // ---- Pure-Dart Streaming Fallbacks (when .so is not compiled yet) ----
  Map<String, dynamic>? _fallbackValidateZip(String zipPath) {
    try {
      final file = File(zipPath);
      final input = InputFileStream(zipPath);
      final archive = ZipDecoder().decodeStream(input);
      ArchiveFile? mEntry;
      int lessons = 0;
      for (final f in archive.files) {
        if (!f.isFile) continue;
        final lower = f.name.toLowerCase();
        if (lower == 'manifest.json' || lower.endsWith('/manifest.json')) mEntry = f;
        if (lower.contains('lessons/') && lower.endsWith('.json')) lessons++;
      }
      if (mEntry == null) return null;
      final m = jsonDecode(utf8.decode(mEntry.content as List<int>)) as Map<String, dynamic>;
      input.closeSync();
      return {
        'valid': true,
        'course_id': (m['course_id'] ?? m['id'] ?? 'course').toString(),
        'title': (m['title'] ?? 'Course').toString(),
        'subtitle': (m['subtitle'] ?? '').toString(),
        'author': (m['author'] ?? '').toString(),
        'subject': (m['subject'] ?? 'cs').toString(),
        'total_hours': (m['total_hours'] is num) ? (m['total_hours'] as num).toDouble() : 0.0,
        'lesson_count': lessons > 0 ? lessons : ((m['lessons'] as List?)?.length ?? 0),
        'default_stage_theme': (m['default_stage_theme'] ?? '3b1b_slate').toString(),
        'archive_bytes': file.lengthSync(),
      };
    } catch (_) {
      return null;
    }
  }

  String? _fallbackReadZipText(String zipPath, String entryPath) {
    try {
      final input = InputFileStream(zipPath);
      final archive = ZipDecoder().decodeStream(input);
      final clean = entryPath.trim().replaceFirst(RegExp(r'^/+'), '');
      for (final f in archive.files) {
        if (!f.isFile) continue;
        final n = f.name.replaceFirst(RegExp(r'^/+'), '');
        if (n.toLowerCase() == clean.toLowerCase() || n.toLowerCase().endsWith('/${clean.toLowerCase()}')) {
          final text = utf8.decode(f.content as List<int>, allowMalformed: true);
          input.closeSync();
          return text;
        }
      }
      input.closeSync();
    } catch (_) {}
    return null;
  }

  Map<String, dynamic> _fallbackIndexTmd(String tmdPath) {
    final file = File(tmdPath);
    final rawBytes = file.readAsBytesSync();
    final content = utf8.decode(rawBytes, allowMalformed: true);
    final fm = <String, String>{};
    final lessons = <Map<String, dynamic>>[];

    final lines = const LineSplitter().convert(content);
    bool inFm = false;
    bool inFence = false;
    int curHour = 1;
    String curHourTitle = 'Core Foundations';
    int? openStart;
    String openId = '';
    String openTitle = '';
    String openSection = '';
    String openDuration = '15 min';

    // Track exact UTF-8 byte offsets cleanly
    int bytePos = 0;
    for (int i = 0; i < lines.length; i++) {
      final line = lines[i];
      final lineStart = bytePos;
      bytePos += utf8.encode(line).length + 1;
      final t = line.trim();

      if (i == 0 && t == '---') { inFm = true; continue; }
      if (inFm) {
        if (t == '---') { inFm = false; continue; }
        final col = t.indexOf(':');
        if (col > 0) fm[t.substring(0, col).trim().toLowerCase()] = t.substring(col + 1).trim().replaceAll('"', '');
        continue;
      }
      if (t.startsWith('```')) { inFence = !inFence; continue; }
      if (inFence) continue;

      if (t.startsWith('# ') && !t.startsWith('## ')) {
        final rest = t.substring(2).trim();
        final parts = rest.split(RegExp(r'[:·-]'));
        curHour = int.tryParse(parts[0].replaceAll(RegExp(r'[^0-9]'), '')) ?? curHour;
        curHourTitle = parts.length > 1 ? parts.sublist(1).join(':').trim() : 'Module $curHour';
        continue;
      }
      if (t.startsWith('## ') && !t.startsWith('### ')) {
        if (openStart != null) {
          lessons.add({
            'index': lessons.length, 'id': openId, 'hour': curHour, 'hour_title': curHourTitle,
            'title': openTitle, 'section': openSection, 'duration': openDuration,
            'byte_offset': openStart, 'byte_length': (lineStart - openStart).clamp(0, rawBytes.length),
          });
        }
        openStart = lineStart;
        final head = t.substring(3).trim();
        final col = head.indexOf(':');
        final nextIdx = lessons.length + 1;
        openId = (col > 0 && col <= 16) ? head.substring(0, col).trim() : 'L${nextIdx.toString().padLeft(2, '0')}';
        openTitle = col > 0 ? head.substring(col + 1).trim() : head;
        openSection = '$curHour.$nextIdx';
        openDuration = '15 min';
      } else if (openStart != null && t.toLowerCase().startsWith('@duration ')) {
        openDuration = t.substring(10).trim();
      }
    }

    if (openStart != null) {
      lessons.add({
        'index': lessons.length, 'id': openId, 'hour': curHour, 'hour_title': curHourTitle,
        'title': openTitle, 'section': openSection, 'duration': openDuration,
        'byte_offset': openStart, 'byte_length': (rawBytes.length - openStart).clamp(0, rawBytes.length),
      });
    } else if (rawBytes.isNotEmpty) {
      lessons.add({
        'index': 0, 'id': 'L01', 'hour': 1, 'hour_title': 'Overview',
        'title': fm['title'] ?? 'Lesson 1', 'section': '1.1', 'duration': '15 min',
        'byte_offset': 0, 'byte_length': rawBytes.length,
      });
    }

    final cid = (fm['course_id'] ?? fm['id'] ?? file.uri.pathSegments.last.split('.').first)
        .replaceAll(RegExp(r'[^a-zA-Z0-9_-]'), '_');
    return {
      'schema_version': 4,
      'format': 'tmd',
      'course_id': cid,
      'title': fm['title'] ?? cid,
      'subtitle': fm['subtitle'] ?? '${lessons.length} Streaming TMD Lessons',
      'author': fm['author'] ?? 'Offline Tutor Studio',
      'subject': fm['subject'] ?? 'cs',
      'total_hours': double.tryParse(fm['total_hours'] ?? '') ?? (lessons.length * 0.25),
      'default_stage_theme': fm['theme'] ?? '3b1b_slate',
      'file_bytes': rawBytes.length,
      'lessons': lessons,
    };
  }
}
