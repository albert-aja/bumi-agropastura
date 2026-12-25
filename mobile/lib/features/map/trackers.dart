import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../farm_context/farm_context_provider.dart';

/// One GPS fix.
class Fix {
  const Fix({required this.ts, required this.lat, required this.lon});

  factory Fix.fromJson(Map<String, Object?> json) => Fix(
    ts: json['ts']! as String,
    lat: (json['lat']! as num).toDouble(),
    lon: (json['lon']! as num).toDouble(),
  );

  final String ts;
  final double lat;
  final double lon;
}

/// An animal collar or tractor tracker; [latest] is null until it has sent a fix.
class Tracker {
  const Tracker({
    required this.deviceId,
    required this.kind,
    required this.label,
    this.latest,
    this.batteryV,
    this.stale = false,
    this.outside = false,
  });

  factory Tracker.fromJson(Map<String, Object?> json) => Tracker(
    deviceId: json['deviceId']! as String,
    kind: json['kind']! as String,
    label: json['label'] as String? ?? '—',
    latest: json['latest'] == null
        ? null
        : Fix.fromJson(Map<String, Object?>.from(json['latest']! as Map)),
    batteryV: (json['batteryV'] as num?)?.toDouble(),
    stale: json['stale'] == true,
    outside: json['outside'] == true,
  );

  final String deviceId;

  /// `animal` or `tractor`.
  final String kind;
  final String label;
  final Fix? latest;
  final double? batteryV;
  final bool stale;
  final bool outside;
}

enum TrackerState { outside, stale, ok }

TrackerState trackerState(Tracker t) => t.outside
    ? TrackerState.outside
    : t.stale
    ? TrackerState.stale
    : TrackerState.ok;

Map<String, Object?> trackerGeoJson(List<Tracker> trackers) => {
  'type': 'FeatureCollection',
  'features': [
    for (final t in trackers)
      if (t.latest != null)
        {
          'type': 'Feature',
          'properties': {
            'deviceId': t.deviceId,
            'icon': 'tracker-${t.kind}',
            'state': trackerState(t).name,
          },
          'geometry': {
            'type': 'Point',
            'coordinates': [t.latest!.lon, t.latest!.lat],
          },
        },
  ],
};

/// Today's path of one tracker; a single fix is no line.
Map<String, Object?> trailGeoJson(List<Fix> fixes) => {
  'type': 'FeatureCollection',
  'features': [
    if (fixes.length > 1)
      {
        'type': 'Feature',
        'properties': <String, Object?>{},
        'geometry': {
          'type': 'LineString',
          'coordinates': [
            for (final f in fixes) [f.lon, f.lat],
          ],
        },
      },
  ],
};

/// Live positions. Online only: a stored position would look like a current one.
abstract class TrackerSource {
  Future<List<Tracker>> load(String farmId);
  Future<List<Fix>> track(String farmId, String deviceId);
}

class _ApiTrackerSource implements TrackerSource {
  _ApiTrackerSource(this._ref);
  final Ref _ref;

  @override
  Future<List<Tracker>> load(String farmId) async {
    final controller = _ref.read(sessionControllerProvider.notifier);
    await controller.ensureFreshToken();
    final rows = await controller.apiClient.positions(farmId);
    return rows.map(Tracker.fromJson).toList();
  }

  @override
  Future<List<Fix>> track(String farmId, String deviceId) async {
    final rows = await _ref
        .read(sessionControllerProvider.notifier)
        .apiClient
        .track(farmId, deviceId);
    return rows.map(Fix.fromJson).toList();
  }
}

final trackerSourceProvider = Provider<TrackerSource>(_ApiTrackerSource.new);
