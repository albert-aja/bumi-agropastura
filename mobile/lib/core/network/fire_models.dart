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

  factory FireSummary.fromJson(Map<String, Object?> j) => FireSummary(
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
  );
}
