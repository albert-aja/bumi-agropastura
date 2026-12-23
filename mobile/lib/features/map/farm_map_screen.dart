import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:maplibre_gl/maplibre_gl.dart';

import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import 'farm_geo.dart';

/// A plain background with no tiles, so the map needs no connection at all.
const _blankStyle =
    '{"version":8,"sources":{},"layers":[{"id":"bg","type":"background",'
    '"paint":{"background-color":"#F1F5F9"}}]}';

/// Farm boundaries, blocks, zones and assets drawn from the cached GeoJSON.
class FarmMapScreen extends ConsumerStatefulWidget {
  const FarmMapScreen({super.key});

  @override
  ConsumerState<FarmMapScreen> createState() => _FarmMapScreenState();
}

class _FarmMapScreenState extends ConsumerState<FarmMapScreen> {
  static const _layers = ['farm-fill', 'farm-line', 'farm-point'];
  MapLibreMapController? _map;

  static const _color = [
    'match',
    ['get', 'subjectType'],
    'farm', '#64748B',
    'block', '#B45309',
    'zone', '#15803D',
    '#1D4ED8',
  ];

  Future<void> _draw(Map<String, Object?> features) async {
    final map = _map!;
    await map.addGeoJsonSource('farm', Map<String, dynamic>.from(features));
    await map.addFillLayer(
      'farm',
      'farm-fill',
      const FillLayerProperties(fillColor: _color, fillOpacity: 0.2),
      filter: ['==', ['geometry-type'], 'Polygon'],
    );
    await map.addLineLayer(
      'farm',
      'farm-line',
      const LineLayerProperties(lineColor: _color, lineWidth: 2),
    );
    await map.addCircleLayer(
      'farm',
      'farm-point',
      const CircleLayerProperties(circleColor: _color, circleRadius: 6),
      filter: ['==', ['geometry-type'], 'Point'],
    );
    final b = geoBounds(features);
    if (b == null) return;
    await map.moveCamera(CameraUpdate.newLatLngBounds(
      LatLngBounds(
        southwest: LatLng(b.south, b.west),
        northeast: LatLng(b.north, b.east),
      ),
      left: 24,
      top: 24,
      right: 24,
      bottom: 24,
    ));
  }

  Future<void> _describe(Point<double> point) async {
    final hits = await _map!.queryRenderedFeatures(point, _layers, null);
    if (hits.isEmpty || !mounted) return;
    final props = Map<String, dynamic>.from((hits.first as Map)['properties'] as Map);
    final area = props['areaM2'] as num?;
    final l10n = AppLocalizations.of(context)!;
    showModalBottomSheet<void>(
      context: context,
      builder: (_) => ListTile(
        minVerticalPadding: 20,
        title: Text('${props['name'] ?? props['code'] ?? ''}'),
        subtitle: Text([
          if (props['code'] != null) '${props['code']}',
          if (area != null) l10n.mapArea((area / 10000).toStringAsFixed(2)),
        ].join(' · ')),
      ),
    );
  }

  Future<void> _locate() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    final fix = await ref.read(gpsReaderProvider)();
    if (!mounted) return;
    if (fix == null) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.reportLocationFailed)));
      return;
    }
    final here = LatLng(fix.latitude, fix.longitude);
    await _map?.clearCircles();
    await _map?.addCircle(CircleOptions(
      geometry: here,
      circleColor: '#DC2626',
      circleRadius: 8,
      circleStrokeColor: '#FFFFFF',
      circleStrokeWidth: 2,
    ));
    await _map?.animateCamera(CameraUpdate.newLatLng(here));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final features = ref.watch(fieldWorkProvider.select((s) => s.mapFeatures));

    return Scaffold(
      appBar: AppBar(title: Text(l10n.actionFarmMap)),
      floatingActionButton: features == null
          ? null
          : FloatingActionButton.extended(
              onPressed: _locate,
              icon: const Icon(Icons.my_location),
              label: Text(l10n.mapMyLocation),
            ),
      body: features == null || geoBounds(features) == null
          ? Center(child: Padding(padding: const EdgeInsets.all(24), child: Text(l10n.mapEmpty)))
          : MapLibreMap(
              styleString: _blankStyle,
              initialCameraPosition: const CameraPosition(target: LatLng(0, 0), zoom: 1),
              onMapCreated: (c) => _map = c,
              onStyleLoadedCallback: () => _draw(features),
              onMapClick: (point, _) => _describe(point),
            ),
    );
  }
}
