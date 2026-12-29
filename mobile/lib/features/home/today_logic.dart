/// What the home screen's water cards, "still missing" checklist and "sent
/// today" list are computed from. A value nobody recorded stays null.
library;

import '../../core/db/local_database.dart';
import '../../core/network/fire_models.dart';
import '../work/work_models.dart';

/// One zone's cached advice, built from today's reading and its latest accepted
/// water balance day.
Map<String, Object?> waterAdviceDoc({
  required String zoneId,
  required String today,
  Map<String, Object?>? reading,
  List<Map<String, Object?>> snapshots = const [],
}) {
  final snapshot = snapshots.where((s) => s['latestAccepted'] == true).firstOrNull;
  final inputs = snapshot?['inputs'] as Map?;
  final outputs = snapshot?['outputs'] as Map?;

  num? moisture;
  String quality = 'missing';
  String? moistureDate;
  void take(Object? value, Object? q, Object? date) {
    if (moisture != null || value is! num || q == 'missing') return;
    moisture = value;
    quality = q as String? ?? 'measured';
    moistureDate = date as String?;
  }

  take(reading?['soilMoistureMm'], reading?['soilMoistureQuality'], today);
  // the two calculation versions store the sensor value differently
  final sensor = inputs?['sensor'] as Map?;
  take(sensor?['value'], sensor?['quality'], snapshot?['snapshotDate']);
  take(inputs?['soilMoistureMm'], inputs?['soilMoistureQuality'], snapshot?['snapshotDate']);

  return {
    'id': zoneId,
    'moistureMm': moisture,
    'moistureQuality': quality,
    'moistureDate': moistureDate,
    'recommendedMm': outputs?['recommendedIrrigationMm'] as num?,
    'snapshotDate': snapshot?['snapshotDate'],
    'runs': [
      for (final r in outputs?['recommendations'] as List? ?? const [])
        {'lineCode': (r as Map)['lineCode'], 'durationMin': r['durationMin']},
    ],
    'readingDate': reading == null ? null : today,
  };
}

String? _localDay(Object? instant, String timezone) {
  final at = DateTime.tryParse(instant as String? ?? '');
  return at == null ? null : farmLocalDate(at, timezone);
}

/// Whether a herd's event list holds a feeding on [today] (farm-local).
bool fedOn(List<Map<String, Object?>> events, String today, String timezone) => events.any(
  (e) => e['type'] == 'feeding' && _localDay(e['observedAt'], timezone) == today,
);

/// Zones named by this person's open work orders; all zones when none names one.
List<Map<String, Object?>> assignedZones(
  List<Map<String, Object?>> zones,
  List<WorkOrder> orders,
  String? userId,
) {
  final ids = {
    for (final o in orders)
      if (o.isOpen && o.isMine(userId)) ?o.zoneId,
  };
  final mine = zones.where((z) => ids.contains(z['id'])).toList();
  return mine.isEmpty ? zones : mine;
}

/// [records] are queued and confirmed entries of this phone; refused ones do not count.
List<Map<String, Object?>> zonesMissingReading({
  required List<Map<String, Object?>> zones,
  required List<Map<String, Object?>> advice,
  required List<SyncRecord> records,
  required String today,
}) {
  final done = <Object?>{
    for (final a in advice)
      if (a['readingDate'] == today) a['id'],
    for (final r in records)
      if (r.recordType == 'field_reading' && r.syncStatus != 'conflict')
        if (r.payload['body'] case final Map body when body['readingDate'] == today)
          body['zoneId'],
  };
  return zones.where((z) => !done.contains(z['id'])).toList();
}

List<Map<String, Object?>> herdsMissingFeeding({
  required List<Map<String, Object?>> groups,
  required List<Map<String, Object?>> fed,
  required List<SyncRecord> records,
  required String today,
  required String timezone,
}) {
  final done = <Object?>{
    for (final f in fed)
      if (f['date'] == today) f['id'],
    for (final r in records)
      if (r.recordType == 'livestock_event' && r.syncStatus != 'conflict')
        if (r.payload['body'] case final Map body
            when body['type'] == 'feeding' && _localDay(body['observedAt'], timezone) == today)
          r.payload['group'],
  };
  // an emptied herd has nothing to feed
  return groups.where((g) => g['headCount'] != 0 && !done.contains(g['id'])).toList();
}

/// Server-confirmed submissions of [farmId] on today's farm-local date.
List<SyncRecord> sentToday(
  List<SyncRecord> sent, {
  required String farmId,
  required String timezone,
  required DateTime now,
}) {
  final today = farmLocalDate(now, timezone);
  return [
    for (final r in sent)
      if (r.farmId == farmId &&
          r.lastSyncedAt != null &&
          farmLocalDate(r.lastSyncedAt!, timezone) == today)
        r,
  ];
}
