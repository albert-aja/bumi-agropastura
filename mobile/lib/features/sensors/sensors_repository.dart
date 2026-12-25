import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/db/local_database.dart';
import '../farm_context/farm_context_provider.dart';

/// The sensor cards of one farm, live or as last saved on this phone.
class SensorSnapshot {
  const SensorSnapshot(this.places, this.loadedAt, this.offline);

  final List<Map<String, Object?>> places;

  /// Null when offline and nothing was ever saved.
  final DateTime? loadedAt;
  final bool offline;
}

abstract class SensorsSource {
  Future<SensorSnapshot> load(String farmId);

  /// What this phone last saved, without asking the server. Null when there is nothing to show.
  Future<SensorSnapshot?> saved(String farmId);

  Future<Map<String, Object?>> history(
    String farmId,
    String targetType,
    String targetId,
    String channel,
    String range,
  );
}

/// Values that could not be refreshed for this long are no longer presented as current.
const _trust = Duration(minutes: 3);

/// The server judged the saved values when they were fetched; long after that, "OK" would be a guess.
List<Map<String, Object?>> expirePlaces(
  List<Map<String, Object?>> places,
  DateTime loadedAt,
  DateTime now,
) {
  if (now.difference(loadedAt) <= _trust) return places;
  return [
    for (final p in places)
      {
        ...p,
        'level': 'none',
        'missing': true,
        'readings': [
          for (final r in p['readings']! as List)
            {...Map<String, Object?>.from(r as Map), 'stale': true, 'level': 'none'},
        ],
      },
  ];
}

class SensorsRepository implements SensorsSource {
  SensorsRepository({
    required this.cards,
    required this.series,
    required this.database,
    this.refresh,
    this.now = DateTime.now,
  });

  final Future<List<Map<String, Object?>>> Function(String farmId) cards;
  final Future<Map<String, Object?>> Function(String, String, String, String, String) series;
  final Future<LocalDatabase> Function() database;
  final DateTime Function() now;

  /// Renews an expired sign-in. A failure is not fatal: offline, the saved list still has to show.
  final Future<bool> Function()? refresh;

  static const _kind = 'sensors';
  /// Marks when the list was saved, so an empty farm differs from one never loaded.
  static const _stamp = '_saved';

  @override
  Future<SensorSnapshot> load(String farmId) async {
    await refresh?.call();
    try {
      final places = await cards(farmId);
      final at = now();
      final db = await database();
      await db.cacheDocs(farmId, _kind, [
        {'id': _stamp, 'at': at.toUtc().toIso8601String()},
        for (final p in places) {...p, 'id': p['targetId']},
      ]);
      return SensorSnapshot(places, at, false);
    } on DioException catch (e) {
      final status = e.response?.statusCode;
      // a refusal is not an outage: someone who lost access must not keep reading the saved list
      // and a 403 takes the saved copy with it, or it would come back the next time the phone is offline
      if (status == 403) await (await database()).cacheDocs(farmId, _kind, []);
      if (status == 401 || status == 403) rethrow;
      return await _read(farmId, offline: true) ?? const SensorSnapshot([], null, true);
    }
  }

  @override
  Future<SensorSnapshot?> saved(String farmId) => _read(farmId, offline: false);

  Future<SensorSnapshot?> _read(String farmId, {required bool offline}) async {
    final docs = await (await database()).readDocs(farmId, _kind);
    if (docs.isEmpty) return null;
    return SensorSnapshot(
      docs.where((d) => d['id'] != _stamp).toList(),
      DateTime.parse(docs.firstWhere((d) => d['id'] == _stamp)['at']! as String),
      offline,
    );
  }

  @override
  Future<Map<String, Object?>> history(
    String farmId,
    String targetType,
    String targetId,
    String channel,
    String range,
  ) async {
    await refresh?.call();
    return series(farmId, targetType, targetId, channel, range);
  }
}

final sensorsSourceProvider = Provider<SensorsSource>((ref) {
  final controller = ref.read(sessionControllerProvider.notifier);
  final api = controller.apiClient;
  return SensorsRepository(
    cards: api.sensors,
    series: api.sensorHistory,
    database: () => ref.read(localDatabaseProvider.future),
    refresh: controller.ensureFreshToken,
  );
});
