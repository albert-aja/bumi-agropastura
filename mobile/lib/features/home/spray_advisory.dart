import '../../core/network/weather_models.dart';

/// PLACEHOLDER thresholds, pending agronomist confirmation. They are advisory
/// guidance only, never a diagnosis and never a control signal.
abstract final class SprayLimits {
  /// Max daily or hourly wind at or above this drifts spray off target.
  static const double windKmh = 15.0;

  /// Total rain in the wash-off window (or daily fallback) at or above this
  /// can wash off a fresh application.
  static const double washOffMm = 1.0;

  /// Rain probability at or above this can wash off a fresh application.
  static const int washOffProbPct = 60;

  /// A "good window" needs rain chance below this.
  static const int goodProbPct = 40;

  /// Sub-6-hour wash-off and drift look-ahead when hourly slots are available.
  static const int washOffWindowHours = 6;
}

enum SprayFlag { good, wind, rain }

enum SprayBasis { hourly6h, daily }

class SprayAdvisoryResult {
  const SprayAdvisoryResult({required this.flags, required this.basis});

  final List<SprayFlag> flags;
  final SprayBasis basis;
}

bool _isRainyDay(WeatherDay d) =>
    (d.rainMm != null && d.rainMm! >= SprayLimits.washOffMm) ||
    (d.rainProbPct != null && d.rainProbPct! >= SprayLimits.washOffProbPct);

String _nextDayIso(String date) {
  final parts = date.split('-');
  final next = DateTime.utc(
    int.parse(parts[0]),
    int.parse(parts[1]),
    int.parse(parts[2]),
  ).add(const Duration(days: 1));
  return '${next.year.toString().padLeft(4, '0')}-'
      '${next.month.toString().padLeft(2, '0')}-'
      '${next.day.toString().padLeft(2, '0')}';
}

/// Evaluates spray and fertilizer timing badges from cached forecasts.
/// Prefers the next 6 exact UTC hourly slots starting at [now]'s hour
/// ([SprayBasis.hourly6h]). When no slot matches, falls back to farm-local
/// today and tomorrow ([SprayBasis.daily]). Missing values are never treated as
/// calm or dry, so a gap can only withhold [SprayFlag.good].
SprayAdvisoryResult evaluateSprayAdvisory({
  required List<WeatherDay> days,
  List<WeatherHour> hours = const [],
  required String todayDate,
  required DateTime now,
}) {
  if (hours.isNotEmpty) {
    final nowUtc = now.toUtc();
    final startHour = DateTime.utc(
      nowUtc.year,
      nowUtc.month,
      nowUtc.day,
      nowUtc.hour,
    );
    final byMs = <int, WeatherHour>{
      for (final h in hours) h.time.toUtc().millisecondsSinceEpoch: h,
    };
    final matched = <WeatherHour>[];
    for (var k = 0; k < SprayLimits.washOffWindowHours; k++) {
      final slot = byMs[startHour.add(Duration(hours: k)).millisecondsSinceEpoch];
      if (slot != null) matched.add(slot);
    }
    if (matched.isNotEmpty) {
      final flags = <SprayFlag>[];
      final windy = matched.any(
        (h) => h.windKmh != null && h.windKmh! >= SprayLimits.windKmh,
      );
      double? rainSum;
      for (final h in matched) {
        if (h.rainMm != null) rainSum = (rainSum ?? 0) + h.rainMm!;
      }
      final probWashOff = matched.any(
        (h) => h.rainProbPct != null && h.rainProbPct! >= SprayLimits.washOffProbPct,
      );
      final washOff =
          (rainSum != null && rainSum >= SprayLimits.washOffMm) || probWashOff;
      if (windy) flags.add(SprayFlag.wind);
      if (washOff) flags.add(SprayFlag.rain);
      final complete =
          matched.length == SprayLimits.washOffWindowHours &&
          matched.every(
            (h) => h.windKmh != null && h.rainMm != null && h.rainProbPct != null,
          );
      final calmAndDry =
          complete &&
          !windy &&
          !washOff &&
          matched.every((h) => h.rainProbPct! < SprayLimits.goodProbPct);
      if (calmAndDry) flags.add(SprayFlag.good);
      return SprayAdvisoryResult(flags: flags, basis: SprayBasis.hourly6h);
    }
  }

  WeatherDay? today;
  WeatherDay? tomorrow;
  final tomorrowDate = _nextDayIso(todayDate);
  for (final d in days) {
    if (d.date == todayDate) today = d;
    if (d.date == tomorrowDate) tomorrow = d;
  }
  if (today == null) {
    return const SprayAdvisoryResult(flags: [], basis: SprayBasis.daily);
  }
  final flags = <SprayFlag>[];
  final windy = today.windMaxKmh != null && today.windMaxKmh! >= SprayLimits.windKmh;
  final washOff = _isRainyDay(today) || (tomorrow != null && _isRainyDay(tomorrow));
  if (windy) flags.add(SprayFlag.wind);
  if (washOff) flags.add(SprayFlag.rain);
  final complete =
      today.windMaxKmh != null &&
      today.rainMm != null &&
      today.rainProbPct != null &&
      tomorrow != null &&
      tomorrow.rainMm != null &&
      tomorrow.rainProbPct != null;
  final calmAndDry =
      complete &&
      !windy &&
      !washOff &&
      today.rainProbPct! < SprayLimits.goodProbPct &&
      tomorrow.rainProbPct! < SprayLimits.goodProbPct;
  if (calmAndDry) flags.add(SprayFlag.good);
  return SprayAdvisoryResult(flags: flags, basis: SprayBasis.daily);
}
