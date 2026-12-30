import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/farm_context/farm_context_provider.dart';
import '../db/local_database.dart';

/// A server list of one farm, fresh or as last saved on this phone.
class SavedList {
  const SavedList(this.items, this.loadedAt, {this.offline = false});

  final List<Map<String, Object?>> items;

  /// Null when nothing was ever saved.
  final DateTime? loadedAt;
  final bool offline;
}

/// Fetches a list and keeps a copy for when there is no connection.
class SavedListSource {
  SavedListSource({
    required this.database,
    this.refresh,
    this.now = DateTime.now,
    this.epoch = _sameSession,
  });

  static int _sameSession() => 0;

  /// Changes when what this phone saved is wiped, so a late answer cannot write it back.
  final int Function() epoch;

  final Future<LocalDatabase> Function() database;

  /// Renews an expired sign-in. A failure is not fatal: offline, the saved list still has to show.
  final Future<bool> Function()? refresh;
  final DateTime Function() now;

  /// Marks when the list was saved, so an empty farm differs from one never loaded.
  static const _stamp = '_saved';

  Future<SavedList> load(
    String farmId,
    String kind,
    Future<List<Map<String, Object?>>> Function() fetch,
  ) async {
    await refresh?.call();
    final asked = epoch();
    try {
      final items = await fetch();
      final at = now();
      final db = await database();
      if (epoch() == asked) {
        await db.cacheDocs(farmId, kind, [
          {'id': _stamp, 'at': at.toUtc().toIso8601String()},
          ...items,
        ]);
      }
      return SavedList(items, at);
    } on DioException catch (e) {
      final status = e.response?.statusCode;
      // a refusal is not an outage: someone who lost access must not keep reading the saved copy
      if (status == 403) await forget(farmId, kind);
      if (status == 401 || status == 403) rethrow;
      return await _read(farmId, kind, offline: true) ?? const SavedList([], null, offline: true);
    }
  }

  Future<void> forget(String farmId, String kind) async =>
      (await database()).cacheDocs(farmId, kind, []);

  Future<SavedList?> saved(String farmId, String kind) => _read(farmId, kind, offline: false);

  Future<SavedList?> _read(String farmId, String kind, {required bool offline}) async {
    final docs = await (await database()).readDocs(farmId, kind);
    if (docs.isEmpty) return null;
    return SavedList(
      docs.where((d) => d['id'] != _stamp).toList(),
      DateTime.parse(docs.firstWhere((d) => d['id'] == _stamp)['at']! as String),
      offline: offline,
    );
  }
}

final savedListProvider = Provider<SavedListSource>((ref) {
  return SavedListSource(
    database: () => ref.read(localDatabaseProvider.future),
    epoch: () => ref.read(sessionControllerProvider.notifier).wipeCount,
    refresh: () => ref.read(sessionControllerProvider.notifier).ensureFreshToken(),
  );
});
