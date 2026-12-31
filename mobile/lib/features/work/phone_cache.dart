import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';
import '../home/today_logic.dart';

Map<String, Object?>? _map(Object? value) => value is Map ? Map<String, Object?>.from(value) : null;

/// Water advice, fed herds and trips of one farm, fetched in one request.
///
/// A part the server sends as null is outside this person's scope or modules, so what was cached
/// stays. An empty list is an answer and clears it.
Future<void> pullPhoneCache({
  required ApiClient api,
  required LocalDatabase db,
  required String farmId,
  required String syncedAt,
}) async {
  final answer = await api.phoneCache(farmId);
  final today = answer['date']! as String;

  if (answer['water'] case final List<Object?> water) {
    await db.cacheDocs(farmId, 'water_advice', [
      for (final row in water.map((e) => _map(e)!))
        waterAdviceDoc(
          zoneId: row['zoneId']! as String,
          today: today,
          reading: _map(row['reading']),
          snapshots: [?_map(row['snapshot'])],
        ),
    ]);
  }
  if (answer['fedHerdIds'] case final List<Object?> fed) {
    await db.cacheDocs(farmId, 'herd_fed', [
      for (final id in fed) {'id': id, 'date': today},
    ]);
  }
  if (answer['trips'] case final List<Object?> trips) {
    await db.cacheDocs(farmId, 'trip', [
      for (final t in trips) {..._map(t)!, 'syncedAt': syncedAt},
    ]);
  }
}
