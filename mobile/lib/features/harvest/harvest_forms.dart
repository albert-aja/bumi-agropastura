/// Pure form builders and open-load resolution for truck loads and mill weighbridge tickets.
library;

import '../../core/db/local_database.dart';

const gradingReasons = ['unripe', 'rotten', 'long_stalk', 'dirt', 'water', 'other'];

class OpenLoad {
  const OpenLoad({
    required this.id,
    required this.rootId,
    required this.plate,
    required this.driverName,
    required this.loadedAt,
  });

  final String id;
  final String rootId;
  final String plate;
  final String driverName;
  final String loadedAt;
}

/// Null while something required is blank or invalid. `lines`: zoneId -> typed text.
Map<String, Object?>? buildTruckLoad({
  required String id,
  required String plate,
  required String driver,
  required Map<String, String> lines,
  required DateTime loadedAt,
}) {
  final cleanPlate = plate.trim();
  final cleanDriver = driver.trim();
  if (cleanPlate.isEmpty || cleanDriver.isEmpty) return null;

  final builtLines = <Map<String, Object?>>[];
  for (final e in lines.entries) {
    final raw = e.value.trim();
    if (raw.isEmpty) continue;
    final n = int.tryParse(raw);
    if (n == null || n <= 0) return null;
    builtLines.add({'zoneId': e.key, 'bunches': n});
  }
  if (builtLines.isEmpty) return null;

  return {
    'id': id,
    'plate': cleanPlate,
    'driverName': cleanDriver,
    'lines': builtLines,
    'loadedAt': loadedAt.toUtc().toIso8601String(),
  };
}

/// Null while something required is blank/invalid, tare >= gross, cut > net, or grading rows don't match cut.
/// No price fields exist on the phone.
Map<String, Object?>? buildMillTicket({
  required String id,
  required String? loadId,
  required String? millId,
  required String ticketNo,
  required String gross,
  required String tare,
  required String deduction,
  required DateTime weighedAt,
  Map<String, ({String kg, String percent})> grading = const {},
}) {
  final cleanNo = ticketNo.trim();
  if (loadId == null || loadId.isEmpty || millId == null || millId.isEmpty || cleanNo.isEmpty) {
    return null;
  }
  final g = double.tryParse(gross.trim());
  final t = double.tryParse(tare.trim());
  if (g == null || t == null || g <= 0 || t < 0 || g <= t) return null;
  final net = g - t;

  final rawCut = deduction.trim();
  double? cut;
  if (rawCut.isNotEmpty) {
    cut = double.tryParse(rawCut);
    if (cut == null || cut < 0 || cut > net + 1e-9) return null;
  }

  final gradingRows = <Map<String, Object?>>[];
  double gradingSum = 0;
  for (final entry in grading.entries) {
    final rawKg = entry.value.kg.trim();
    if (rawKg.isEmpty) continue;
    if (!gradingReasons.contains(entry.key)) return null;
    final kg = double.tryParse(rawKg);
    if (kg == null || kg <= 0) return null;
    final rawPct = entry.value.percent.trim();
    double? pct;
    if (rawPct.isNotEmpty) {
      pct = double.tryParse(rawPct);
      if (pct == null || pct <= 0 || pct > 100) return null;
    }
    gradingSum += kg;
    gradingRows.add({
      'reason': entry.key,
      'kg': kg,
      'percent': ?pct,
    });
  }
  if (gradingRows.isNotEmpty) {
    if (cut == null || (gradingSum - cut).abs() > 0.0005) return null;
  }

  return {
    'id': id,
    'loadId': loadId,
    'millId': millId,
    'ticketNo': cleanNo,
    'grossKg': g,
    'tareKg': t,
    'deductionKg': ?cut,
    'weighedAt': weighedAt.toUtc().toIso8601String(),
    if (gradingRows.isNotEmpty) 'grading': gradingRows,
  };
}

/// Cached open loads plus loads still in the queue, minus loads with a queued ticket.
List<OpenLoad> openLoads(List<Map<String, Object?>> cached, List<SyncRecord> queued) {
  final ticketed = <String>{};
  final result = <String, OpenLoad>{};

  for (final r in queued) {
    if (r.recordType == 'mill_ticket' && r.syncStatus != 'conflict') {
      final body = r.payload['body'] as Map? ?? const {};
      final loadId = body['loadId'] as String?;
      if (loadId != null) ticketed.add(loadId);
    }
  }

  for (final c in cached) {
    final rootId = (c['rootId'] ?? c['id']) as String?;
    final id = c['id'] as String?;
    if (id == null || rootId == null) continue;
    if (ticketed.contains(id) || ticketed.contains(rootId)) continue;
    result[rootId] = OpenLoad(
      id: id,
      rootId: rootId,
      plate: (c['plate'] ?? '') as String,
      driverName: (c['driverName'] ?? '') as String,
      loadedAt: (c['loadedAt'] ?? '') as String,
    );
  }

  for (final r in queued) {
    if (r.recordType == 'truck_load' && r.syncStatus != 'conflict') {
      final body = r.payload['body'] as Map? ?? const {};
      final id = body['id'] as String?;
      if (id == null || ticketed.contains(id)) continue;
      result[id] = OpenLoad(
        id: id,
        rootId: id,
        plate: (body['plate'] ?? '') as String,
        driverName: (body['driverName'] ?? '') as String,
        loadedAt: (body['loadedAt'] ?? '') as String,
      );
    }
  }

  return result.values.toList();
}
