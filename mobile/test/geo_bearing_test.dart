import 'package:flutter_test/flutter_test.dart';
import 'package:bumi_mobile/core/geo_bearing.dart';

void main() {
  group('GeoBearing', () {
    test('returns null and em-dash when coordinates are missing or invalid', () {
      expect(
        GeoBearing.distanceMeters(fromLat: null, fromLon: 106.8, toLat: -6.2, toLon: 106.8),
        isNull,
      );
      expect(
        GeoBearing.initialBearingDeg(fromLat: -6.2, fromLon: 106.8, toLat: -95.0, toLon: 106.8),
        isNull,
      );
      expect(GeoBearing.compassLabel(null), '—');
      expect(GeoBearing.formatDistance(null), '—');
      expect(GeoBearing.externalMapsUrl(lat: null, lon: 106.8), isNull);
    });

    test('computes cardinal bearings and reasonable distance', () {
      final northDist = GeoBearing.distanceMeters(
        fromLat: -6.2000,
        fromLon: 106.8000,
        toLat: -6.1900,
        toLon: 106.8000,
      );
      expect(northDist, isNotNull);
      expect(northDist!, closeTo(1112, 10));

      final northBearing = GeoBearing.initialBearingDeg(
        fromLat: -6.2000,
        fromLon: 106.8000,
        toLat: -6.1900,
        toLon: 106.8000,
      );
      expect(GeoBearing.compassLabel(northBearing), 'N');

      final eastBearing = GeoBearing.initialBearingDeg(
        fromLat: -6.2000,
        fromLon: 106.8000,
        toLat: -6.2000,
        toLon: 106.8100,
      );
      expect(GeoBearing.compassLabel(eastBearing), 'E');

      expect(GeoBearing.formatDistance(420.4), '420 m');
      expect(GeoBearing.formatDistance(1350), '1.4 km');
      expect(
        GeoBearing.externalMapsUrl(lat: -6.2, lon: 106.8),
        'https://www.google.com/maps?q=-6.200000,106.800000',
      );
    });
  });
}
