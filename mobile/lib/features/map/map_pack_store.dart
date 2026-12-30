import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:dio/dio.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;

import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';
import '../farm_context/farm_context_provider.dart';

/// What the server offers for a farm. [reason] is set when [available] is false.
class MapPackInfo {
  const MapPackInfo({required this.available, this.reason, this.version, this.byteSize, this.sha256});

  factory MapPackInfo.fromJson(Map<String, Object?> json) => MapPackInfo(
    available: json['available'] == true,
    reason: json['reason'] as String?,
    version: json['version'] as String?,
    byteSize: (json['byteSize'] as num?)?.toInt(),
    sha256: json['sha256'] as String?,
  );

  final bool available;
  final String? reason;
  final String? version;
  final int? byteSize;
  final String? sha256;
}

class SavedPack {
  const SavedPack({
    required this.farmId,
    required this.version,
    required this.path,
    required this.glyphDir,
    required this.bytes,
    required this.savedAt,
  });

  final String farmId, version, path, glyphDir;
  final int bytes;
  final DateTime savedAt;
}

abstract interface class MapPacks {
  Future<SavedPack?> saved(String farmId);
  Future<MapPackInfo> info(String farmId);
  Future<SavedPack> download(
    String farmId,
    MapPackInfo info, {
    void Function(double)? onProgress,
    CancelToken? cancel,
  });
  Future<void> delete(String farmId);
}

/// One map file per farm in `map_packs` beside the database, which sign-out removes.
class MapPackStore implements MapPacks {
  MapPackStore({required this._db, required this._content, this._info, this._glyph});

  static const _kind = 'map_pack';
  static const _ranges = ['0-255', '256-511'];

  final LocalDatabase _db;
  final Future<Stream<List<int>>> Function(String farmId, String version, CancelToken? cancel) _content;
  final Future<MapPackInfo> Function(String farmId)? _info;
  final Future<List<int>> Function(String range)? _glyph;

  Directory get _dir => Directory(p.join(_db.directory, 'map_packs'));
  String _file(String farmId, String version) => p.join(_dir.path, '$farmId-$version.pmtiles');

  @override
  Future<MapPackInfo> info(String farmId) => _info!(farmId);

  @override
  Future<SavedPack?> saved(String farmId) async {
    final rows = await _db.readDocs(farmId, _kind);
    if (rows.isEmpty) return null;
    final row = rows.first;
    final version = row['id']! as String;
    final path = _file(farmId, version);
    if (!await File(path).exists()) return null;
    await _writeGlyphs();
    return SavedPack(
      farmId: farmId,
      version: version,
      path: path,
      glyphDir: p.join(_dir.path, 'glyphs'),
      bytes: (row['bytes']! as num).toInt(),
      savedAt: DateTime.parse(row['savedAt']! as String),
    );
  }

  /// The earlier pack stays in place until the new one is complete and matches its checksum.
  @override
  Future<SavedPack> download(
    String farmId,
    MapPackInfo info, {
    void Function(double)? onProgress,
    CancelToken? cancel,
  }) async {
    final version = info.version!;
    final part = File(p.join(_dir.path, '$farmId.part'));
    await part.create(recursive: true);
    await part.writeAsBytes(const []);
    try {
      Digest? digest;
      final hash = sha256.startChunkedConversion(
        ChunkedConversionSink<Digest>.withCallback((d) => digest = d.single),
      );
      var received = 0;
      await for (final chunk in await _content(farmId, version, cancel)) {
        if (cancel?.isCancelled ?? false) throw StateError('cancelled');
        // gone means this person signed out, and writing again would bring the folder back
        if (!await part.exists()) throw StateError('removed');
        await part.writeAsBytes(chunk, mode: FileMode.append);
        hash.add(chunk);
        received += chunk.length;
        final total = info.byteSize ?? 0;
        if (total > 0) onProgress?.call(received / total);
      }
      hash.close();
      if (cancel?.isCancelled ?? false) throw StateError('cancelled');
      if (digest.toString() != info.sha256) throw StateError('checksum');
      await part.rename(_file(farmId, version));
      await _db.cacheDocs(farmId, _kind, [
        {'id': version, 'bytes': received, 'savedAt': DateTime.now().toIso8601String()},
      ]);
      await _removeFiles(farmId, keep: _file(farmId, version));
      return (await saved(farmId))!;
    } finally {
      if (await part.exists()) await part.delete();
    }
  }

