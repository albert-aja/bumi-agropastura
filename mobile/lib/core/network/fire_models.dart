import 'dart:math' as math;

/// Fire watch summary as cached from the last sync.
class FireHotspot {
  const FireHotspot({
    required this.acquiredAt,
    required this.distanceKm,
    required this.bearing,
    required this.confidence,
  });

  final DateTime acquiredAt;
  final double distanceKm;
  final String bearing;
  final String confidence;

  factory FireHotspot.fromJson(Map<String, Object?> j) => FireHotspot(
    acquiredAt: DateTime.parse(j['acquiredAt']! as String),
    distanceKm: (j['distanceKm']! as num).toDouble(),
    bearing: j['bearing']! as String,
    confidence: j['confidence']! as String,
  );
}

class FireWeather {
  const FireWeather({
    required this.date,
    required this.fwi,
    required this.ffmc,
    required this.dmc,
    required this.dc,
    required this.isi,
    required this.bui,
    required this.tempC,
    required this.rhPct,
    required this.windKmh,
    required this.rain24Mm,
    required this.settling,
  });

  final String date;
  final double fwi;
  final double ffmc;
  final double dmc;
  final double dc;
  final double isi;
  final double bui;
  final double tempC;
  final double rhPct;
  final double windKmh;
  final double rain24Mm;
  final bool settling;

  factory FireWeather.fromJson(Map<String, Object?> j) => FireWeather(
    date: j['date']! as String,
    fwi: (j['fwi']! as num).toDouble(),
    ffmc: (j['ffmc'] as num?)?.toDouble() ?? 0,
    dmc: (j['dmc'] as num?)?.toDouble() ?? 0,
    dc: (j['dc'] as num?)?.toDouble() ?? 0,
    isi: (j['isi'] as num?)?.toDouble() ?? 0,
    bui: (j['bui'] as num?)?.toDouble() ?? 0,
    tempC: (j['tempC'] as num?)?.toDouble() ?? 0,
    rhPct: (j['rhPct'] as num?)?.toDouble() ?? 0,
    windKmh: (j['windKmh'] as num?)?.toDouble() ?? 0,
    rain24Mm: (j['rain24Mm'] as num?)?.toDouble() ?? 0,
    settling: j['settling'] == true,
  );
}

class FireSummary {
  const FireSummary({
    required this.dryDays,
    required this.atLeast,
    required this.level,
    required this.hasCoordinates,
    required this.hotspotsConfigured,
    required this.hotspots,
    this.lastFetchedAt,
    this.lastStatus,
    this.fireWeather,
  });

  final int dryDays;
  final bool atLeast;

  /// normal, watch, high or unknown.
  final String level;
  final bool hasCoordinates;
  final bool hotspotsConfigured;
  final DateTime? lastFetchedAt;
  final String? lastStatus;
  final List<FireHotspot> hotspots;
  final FireWeather? fireWeather;

  factory FireSummary.fromJson(Map<String, Object?> j) {
    final fw = j['fireWeather'];
    return FireSummary(
      dryDays: (j['dryDays'] as num?)?.toInt() ?? 0,
      atLeast: j['atLeast'] == true,
      level: j['level'] as String? ?? 'unknown',
      hasCoordinates: j['hasCoordinates'] == true,
      hotspotsConfigured: j['hotspotsConfigured'] == true,
      lastFetchedAt: DateTime.tryParse(j['lastFetchedAt'] as String? ?? ''),
      lastStatus: j['lastStatus'] as String?,
      hotspots: [
        for (final h in j['hotspots'] as List<Object?>? ?? const [])
          FireHotspot.fromJson(Map<String, Object?>.from(h! as Map)),
      ],
      fireWeather: fw is Map ? FireWeather.fromJson(Map<String, Object?>.from(fw)) : null,
    );
  }
}

class PatrolPointVisit {
  const PatrolPointVisit({
    required this.pointId,
    required this.name,
    required this.lat,
    required this.lon,
    required this.radiusM,
    this.visitedAt,
    this.proven = false,
    this.lastVisitedAt,
  });

  final String pointId;
  final String name;
  final double lat;
  final double lon;
  final int radiusM;
  final DateTime? visitedAt;
  final bool proven;
  final DateTime? lastVisitedAt;

  factory PatrolPointVisit.fromJson(Map<String, Object?> j) => PatrolPointVisit(
    pointId: j['pointId']! as String,
    name: j['name']! as String,
    lat: (j['lat']! as num).toDouble(),
    lon: (j['lon']! as num).toDouble(),
    radiusM: (j['radiusM'] as num?)?.toInt() ?? 50,
    visitedAt: DateTime.tryParse(j['visitedAt'] as String? ?? ''),
    proven: j['proven'] == true,
    lastVisitedAt: DateTime.tryParse(j['lastVisitedAt'] as String? ?? ''),
  );

  Map<String, Object?> toJson() => {
    'pointId': pointId,
    'name': name,
    'lat': lat,
    'lon': lon,
    'radiusM': radiusM,
    'visitedAt': visitedAt?.toUtc().toIso8601String(),
    'proven': proven,
    'lastVisitedAt': lastVisitedAt?.toUtc().toIso8601String(),
  };

  PatrolPointVisit copyWith({
    DateTime? visitedAt,
    bool clearVisitedAt = false,
    bool? proven,
    DateTime? lastVisitedAt,
  }) => PatrolPointVisit(
    pointId: pointId,
    name: name,
    lat: lat,
    lon: lon,
    radiusM: radiusM,
    visitedAt: clearVisitedAt ? null : (visitedAt ?? this.visitedAt),
    proven: proven ?? this.proven,
    lastVisitedAt: lastVisitedAt ?? this.lastVisitedAt,
  );
}

