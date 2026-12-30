import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/map/work_pins.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:flutter_test/flutter_test.dart';

List<List<num>> _ring(List<(num, num)> points) => [
  for (final (x, y) in points) [x, y],
  [points.first.$1, points.first.$2],
];

Map<String, Object?> _polygon(List<List<List<num>>> rings) => {'type': 'Polygon', 'coordinates': rings};

final _square = _polygon([_ring([(0, 0), (10, 0), (10, 10), (0, 10)])]);

/// An L: the middle of its bounding box is outside it.
const _lShape = [(0, 0), (10, 0), (10, 2), (2, 2), (2, 10), (0, 10)];

bool _inRing(double x, double y, List<List<num>> ring) {
  var inside = false;
  for (var i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    final a = ring[i], b = ring[j];
    if ((a[1] > y) != (b[1] > y) &&
        x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) {
      inside = !inside;
    }
  }
  return inside;
}

Map<String, Object?> _features(Map<String, Map<String, Object?>?> zones) => {
  'type': 'FeatureCollection',
  'features': [
    for (final MapEntry(:key, :value) in zones.entries)
      {
        'type': 'Feature',
        'properties': {'subjectType': 'zone', 'subjectId': key, 'name': 'Zone $key'},
        'geometry': value,
      },
  ],
};

AlertItem _alert(String id, {String? zone = 'z1', String severity = 'WARNING', String status = 'OPEN'}) =>
    AlertItem(id: id, zoneId: zone, code: 'X', severity: severity, status: status, message: id);

WorkOrder _order(String id, {String? zone = 'z1', String status = 'assigned', String? to}) =>
    WorkOrder(id: id, title: id, status: status, zoneId: zone, assignedTo: to);

({List<WorkPin> pins, int withoutPlace}) _build({
  List<AlertItem> alerts = const [],
  List<WorkOrder> orders = const [],
  Map<String, Map<String, Object?>?>? zones,
  bool seesAll = false,
}) => buildWorkPins(
  features: _features(zones ?? {'z1': _square}),
  alerts: alerts,
  orders: orders,
  userId: 'me',
  seesAll: seesAll,
);

void main() {
  group('pointInside', () {
    test('a square gives its middle', () {
      final p = pointInside(_square)!;

      expect(p.lon, closeTo(5, 1e-9));
      expect(p.lat, closeTo(5, 1e-9));
    });

    test('an L shape gives a point inside it', () {
      final ring = _ring(_lShape);

      final p = pointInside(_polygon([ring]))!;

      expect(_inRing(p.lon, p.lat, ring), isTrue);
    });

    test('a ring gives a point outside the hole', () {
      final outer = _ring([(0, 0), (10, 0), (10, 10), (0, 10)]);
      final hole = _ring([(2, 2), (8, 2), (8, 8), (2, 8)]);

      final p = pointInside(_polygon([outer, hole]))!;

      expect(_inRing(p.lon, p.lat, outer), isTrue);
      expect(_inRing(p.lon, p.lat, hole), isFalse);
    });

    test('a multipolygon uses its largest part', () {
      final p = pointInside({
        'type': 'MultiPolygon',
        'coordinates': [
          [_ring([(100, 0), (101, 0), (101, 1), (100, 1)])],
          [_ring([(0, 0), (10, 0), (10, 10), (0, 10)])],
        ],
      })!;

      expect(p.lon, closeTo(5, 1e-9));
    });

    test('missing geometry gives null', () {
      expect(pointInside(const {}), isNull);
      expect(pointInside(const {'type': 'Polygon', 'coordinates': []}), isNull);
    });
  });

  group('buildWorkPins', () {
    test('one pin per zone, coloured by the worst item', () {
      final result = _build(
        alerts: [_alert('a'), _alert('b', severity: 'CRITICAL')],
        orders: [_order('o')],
      );

      final pin = result.pins.single;
      expect(pin.tone, 'critical');
      expect(pin.count, 3);
      expect(pin.zoneName, 'Zone z1');
    });

    test('closed orders and resolved alerts are left out', () {
      final result = _build(
        alerts: [_alert('a', status: 'RESOLVED')],
        orders: [_order('done', status: 'completed'), _order('off', status: 'cancelled')],
      );

      expect(result.pins, isEmpty);
      expect(result.withoutPlace, 0);
    });

    test("a field operator does not see another person's order", () {
      final orders = [_order('mine', to: 'me'), _order('theirs', to: 'you'), _order('free')];

      expect(_build(orders: orders).pins.single.count, 2);
      expect(_build(orders: orders, seesAll: true).pins.single.count, 3);
    });

    test('items with no zone or no shape are counted', () {
      final result = _build(
        zones: {'z1': _square, 'z2': null},
        alerts: [_alert('farm-wide', zone: null)],
        orders: [_order('shapeless', zone: 'z2')],
      );

      expect(result.pins, isEmpty);
      expect(result.withoutPlace, 2);
    });

    test('ten items use the 9plus icon', () {
      final nine = _build(orders: [for (var i = 0; i < 9; i++) _order('$i')]);
      final ten = _build(orders: [for (var i = 0; i < 10; i++) _order('$i')]);

      expect(pinIcon(nine.pins.single), 'pin-work-9');
      expect(pinIcon(ten.pins.single), 'pin-work-9plus');
    });

    test('pins become points that carry their zone and icon', () {
      final geo = workPinGeoJson(_build(alerts: [_alert('a')]).pins);

      final feature = (geo['features']! as List).single as Map;
      expect(feature['geometry'], {'type': 'Point', 'coordinates': [5.0, 5.0]});
      expect(feature['properties'], {'zoneId': 'z1', 'icon': 'pin-warning-1'});
    });
  });
}