  @override
  Future<void> delete(String farmId) async {
    await _db.cacheDocs(farmId, _kind, const []);
    await _removeFiles(farmId);
  }

  Future<void> _removeFiles(String farmId, {String? keep}) async {
    if (!await _dir.exists()) return;
    await for (final f in _dir.list()) {
      if (f is File && p.basename(f.path).startsWith('$farmId-') && !p.equals(f.path, keep ?? '')) {
        await f.delete();
      }
    }
  }

  /// MapLibre reads label shapes from files, so the bundled ones are copied out once.
  Future<void> _writeGlyphs() async {
    final load = _glyph;
    if (load == null) return;
    for (final range in _ranges) {
      final file = File(p.join(_dir.path, 'glyphs', 'Noto Sans Regular', '$range.pbf'));
      if (await file.exists()) continue;
      await file.create(recursive: true);
      await file.writeAsBytes(await load(range));
    }
  }
}

final mapPacksProvider = FutureProvider<MapPacks>((ref) async {
  ref.watch(sessionControllerProvider.select((s) => s.userId));
  final db = await ref.watch(localDatabaseProvider.future);
  final session = ref.read(sessionControllerProvider.notifier);
  // a PIN unlock or a long quiet spell leaves no usable token until it is renewed
  Future<ApiClient> api() async {
    await session.ensureFreshToken();
    return session.apiClient;
  }

  return MapPackStore(
    db: db,
    content: (farmId, version, cancel) async => (await api()).mapPackContent(farmId, version, cancel),
    info: (farmId) async => MapPackInfo.fromJson(await (await api()).mapPack(farmId)),
    glyph: (range) async {
      final data = await rootBundle.load('assets/map_glyphs/$range.pbf');
      return data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes);
    },
  );
});

class MapPackState {
  const MapPackState({this.saved, this.info, this.progress, this.failed = false});

  final SavedPack? saved;
  final MapPackInfo? info;

  /// Set while a download runs, 0 to 1.
  final double? progress;
  final bool failed;
}

class MapPackController extends StateNotifier<MapPackState> {
  MapPackController(this._packs, this.farmId) : super(const MapPackState()) {
    _load();
  }

  final MapPacks? _packs;
  final String farmId;
  CancelToken? _cancel;

  Future<void> _load() async {
    final packs = _packs;
    if (packs == null) return;
    final saved = await packs.saved(farmId);
    if (!mounted) return;
    state = MapPackState(saved: saved);
    await refresh();
  }

  /// Asks again what the server offers: the farm may have been drawn or re-cut since.
  Future<void> refresh() async {
    final packs = _packs;
    if (packs == null || state.progress != null) return;
    try {
      final info = await packs.info(farmId);
      // read the state now, not before the wait: the pack may have been deleted meanwhile
      if (mounted && state.progress == null) {
        state = MapPackState(saved: state.saved, info: info, failed: state.failed);
      }
    } catch (_) {
      // no connection: the saved pack stays usable and the last offer is kept
    }
  }

  Future<void> download() async {
    final info = state.info;
    if (_packs == null || info == null || state.progress != null) return;
    final cancel = _cancel = CancelToken();
    void show(double progress) {
      if (mounted) state = MapPackState(saved: state.saved, info: info, progress: progress);
    }

    show(0);
    try {
      final saved = await _packs.download(farmId, info, onProgress: show, cancel: cancel);
      if (mounted) state = MapPackState(saved: saved, info: info);
    } catch (_) {
      if (!mounted) return;
      state = MapPackState(saved: state.saved, info: info, failed: !cancel.isCancelled);
      // the version asked for may be gone, so fetch the current one for the next try
      await refresh();
    }
  }

  void cancel() => _cancel?.cancel();

  Future<void> delete() async {
    await _packs?.delete(farmId);
    if (mounted) state = MapPackState(info: state.info);
  }

  @override
  void dispose() {
    _cancel?.cancel();
    super.dispose();
  }
}

final mapPackProvider = StateNotifierProvider.family<MapPackController, MapPackState, String>(
  (ref, farmId) => MapPackController(ref.watch(mapPacksProvider).valueOrNull, farmId),
);