class FirePointsCache {
  const FirePointsCache({required this.date, required this.visits});

  final String date;
  final List<PatrolPointVisit> visits;

  factory FirePointsCache.fromJson(Map<String, Object?> j) => FirePointsCache(
    date: j['date'] as String? ?? '',
    visits: [
      for (final v in j['visits'] as List<Object?>? ?? const [])
        PatrolPointVisit.fromJson(Map<String, Object?>.from(v! as Map)),
    ],
  );

  Map<String, Object?> toJson() => {
    'date': date,
    'visits': [for (final v in visits) v.toJson()],
  };
}

/// Converts [instant] into the YYYY-MM-DD date in the farm's timezone.
String farmLocalDate(DateTime instant, String timezone) {
  final offsetHours = switch (timezone) {
    'Asia/Jakarta' || 'Asia/Pontianak' || 'Asia/Bangkok' || 'Asia/Ho_Chi_Minh' => 7,
    'Asia/Makassar' || 'Asia/Singapore' || 'Asia/Kuala_Lumpur' || 'Asia/Manila' => 8,
    'Asia/Jayapura' || 'Asia/Tokyo' || 'Asia/Seoul' => 9,
    'UTC' || 'Etc/UTC' || 'GMT' => 0,
    _ => null,
  };
  final local = offsetHours != null ? instant.toUtc().add(Duration(hours: offsetHours)) : instant.toLocal();
  final y = local.year.toString().padLeft(4, '0');
  final m = local.month.toString().padLeft(2, '0');
  final d = local.day.toString().padLeft(2, '0');
  return '$y-$m-$d';
}

double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
  const r = 6371000.0;
  final p1 = lat1 * math.pi / 180.0;
  final p2 = lat2 * math.pi / 180.0;
  final dp = (lat2 - lat1) * math.pi / 180.0;
  final dl = (lon2 - lon1) * math.pi / 180.0;
  final a = math.pow(math.sin(dp / 2), 2) + math.cos(p1) * math.cos(p2) * math.pow(math.sin(dl / 2), 2);
  return 2 * r * math.asin(math.min(1.0, math.sqrt(a)));
}

bool isPointProven(double? distanceM, int radiusM, double? accuracyM) {
  if (distanceM == null) return false;
  final allowance = math.min(math.max(0.0, accuracyM ?? 0.0), 50.0);
  return distanceM <= radiusM + allowance;
}

/// Merges cached visits with unsynced local stops, rolling over at the farm's midnight.
List<PatrolPointVisit> mergePointVisits({
  required FirePointsCache cache,
  required List<Map<String, Object?>> pendingStopBodies,
  required DateTime now,
  required String timezone,
  double? gpsLat,
  double? gpsLon,
}) {
  final today = farmLocalDate(now, timezone);
  final rolledOver = cache.date != today;
  final byId = <String, PatrolPointVisit>{};
  for (final v in cache.visits) {
    if (rolledOver) {
      final latest = (v.visitedAt != null && (v.lastVisitedAt == null || v.visitedAt!.isAfter(v.lastVisitedAt!)))
          ? v.visitedAt
          : v.lastVisitedAt;
      byId[v.pointId] = v.copyWith(clearVisitedAt: true, proven: false, lastVisitedAt: latest);
    } else {
      byId[v.pointId] = v;
    }
  }

  for (final body in pendingStopBodies) {
    final pid = body['pointId'];
    final atRaw = body['at'];
    if (pid is! String || atRaw is! String) continue;
    final point = byId[pid];
    if (point == null) continue;
    final at = DateTime.tryParse(atRaw);
    if (at == null || farmLocalDate(at, timezone) != today) continue;
    final lat = (body['lat'] as num?)?.toDouble();
    final lon = (body['lon'] as num?)?.toDouble();
    final acc = (body['accuracyM'] as num?)?.toDouble();
    final distM = (lat != null && lon != null) ? distanceMeters(lat, lon, point.lat, point.lon) : null;
    final stopProven = isPointProven(distM, point.radiusM, acc);
    byId[pid] = point.copyWith(
      visitedAt: point.visitedAt ?? at,
      proven: point.proven || stopProven,
      lastVisitedAt: (point.lastVisitedAt == null || at.isAfter(point.lastVisitedAt!)) ? at : point.lastVisitedAt,
    );
  }

  final out = byId.values.toList();
  out.sort((a, b) {
    final av = a.visitedAt != null ? 1 : 0;
    final bv = b.visitedAt != null ? 1 : 0;
    if (av != bv) return av.compareTo(bv);
    if (gpsLat != null && gpsLon != null) {
      final da = distanceMeters(gpsLat, gpsLon, a.lat, a.lon);
      final db = distanceMeters(gpsLat, gpsLon, b.lat, b.lon);
      final cmp = da.compareTo(db);
      if (cmp != 0) return cmp;
    }
    return a.name.toLowerCase().compareTo(b.name.toLowerCase());
  });
  return out;
}

/// Returns the nearest point whose radius contains the GPS fix, or null.
String? nearestPointWithinRadius(List<PatrolPointVisit> points, double? gpsLat, double? gpsLon) {
  if (gpsLat == null || gpsLon == null) return null;
  String? bestId;
  double bestDist = double.infinity;
  for (final p in points) {
    final d = distanceMeters(gpsLat, gpsLon, p.lat, p.lon);
    if (d <= p.radiusM && d < bestDist) {
      bestDist = d;
      bestId = p.pointId;
    }
  }
  return bestId;
}
