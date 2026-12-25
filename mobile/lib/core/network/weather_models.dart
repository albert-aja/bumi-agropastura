/// One forecast day. A value the provider did not send stays null, never 0.
class WeatherDay {
  const WeatherDay({
    required this.date,
    this.rainMm,
    this.rainProbPct,
    this.tempMaxC,
    this.tempMinC,
    this.weatherCode,
  });

  /// Farm-local calendar day, `yyyy-MM-dd`.
  final String date;
  final double? rainMm;
  final int? rainProbPct;
  final double? tempMaxC;
  final double? tempMinC;
  final int? weatherCode;

  factory WeatherDay.fromJson(Map<String, Object?> j) => WeatherDay(
    date: j['date']! as String,
    rainMm: (j['rainMm'] as num?)?.toDouble(),
    rainProbPct: (j['rainProbPct'] as num?)?.toInt(),
    tempMaxC: (j['tempMaxC'] as num?)?.toDouble(),
    tempMinC: (j['tempMinC'] as num?)?.toDouble(),
    weatherCode: (j['weatherCode'] as num?)?.toInt(),
  );
}

/// The last forecast pulled for one farm, readable offline.
class WeatherCache {
  const WeatherCache({
    required this.farmId,
    required this.hasCoordinates,
    required this.days,
    required this.syncedAt,
  });

  final String farmId;
  final bool hasCoordinates;
  final List<WeatherDay> days;
  final DateTime syncedAt;

  factory WeatherCache.fromResponse(String farmId, Map<String, Object?> json, DateTime syncedAt) => WeatherCache(
    farmId: farmId,
    hasCoordinates: json['hasCoordinates'] == true,
    days: ((json['days'] as List<Object?>?) ?? const [])
        .map((d) => WeatherDay.fromJson(Map<String, Object?>.from(d! as Map)))
        .toList(),
    syncedAt: syncedAt,
  );
}
