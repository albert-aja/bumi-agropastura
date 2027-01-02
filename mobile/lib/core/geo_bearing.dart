import 'dart:math' as math;

/// Pure offline distance, compass bearing, and external maps handoff helpers
/// for routing field workers to pinned stationary devices or last-known tracker fixes.
/// Preserves zero-vs-missing integrity: null inputs return null (never 0, 0).
class GeoBearing {
  GeoBearing._();

  static const double _earthRadiusM = 6371000.0;
  static const List<String> _compass = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'];

  static double _rad(double deg) => deg * math.pi / 180.0;
  static double _deg(double rad) => rad * 180.0 / math.pi;

  static bool _isValidCoord(double? lat, double? lon) {
    return lat != null &&
        lon != null &&
        lat.isFinite &&
        lon.isFinite &&
        lat >= -90.0 &&
        lat <= 90.0 &&
        lon >= -180.0 &&
        lon <= 180.0;
  }

  /// Haversine surface distance in meters, or null when either coordinate is missing/invalid.
  static double? distanceMeters({
    required double? fromLat,
    required double? fromLon,
    required double? toLat,
    required double? toLon,
  }) {
    if (!_isValidCoord(fromLat, fromLon) || !_isValidCoord(toLat, toLon)) {
      return null;
    }
    final dLat = _rad(toLat! - fromLat!);
    final dLon = _rad(toLon! - fromLon!);
    final rLat1 = _rad(fromLat);
    final rLat2 = _rad(toLat);
    final a = math.sin(dLat / 2) * math.sin(dLat / 2) +
        math.cos(rLat1) * math.cos(rLat2) * math.sin(dLon / 2) * math.sin(dLon / 2);
    return 2.0 * _earthRadiusM * math.asin(math.min(1.0, math.sqrt(a)));
  }

  /// Initial forward azimuth in degrees [0, 360), or null when either coordinate is missing/invalid.
  static double? initialBearingDeg({
    required double? fromLat,
    required double? fromLon,
    required double? toLat,
    required double? toLon,
  }) {
    if (!_isValidCoord(fromLat, fromLon) || !_isValidCoord(toLat, toLon)) {
      return null;
    }
    final rLat1 = _rad(fromLat!);
    final rLat2 = _rad(toLat!);
    final dLon = _rad(toLon! - fromLon!);
    final y = math.sin(dLon) * math.cos(rLat2);
    final x = math.cos(rLat1) * math.sin(rLat2) -
        math.sin(rLat1) * math.cos(rLat2) * math.cos(dLon);
    final raw = _deg(math.atan2(y, x));
    return (raw + 360.0) % 360.0;
  }

  /// Maps bearing in degrees to 8-point cardinal label, or '—' when null.
  static String compassLabel(double? bearingDeg) {
    if (bearingDeg == null || !bearingDeg.isFinite) return '—';
    final normalized = (bearingDeg % 360.0 + 360.0) % 360.0;
    final idx = ((normalized + 22.5) ~/ 45.0) % 8;
    return _compass[idx];
  }

  /// Formats distance cleanly for field display ('420 m' / '1.3 km' / '—').
  static String formatDistance(double? meters) {
    if (meters == null || !meters.isFinite || meters < 0) return '—';
    if (meters < 1000) return '${meters.round()} m';
    return '${(meters / 1000).toStringAsFixed(1)} km';
  }

  /// Returns an external maps handoff URL, or null when coordinates are missing/invalid.
  static String? externalMapsUrl({required double? lat, required double? lon}) {
    if (!_isValidCoord(lat, lon)) return null;
    return 'https://www.google.com/maps?q=${lat!.toStringAsFixed(6)},${lon!.toStringAsFixed(6)}';
  }
}
