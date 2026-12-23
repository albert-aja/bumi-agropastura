import 'dart:math';

/// South-west / north-east corner of every coordinate in a GeoJSON FeatureCollection.
/// Null when there is nothing to show.
({double south, double west, double north, double east})? geoBounds(Map<String, Object?> collection) {
  double? south, west, north, east;
  void walk(Object? node) {
    if (node is! List) return;
    if (node.length >= 2 && node[0] is num && node[1] is num) {
      final lon = (node[0] as num).toDouble();
      final lat = (node[1] as num).toDouble();
      south = min(south ?? lat, lat);
      north = max(north ?? lat, lat);
      west = min(west ?? lon, lon);
      east = max(east ?? lon, lon);
      return;
    }
    node.forEach(walk);
  }

  for (final feature in collection['features'] as List<dynamic>? ?? const []) {
    walk(((feature as Map)['geometry'] as Map?)?['coordinates']);
  }
  if (south == null) return null;
  return (south: south!, west: west!, north: north!, east: east!);
}
