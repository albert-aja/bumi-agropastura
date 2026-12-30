import '../../core/network/api_models.dart';
import '../work/work_models.dart';

typedef _Point = ({double x, double y});
typedef _Ring = List<_Point>;

_Ring _ring(Object? coordinates) => [
  for (final c in coordinates is List ? coordinates : const [])
    if (c is List && c.length >= 2 && c[0] is num && c[1] is num)
      (x: (c[0] as num).toDouble(), y: (c[1] as num).toDouble()),
];

/// Signed area and centroid of a ring.
({double area, double x, double y}) _measure(_Ring ring) {
  var twice = 0.0, x = 0.0, y = 0.0;
  // worked from the first point: field coordinates are large next to the size of a field
  final o = ring.first;
  for (var i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    final ax = ring[j].x - o.x, ay = ring[j].y - o.y;
    final bx = ring[i].x - o.x, by = ring[i].y - o.y;
    final cross = ax * by - bx * ay;
    twice += cross;
    x += (ax + bx) * cross;
    y += (ay + by) * cross;
  }
  if (twice == 0) return (area: 0, x: o.x, y: o.y);
  return (area: twice / 2, x: o.x + x / (3 * twice), y: o.y + y / (3 * twice));
}

/// Where the edges of [rings] cross the horizontal line at [y], west to east.
List<double> _crossings(List<_Ring> rings, double y) => [
  for (final ring in rings)
    for (var i = 0, j = ring.length - 1; i < ring.length; j = i++)
      if ((ring[i].y > y) != (ring[j].y > y))
        (ring[j].x - ring[i].x) * (y - ring[i].y) / (ring[j].y - ring[i].y) + ring[i].x,
]..sort();

/// A point that is always inside the shape (never in a hole), so a pin lands on its own field.
/// Null when there is no shape to put it on.
({double lat, double lon})? pointInside(Map<String, Object?> geometry) {
  final coordinates = geometry['coordinates'];
  if (coordinates is! List) return null;
  if (geometry['type'] == 'Point') {
    final p = _ring([coordinates]);
    return p.isEmpty ? null : (lat: p.first.y, lon: p.first.x);
  }
  final polygons = switch (geometry['type']) {
    'Polygon' => [coordinates],
    'MultiPolygon' => coordinates,
    _ => const [],
  };
  List<_Ring>? largest;
  var size = -1.0;
  for (final polygon in polygons) {
    final rings = [
      for (final r in polygon is List ? polygon : const []) _ring(r),
    ].where((r) => r.length >= 3).toList();
    if (rings.isEmpty) continue;
    final area = _measure(rings.first).area.abs();
    if (area > size) {
      size = area;
      largest = rings;
    }
  }
  if (largest == null) return null;
  final centre = _measure(largest.first);
  // inside when an odd number of edges lie to the west: holes flip it back out
  final across = _crossings(largest, centre.y);
  if (across.where((x) => x < centre.x).length.isOdd) return (lat: centre.y, lon: centre.x);
  var lon = centre.x, width = -1.0;
  for (var i = 0; i + 1 < across.length; i += 2) {
    if (across[i + 1] - across[i] > width) {
      width = across[i + 1] - across[i];
      lon = (across[i] + across[i + 1]) / 2;
    }
  }
  return (lat: centre.y, lon: lon);
}

/// The open alerts and work orders of one zone.
class WorkPin {
  WorkPin({
    required this.zoneId,
    required this.zoneName,
    required this.lat,
    required this.lon,
    required this.alerts,
    required this.orders,
  });

  final String zoneId;
  final String zoneName;
  final double lat;
  final double lon;
  final List<AlertItem> alerts;
  final List<WorkOrder> orders;

  int get count => alerts.length + orders.length;

  /// 'critical', 'warning', or 'work' when nothing is worse than a job to do.
  String get tone => alerts.any((a) => a.severity == 'CRITICAL')
      ? 'critical'
      : alerts.any((a) => a.severity == 'WARNING')
      ? 'warning'
      : 'work';
}

/// Groups what is open by zone. Items with no zone, or whose zone has no shape, are only
/// counted: a pin in an invented place would send someone to the wrong field.
({List<WorkPin> pins, int withoutPlace}) buildWorkPins({
  required Map<String, Object?> features,
  required List<AlertItem> alerts,
  required List<WorkOrder> orders,
  required String? userId,
  required bool seesAll,
}) {
  final zones = <String, ({String name, ({double lat, double lon}) at})>{};
  for (final item in features['features'] as List<dynamic>? ?? const []) {
    final feature = item as Map;
    final props = feature['properties'] as Map? ?? const {};
    if (props['subjectType'] != 'zone') continue;
    final id = '${props['subjectId'] ?? props['id'] ?? feature['id'] ?? ''}';
    final geometry = feature['geometry'] as Map?;
    final at = geometry == null ? null : pointInside(Map<String, Object?>.from(geometry));
    if (id.isEmpty || at == null) continue;
    zones[id] = (name: '${props['name'] ?? props['code'] ?? '—'}', at: at);
  }

  final alertsByZone = <String, List<AlertItem>>{};
  final ordersByZone = <String, List<WorkOrder>>{};
  var withoutPlace = 0;
  void place<T>(Map<String, List<T>> byZone, String? zoneId, T item) {
    if (zones.containsKey(zoneId)) {
      (byZone[zoneId!] ??= []).add(item);
    } else {
      withoutPlace++;
    }
  }

  for (final alert in alerts) {
    if (alert.status != 'RESOLVED') place(alertsByZone, alert.zoneId, alert);
  }
  for (final order in orders) {
    if (order.isOpen && (seesAll || order.isMine(userId))) {
      place(ordersByZone, order.zoneId, order);
    }
  }

  return (
    pins: [
      for (final MapEntry(key: id, value: zone) in zones.entries)
        if (alertsByZone.containsKey(id) || ordersByZone.containsKey(id))
          WorkPin(
            zoneId: id,
            zoneName: zone.name,
            lat: zone.at.lat,
            lon: zone.at.lon,
            alerts: alertsByZone[id] ?? const [],
            orders: ordersByZone[id] ?? const [],
          ),
    ],
    withoutPlace: withoutPlace,
  );
}

/// The map image for a pin: its colour and how many items it stands for.
String pinIcon(WorkPin pin) => 'pin-${pin.tone}-${pin.count > 9 ? '9plus' : pin.count}';

Map<String, Object?> workPinGeoJson(List<WorkPin> pins) => {
  'type': 'FeatureCollection',
  'features': [
    for (final pin in pins)
      {
        'type': 'Feature',
        'properties': {'zoneId': pin.zoneId, 'icon': pinIcon(pin)},
        'geometry': {
          'type': 'Point',
          'coordinates': [pin.lon, pin.lat],
        },
      },
  ],
};
