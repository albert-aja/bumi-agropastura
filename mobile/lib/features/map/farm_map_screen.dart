import 'dart:typed_data';
import 'dart:ui' as ui;
import 'dart:convert';
import '../../core/widgets/data_as_of.dart';
import '../../core/format.dart';
import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:maplibre_gl/maplibre_gl.dart';

import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../../widgets/ui/bumi_sync_banner.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/sync_sheet.dart';
import 'farm_geo.dart';
import 'map_pack_card.dart';
import 'map_pack_store.dart';
import 'offline_map_style.dart';
import 'tracker_panel.dart';
import 'trackers.dart';
import 'work_pin_sheet.dart';
import 'work_pins.dart';

enum MapBasemap { satellite, street, topo, offline }

String _buildMapStyle(MapBasemap basemap, Color background) {
  final bgHex = AppColors.hex(background);
  if (basemap == MapBasemap.offline) {
    return jsonEncode({
      'version': 8,
      'sources': <String, Object?>{},
      'layers': [
        {
          'id': 'bg',
          'type': 'background',
          'paint': {'background-color': bgHex},
        },
      ],
    });
  }
  final (tiles, maxzoom, attribution) = switch (basemap) {
    MapBasemap.satellite => (
      'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
      18,
      'Tiles © Esri',
    ),
    MapBasemap.street => (
      'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
      19,
      '© OpenStreetMap contributors',
    ),
    MapBasemap.topo => (
      'https://tile.opentopomap.org/{z}/{x}/{y}.png',
      17,
      '© OpenStreetMap | OpenTopoMap',
    ),
    MapBasemap.offline => ('', 18, ''),
  };
  return jsonEncode({
    'version': 8,
    'sources': {
      'basemap': {
        'type': 'raster',
        'tiles': [tiles],
        'tileSize': 256,
        'maxzoom': maxzoom,
        'attribution': attribution,
      },
    },
    'layers': [
      {
        'id': 'bg',
        'type': 'background',
        'paint': {'background-color': bgHex},
      },
      {
        'id': 'basemap-raster',
        'type': 'raster',
        'source': 'basemap',
        'paint': {'raster-opacity': 1.0},
      },
    ],
  });
}

/// Full-bleed Satellite-default GIS map with floating controls & draggable zone sheet.
class FarmMapScreen extends ConsumerStatefulWidget {
  const FarmMapScreen({super.key, this.embedded = false});

  final bool embedded;

  @override
  ConsumerState<FarmMapScreen> createState() => _FarmMapScreenState();
}

class _FarmMapScreenState extends ConsumerState<FarmMapScreen> {
  static const _layers = ['farm-fill', 'farm-line', 'farm-point'];

  MapLibreMapController? _map;
  late MapBasemap _basemap;
  bool _basemapInitialized = false;
  bool _showZones = true;
  bool _showBlocks = true;
  bool _showAssets = true;
  bool _styleLoaded = false;

  String _query = '';
  Map<String, Object?>? _selectedFeature;

  bool _showTrackers = true;
  bool _showPins = true;
  bool _pinLayerAdded = false;
  final _pinImages = <String>{};
  Future<void> _pinQueue = Future.value(); // one redraw at a time
  bool _farmDrawn = false; // trackers go on top, so they wait for the farm
  bool _trackerLayersAdded = false;
  bool _addingTrackers = false;
  String? _pickedTracker;
  List<Tracker> _trackers = const [];
  List<Fix> _trail = const [];
  final _sheetController = DraggableScrollableController();

  @override
  void dispose() {
    _sheetController.dispose();
    super.dispose();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_basemapInitialized) {
      final online = ref.read(sessionControllerProvider).isOnline;
      _basemap = online ? MapBasemap.satellite : MapBasemap.offline;
      _basemapInitialized = true;
    }
  }

  String _alertStatusFor(String? subjectId, List<AlertItem> alerts) {
    if (subjectId == null) return 'ok';
    final hits = alerts.where((a) => a.zoneId == subjectId);
    if (hits.any((a) => a.severity == 'CRITICAL')) return 'critical';
    if (hits.any((a) => a.severity == 'WARNING')) return 'warning';
    return 'ok';
  }

  Map<String, Object?> _enrichFeatures(
    Map<String, Object?> raw,
    List<AlertItem> alerts,
  ) {
    final list = raw['features'] as List<dynamic>? ?? const [];
    final out = <Map<String, Object?>>[];
    for (final item in list) {
      final f = Map<String, Object?>.from(item as Map);
      final props = Map<String, Object?>.from(
        (f['properties'] as Map?) ?? const {},
      );
      final type = '${props['subjectType'] ?? ''}';
      if (type == 'zone' && !_showZones) continue;
      if (type == 'block' && !_showBlocks) continue;
      if (type != 'zone' && type != 'block' && type != 'farm' && !_showAssets) {
        continue;
      }
      final id = '${props['subjectId'] ?? props['id'] ?? f['id'] ?? ''}';
      props['alertStatus'] = _alertStatusFor(id.isEmpty ? null : id, alerts);
      f['properties'] = props;
      out.add(f);
    }
    return {'type': 'FeatureCollection', 'features': out};
  }

  static List<Object> _fillColorExpr(AppColors colors) => [
    'match',
    ['get', 'subjectType'],
    'farm',
    AppColors.hex(colors.mapFarmStroke),
    'block',
    AppColors.hex(colors.mapBlockStroke),
    [
      'match',
      ['get', 'alertStatus'],
      'critical',
      AppColors.hex(colors.critical),
      'warning',
      AppColors.hex(colors.warning),
      AppColors.hex(colors.mapZoneFill),
    ],
  ];

  static List<Object> _lineColorExpr(AppColors colors) => [
    'match',
    ['get', 'subjectType'],
    'farm',
    AppColors.hex(colors.onDark),
    'block',
    AppColors.hex(colors.warning),
    [
      'match',
      ['get', 'alertStatus'],
      'critical',
      AppColors.hex(colors.critical),
      'warning',
      AppColors.hex(colors.warning),
      AppColors.hex(colors.ok),
    ],
  ];

  Future<void> _draw(Map<String, Object?> features) async {
    final map = _map;
    if (map == null || !_styleLoaded) return;
    final alerts = ref.read(sessionControllerProvider).alerts;
    final enriched = _enrichFeatures(features, alerts);
    final colors = context.colors;
    try {
      await map.setGeoJsonSource('farm', enriched);
    } catch (_) {
      await map.addGeoJsonSource('farm', enriched);
      await map.addFillLayer(
        'farm',
        'farm-fill',
        FillLayerProperties(
          fillColor: _fillColorExpr(colors),
          fillOpacity: [
            'match',
            ['get', 'subjectType'],
            'farm',
            0.06,
            'block',
            0.12,
            0.30,
          ],
        ),
        filter: [
          '==',
          ['geometry-type'],
          'Polygon',
        ],
      );
      await map.addLineLayer(
        'farm',
        'farm-line',
        LineLayerProperties(
          lineColor: _lineColorExpr(colors),
          lineWidth: [
            'match',
            ['get', 'subjectType'],
            'farm',
            2.2,
            2.0,
          ],
        ),
      );
      await map.addCircleLayer(
        'farm',
        'farm-point',
        CircleLayerProperties(
          circleColor: AppColors.hex(colors.water),
          circleRadius: 7,
          circleStrokeColor: AppColors.hex(colors.onDark),
          circleStrokeWidth: 2,
        ),
        filter: [
          '==',
          ['geometry-type'],
          'Point',
        ],
      );
    }
  }

  ({List<WorkPin> pins, int withoutPlace}) _workPins(Map<String, Object?> features) {
    final session = ref.read(sessionControllerProvider);
    return buildWorkPins(
      features: features,
      alerts: session.alerts,
      orders: ref.read(fieldWorkProvider).orders,
      userId: session.userId,
      seesAll: session.activeFarm?.isSupervisorOrAbove ?? false,
    );
  }

  Future<void> _drawPins() => _pinQueue = _pinQueue.then((_) => _paintPins()).catchError(
    // a style swapped mid-draw: the new style draws the pins again
    (Object e) => debugPrint('work pins: $e'),
  );

  Future<void> _paintPins() async {
    final map = _map;
    if (map == null || !_styleLoaded || !mounted) return;
    final features = ref.read(fieldWorkProvider).mapFeatures;
    if (features == null) return;
    final colors = context.colors;
    final pins = _showPins ? _workPins(features).pins : const <WorkPin>[];
    for (final pin in pins) {
      final name = pinIcon(pin);
      if (_pinImages.contains(name)) continue;
      final color = switch (pin.tone) {
        'critical' => colors.critical,
        'warning' => colors.warning,
        _ => colors.brand,
      };
      await map.addImage(
        name,
        await _pinPng(pin.count > 9 ? '9+' : '${pin.count}', color, colors.onDark),
        false,
        _pinScale, // same size on every screen
      );
      _pinImages.add(name);
    }
    final geo = workPinGeoJson(pins);
    if (_pinLayerAdded) {
      await map.setGeoJsonSource('work-pins', geo);
      return;
    }
    await map.addGeoJsonSource('work-pins', geo);
    await map.addSymbolLayer(
      'work-pins',
      'work-pin-icon',
      const SymbolLayerProperties(
        iconImage: ['get', 'icon'],
        iconAnchor: 'bottom',
        iconAllowOverlap: true,
      ),
    );
    _pinLayerAdded = true;
  }

  static const _pinScale = 3.0; // pixels per dp in the pin image: 36 x 40 dp on the map

  /// A pin with its count. Drawn here because the online map styles carry no fonts for labels.
  static Future<Uint8List> _pinPng(String label, Color fill, Color ink) async {
    final recorder = ui.PictureRecorder();
    final canvas = Canvas(recorder)..scale(_pinScale / 2); // drawn on a 72 x 80 grid
    final paint = Paint()..color = fill;
    final rim = Paint()
      ..color = ink
      ..style = PaintingStyle.stroke
      ..strokeWidth = 4;
    final tip = Path()
      ..moveTo(20, 48)
      ..lineTo(36, 78)
      ..lineTo(52, 48)
      ..close();
    canvas.drawPath(tip, paint);
    canvas.drawCircle(const Offset(36, 34), 30, paint);
    canvas.drawCircle(const Offset(36, 34), 30, rim);
    final text = TextPainter(
      text: TextSpan(
        text: label,
        style: TextStyle(fontSize: 30, fontWeight: FontWeight.w800, color: ink),
      ),
      textDirection: ui.TextDirection.ltr,
    )..layout();
    text.paint(canvas, Offset(36 - text.width / 2, 34 - text.height / 2));
    final image = await recorder.endRecording().toImage((36 * _pinScale).round(), (40 * _pinScale).round());
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    return bytes!.buffer.asUint8List();
  }

  /// Cows and tractors, and today's trail of the picked one, on top of the farm shapes.
  Future<void> _drawTrackers() async {
    final map = _map;
    if (map == null || !_farmDrawn || _addingTrackers) return;
    final markers = trackerGeoJson(_showTrackers ? _trackers : const []);
    final trail = trailGeoJson(
      _showTrackers && _pickedTracker != null ? _trail : const [],
    );
    if (_trackerLayersAdded) {
      await map.setGeoJsonSource('tracker-trail', trail);
      await map.setGeoJsonSource('trackers', markers);
      return;
    }
    _addingTrackers = true;
    final colors = context.colors;
    await map.addImage('tracker-animal', await _emojiPng('\u{1F404}'));
    await map.addImage('tracker-tractor', await _emojiPng('\u{1F69C}'));
    await map.addGeoJsonSource('tracker-trail', trail);
    await map.addLineLayer(
      'tracker-trail',
      'tracker-trail-line',
      LineLayerProperties(lineColor: AppColors.hex(colors.brand), lineWidth: 3),
    );
    await map.addGeoJsonSource('trackers', markers);
    final byState = [
      'match',
      ['get', 'state'],
      'outside',
      AppColors.hex(colors.critical),
      'stale',
      AppColors.hex(colors.muted),
      AppColors.hex(colors.card),
    ];
    await map.addCircleLayer(
      'trackers',
      'tracker-circle',
      CircleLayerProperties(
        circleColor: byState,
        circleRadius: 16,
        circleStrokeColor: AppColors.hex(colors.brand),
        circleStrokeWidth: 2,
      ),
    );
    await map.addSymbolLayer(
      'trackers',
      'tracker-icon',
      const SymbolLayerProperties(
        iconImage: ['get', 'icon'],
        iconSize: 0.5,
        iconAllowOverlap: true,
      ),
    );
    _trackerLayersAdded = true;
    _addingTrackers = false;
    await _drawTrackers(); // whatever arrived while the layers were being added
  }

  /// Map glyph fonts have no emoji, so the marker pictures are drawn here.
  static Future<Uint8List> _emojiPng(String emoji) async {
    final recorder = ui.PictureRecorder();
    final text = TextPainter(
      text: TextSpan(text: emoji, style: const TextStyle(fontSize: 40)),
      textDirection: ui.TextDirection.ltr,
    )..layout();
    text.paint(
      Canvas(recorder),
      Offset((48 - text.width) / 2, (48 - text.height) / 2),
    );
    final image = await recorder.endRecording().toImage(48, 48);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    return bytes!.buffer.asUint8List();
  }

  Future<void> _fitBounds(Map<String, Object?> features) async {
    final map = _map;
    final b = geoBounds(features);
    if (map == null || b == null) return;
    await map.animateCamera(
      CameraUpdate.newLatLngBounds(
        LatLngBounds(
          southwest: LatLng(b.south, b.west),
          northeast: LatLng(b.north, b.east),
        ),
        left: 32,
        top: 96,
        right: 72,
        bottom: 220,
      ),
    );
  }

  Future<void> _selectFeature(Map<String, Object?> feature) async {
    setState(() => _selectedFeature = feature);
    if (_sheetController.isAttached) {
      _sheetController.animateTo(
        0.48,
        duration: const Duration(milliseconds: 220),
        curve: Curves.easeOut,
      );
    }
    final b = geoBoundsOfFeature(feature);
    if (b != null && _map != null) {
      await _map!.animateCamera(
        CameraUpdate.newLatLngBounds(
          LatLngBounds(
            southwest: LatLng(b.south, b.west),
            northeast: LatLng(b.north, b.east),
          ),
          left: 48,
          top: 96,
          right: 72,
          bottom: 320,
        ),
      );
    }
  }

  Future<void> _onMapClick(Point<double> point) async {
    final map = _map;
    if (map == null) return;
    if (_trackerLayersAdded) {
      final marks = await map.queryRenderedFeatures(point, const [
        'tracker-circle',
      ], null);
      if (marks.isNotEmpty && mounted) {
        final props = (marks.first as Map)['properties'] as Map?;
        setState(() {
          _pickedTracker = props?['deviceId'] as String?;
          _trail = const [];
        });
        return;
      }
    }
    if (_pinLayerAdded && _showPins) {
      final marks = await map.queryRenderedFeatures(point, const ['work-pin-icon'], null);
      final features = ref.read(fieldWorkProvider).mapFeatures;
      if (marks.isNotEmpty && features != null && mounted) {
        final zoneId = ((marks.first as Map)['properties'] as Map?)?['zoneId'];
        final pin = _workPins(features).pins.where((p) => p.zoneId == zoneId).firstOrNull;
        if (pin != null) {
          await showBumiSheet<void>(context, builder: (_) => WorkPinSheet(pin: pin));
          return;
        }
      }
    }
    final hits = await map.queryRenderedFeatures(point, _layers, null);
    if (hits.isEmpty || !mounted) return;
    await _selectFeature(Map<String, Object?>.from(hits.first as Map));
  }

  Future<void> _locate() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    final colors = context.colors;
    final fix = await ref.read(gpsReaderProvider)();
    if (!mounted) return;
    if (fix == null) {
      messenger.showSnackBar(
        SnackBar(content: Text(l10n.reportLocationFailed)),
      );
      return;
    }
    final here = LatLng(fix.latitude, fix.longitude);
    await _map?.clearCircles();
    await _map?.addCircle(
      CircleOptions(
        geometry: here,
        circleColor: AppColors.hex(colors.critical),
        circleRadius: 8,
        circleStrokeColor: AppColors.hex(colors.onDark),
        circleStrokeWidth: 2.5,
      ),
    );
    await _map?.animateCamera(CameraUpdate.newLatLngZoom(here, 16));
  }

  void _openLayerSheet(Map<String, Object?> features) {
    final l10n = AppLocalizations.of(context)!;
    showBumiSheet<void>(
      context,
      builder: (sheet) => StatefulBuilder(
        builder: (sheet, setSheetState) => BumiBottomSheet(
          title: l10n.mapBasemapTitle,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  for (final (bm, label, icon) in [
                    (
                      MapBasemap.satellite,
                      l10n.mapBasemapSatellite,
                      Icons.satellite_alt_outlined,
                    ),
                    (
                      MapBasemap.street,
                      l10n.mapBasemapStreet,
                      Icons.map_outlined,
                    ),
                    (
                      MapBasemap.topo,
                      l10n.mapBasemapTopo,
                      Icons.terrain_outlined,
                    ),
                    (
                      MapBasemap.offline,
                      l10n.mapBasemapOffline,
                      Icons.cloud_off_outlined,
                    ),
                  ])
                    ChoiceChip(
                      materialTapTargetSize: MaterialTapTargetSize.padded,
                      avatar: Icon(icon, size: 18),
                      label: Text(label),
                      selected: _basemap == bm,
                      onSelected: (_) {
                        setSheetState(() {});
                        setState(() {
                          _basemap = bm;
                          _styleLoaded = false;
                        });
                      },
                    ),
                ],
              ),
              if (ref.read(sessionControllerProvider).activeFarm case final farm?) MapPackCard(farmId: farm.id),
              const SizedBox(height: 12),
              const Divider(),
              SwitchListTile(
                title: Text(l10n.mapLayerZones),
                value: _showZones,
                onChanged: (v) {
                  setSheetState(() {});
                  setState(() => _showZones = v);
                  _draw(features);
                },
              ),
              SwitchListTile(
                title: Text(l10n.mapLayerBlocks),
                value: _showBlocks,
                onChanged: (v) {
                  setSheetState(() {});
                  setState(() => _showBlocks = v);
                  _draw(features);
                },
              ),
              SwitchListTile(
                title: Text(l10n.mapLayerAssets),
                value: _showAssets,
                onChanged: (v) {
                  setSheetState(() {});
                  setState(() => _showAssets = v);
                  _draw(features);
                },
              ),
              SwitchListTile(
                title: Text(l10n.mapTrackersLayer),
                value: _showTrackers,
                onChanged: (v) {
                  setSheetState(() {});
                  setState(() => _showTrackers = v);
                  _drawTrackers();
                },
              ),
              SwitchListTile(
                title: Text(l10n.mapPinsLayer),
                value: _showPins,
                onChanged: (v) {
                  setSheetState(() {});
                  setState(() => _showPins = v);
                  _drawPins();
                },
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final features = ref.watch(fieldWorkProvider.select((s) => s.mapFeatures));
    final hasBounds = features != null && geoBounds(features) != null;

    if (!hasBounds) {
      return Scaffold(
        appBar: widget.embedded
            ? null
            : AppBar(title: Text(l10n.actionFarmMap)),
        body: EmptyState(icon: Icons.map_outlined, message: l10n.mapEmpty),
      );
    }

    // keep the pins current while the map is open
    ref.listen(sessionControllerProvider.select((s) => s.alerts), (_, _) => _drawPins());
    ref.listen(sessionControllerProvider.select((s) => s.activeFarm?.role), (_, _) => _drawPins());
    ref.listen(fieldWorkProvider.select((s) => s.orders), (_, _) => _drawPins());
    ref.listen(fieldWorkProvider.select((s) => s.mapFeatures), (_, _) => _drawPins());
    ref.watch(fieldWorkProvider.select((s) => s.orders));
    final farmId = state.activeFarm?.id;
    final pack = farmId == null ? null : ref.watch(mapPackProvider(farmId).select((s) => s.saved));
    final drawsPack = _basemap == MapBasemap.offline && pack != null;
    // a new or deleted pack makes a new map widget, so nothing may draw on the old one
    if (farmId != null) {
      ref.listen(mapPackProvider(farmId).select((s) => s.saved?.version), (_, _) {
        if (_basemap == MapBasemap.offline) _styleLoaded = false;
      });
    }
    final withoutPlace = _showPins ? _workPins(features).withoutPlace : 0;

    final rawList = (features['features'] as List<dynamic>? ?? const [])
        .map((e) => Map<String, Object?>.from(e as Map))
        .toList();
    final q = _query.trim().toLowerCase();
    final filtered = rawList.where((f) {
      if (q.isEmpty) return true;
      final props = (f['properties'] as Map?) ?? const {};
      final hay =
          '${props['name'] ?? ''} ${props['code'] ?? ''} ${props['subjectType'] ?? ''} ${props['cropCode'] ?? ''}'
              .toLowerCase();
      return hay.contains(q);
    }).toList();

    final farm = state.activeFarm;
    final canCrop =
        farm != null &&
        (farm.isModuleEnabled('crop_plantation') ||
            farm.isModuleEnabled('horticulture_hydroponics')) &&
        farm.hasScope('crop');

    return Scaffold(
      body: Stack(
        fit: StackFit.expand,
        children: [
          MapLibreMap(
            key: ValueKey((_basemap, drawsPack ? pack.version : null)),
            styleString: drawsPack
                ? offlineMapStyle(
                    packPath: pack.path,
                    glyphDir: pack.glyphDir,
                    colors: context.colors,
                    lang: l10n.localeName,
                  )
                : _buildMapStyle(_basemap, context.colors.mapBackground),
            initialCameraPosition: const CameraPosition(
              target: LatLng(0, 0),
              zoom: 2,
            ),
            onMapCreated: (c) => _map = c,
            onStyleLoadedCallback: () async {
              _styleLoaded = true;
              _farmDrawn = _trackerLayersAdded = _addingTrackers = false;
              _pinLayerAdded = false;
              _pinImages.clear();
              await _draw(features);
              await _drawPins(); // below the trackers, which are added next
              _farmDrawn = true;
              await _drawTrackers();
              await _fitBounds(features);
            },
            // without this a tap on any drawn shape, pin or tracker never reaches onMapClick
            featureTapsTriggersMapClick: true,
            onMapClick: (point, _) => _onMapClick(point),
          ),

          if (drawsPack)
            Positioned(
              left: 0,
              right: 0,
              bottom: MediaQuery.sizeOf(context).height * 0.3,
              child: IgnorePointer(
                child: Text(
                  mapPackAttribution,
                  textAlign: TextAlign.center,
                  style: TextStyle(fontSize: 12, color: context.colors.text, backgroundColor: context.colors.card),
                ),
              ),
            ),
          if (!state.isOnline && pack != null && _basemap != MapBasemap.offline)
            Positioned(
              left: 0,
              right: 0,
              bottom: MediaQuery.sizeOf(context).height * 0.35,
              child: Center(
                child: FilledButton.icon(
                  icon: const Icon(Icons.cloud_off_outlined),
                  label: Text(l10n.mapPackUse),
                  onPressed: () => setState(() {
                    _basemap = MapBasemap.offline;
                    _styleLoaded = false;
                  }),
                ),
              ),
            ),

          // Top floating farm context + sync pill (zero stacked toolbars)
          Positioned(
            top: 0,
            left: 0,
            right: 0,
            child: SafeArea(
              bottom: false,
              child: Padding(
                padding: const EdgeInsets.fromLTRB(12, 10, 12, 0),
                child: Row(
                  children: [
                    if (!widget.embedded) ...[
                      _FloatingCircleBtn(
                        icon: Icons.chevron_left,
                        tooltip: MaterialLocalizations.of(
                          context,
                        ).backButtonTooltip,
                        onTap: () => Navigator.of(context).maybePop(),
                      ),
                      const SizedBox(width: 8),
                    ],
                    Expanded(
                      child: Align(
                        alignment: AlignmentDirectional.centerStart,
                        child: Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 14,
                            vertical: 10,
                          ),
                          decoration: BoxDecoration(
                            color: context.colors.card,
                            borderRadius: BorderRadius.circular(AppRadius.pill),
                            border: Border.all(color: context.colors.border),
                          ),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Icon(
                                Icons.landscape_outlined,
                                size: 18,
                                color: context.colors.brand,
                              ),
                              const SizedBox(width: 6),
                              Flexible(
                                child: Text(
                                  farm?.name ?? l10n.actionFarmMap,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: TextStyle(
                                    fontWeight: FontWeight.w700,
                                    color: context.colors.text,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(width: 8),
                    ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 150),
                      child: BumiSyncBanner(
                        isOnline: state.isOnline,
                        queuedCount: state.queuedCount,
                        conflictCount: state.conflictCount,
                        authRequired: state.authRefreshRequired,
                        syncFailed: state.syncFailed,
                        lastSyncedAt: state.lastSyncedAt,
                        compact: true,
                        onTap: () => showAppSheet<void>(
                          context,
                          builder: (_) => const SyncSheet(),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),

          if (farm != null)
            Positioned(
              top: MediaQuery.paddingOf(context).top + 72,
              left: 12,
              right: 72,
              child: TrackerPanel(
                farmId: farm.id,
                online: state.isOnline,
                pickedId: _pickedTracker,
                onClose: () {
                  setState(() {
                    _pickedTracker = null;
                    _trail = const [];
                  });
                  _drawTrackers();
                },
                onData: (trackers, trail) {
                  _trackers = trackers;
                  _trail = trail;
                  _drawTrackers();
                },
              ),
            ),

          // Right floating circular map controls
          Positioned(
            top: MediaQuery.paddingOf(context).top + 72,
            right: 12,
            child: Column(
              children: [
                _FloatingCircleBtn(
                  icon: Icons.layers_outlined,
                  tooltip: l10n.mapLayersTooltip,
                  onTap: () => _openLayerSheet(features),
                ),
                const SizedBox(height: 10),
                _FloatingCircleBtn(
                  icon: Icons.fit_screen_outlined,
                  tooltip: l10n.mapFitBounds,
                  onTap: () => _fitBounds(features),
                ),
                const SizedBox(height: 10),
                _FloatingCircleBtn(
                  icon: Icons.my_location,
                  tooltip: l10n.mapMyLocation,
                  active: true,
                  onTap: _locate,
                ),
              ],
            ),
          ),

          // Draggable Bottom Sheet: Search + Zone List OR Selected Zone Detail
          DraggableScrollableSheet(
            controller: _sheetController,
            initialChildSize: 0.28,
            minChildSize: 0.14,
            maxChildSize: 0.78,
            snap: true,
            snapSizes: const [0.14, 0.28, 0.48, 0.78],
            builder: (context, scrollController) => Container(
              decoration: BoxDecoration(
                color: context.colors.page,
                borderRadius: BorderRadius.vertical(
                  top: Radius.circular(AppRadius.sheet),
                ),
                border: Border(
                  top: BorderSide(color: context.colors.border, width: 1),
                ),
              ),
              child: ListView(
                controller: scrollController,
                padding: const EdgeInsets.fromLTRB(
                  AppSpace.screen,
                  10,
                  AppSpace.screen,
                  AppSpace.screen,
                ),
                children: [
                  Center(
                    child: Container(
                      width: 40,
                      height: 4,
                      decoration: BoxDecoration(
                        color: context.colors.borderStrong,
                        borderRadius: BorderRadius.circular(AppRadius.pill),
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                  DataAsOf(state.dataAsOf),
                  if (_selectedFeature != null)
                    _buildDetail(
                      context,
                      l10n,
                      _selectedFeature!,
                      state.alerts,
                      canCrop: canCrop,
                    )
                  else ...[
                    TextField(
                      decoration: InputDecoration(
                        hintText: l10n.mapSearchHint,
                        prefixIcon: const Icon(Icons.search),
                      ),
                      onChanged: (v) => setState(() => _query = v),
                    ),
                    const SizedBox(height: 10),
                    if (withoutPlace > 0) ...[
                      Text(
                        l10n.mapPinsWithoutPlace(withoutPlace),
                        style: TextStyle(color: context.colors.secondary, fontSize: 12),
                      ),
                      const SizedBox(height: 6),
                    ],
                    Text(
                      l10n.mapZonesCount(filtered.length),
                      style: TextStyle(
                        color: context.colors.muted,
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 8),
                    if (filtered.isEmpty)
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 24),
                        child: Text(
                          l10n.mapNoMatches,
                          textAlign: TextAlign.center,
                          style: TextStyle(color: context.colors.muted),
                        ),
                      ),
                    for (final f in filtered)
                      _buildFeatureRow(context, l10n, f, state.alerts),
                  ],
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildFeatureRow(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> feature,
    List<AlertItem> alerts,
  ) {
    final props = Map<String, Object?>.from(
      (feature['properties'] as Map?) ?? const {},
    );
    final id = '${props['subjectId'] ?? props['id'] ?? feature['id'] ?? ''}';
    final name = '${props['name'] ?? props['code'] ?? '—'}';
    final code = props['code'] as String?;
    final type = '${props['subjectType'] ?? ''}';
    final area = props['areaM2'] as num?;
    final alertStatus = _alertStatusFor(id.isEmpty ? null : id, alerts);
    final (tone, label) = switch (alertStatus) {
      'critical' => (Tone.critical, l10n.homeZoneCritical),
      'warning' => (Tone.warning, l10n.homeZoneAttention),
      _ => (Tone.ok, l10n.homeZoneHealthy),
    };

    return BumiCard(
      accentColor: tone.color(context),
      padding: const EdgeInsets.all(12),
      onTap: () => _selectFeature(feature),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 2),
                Text(
                  [
                    if (code != null && code.isNotEmpty) code,
                    formatEnumLabel(l10n, type),
                    if (area != null)
                      l10n.mapArea(formatNumber(l10n.localeName, area / 10000)),
                  ].join(' · '),
                  style: TextStyle(color: context.colors.muted, fontSize: 12),
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          BumiStatusBadge(label: label, tone: tone, showDot: true),
        ],
      ),
    );
  }

  Widget _buildDetail(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> feature,
    List<AlertItem> alerts, {
    required bool canCrop,
  }) {
    final props = Map<String, Object?>.from(
      (feature['properties'] as Map?) ?? const {},
    );
    final id = '${props['subjectId'] ?? props['id'] ?? feature['id'] ?? ''}';
    final name = '${props['name'] ?? props['code'] ?? '—'}';
    final code = props['code'] as String?;
    final type = '${props['subjectType'] ?? ''}';
    final area = props['areaM2'] as num?;
    final zAlerts = id.isEmpty
        ? const <AlertItem>[]
        : alerts.where((a) => a.zoneId == id).toList();
    final hasCritical = zAlerts.any((a) => a.severity == 'CRITICAL');
    final hasWarning = zAlerts.any((a) => a.severity == 'WARNING');
    final (tone, statusLabel) = hasCritical
        ? (Tone.critical, l10n.homeZoneCritical)
        : hasWarning
        ? (Tone.warning, l10n.homeZoneAttention)
        : (Tone.ok, l10n.homeZoneHealthy);
    final isZone = type == 'zone' && id.isNotEmpty;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            onPressed: () => setState(() => _selectedFeature = null),
            icon: const Icon(Icons.arrow_back, size: 18),
            label: Text(l10n.mapBackToList),
          ),
        ),
        BumiCard(
          accentColor: tone.color(context),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      name,
                      style: Theme.of(context).textTheme.headlineSmall,
                    ),
                  ),
                  BumiStatusBadge(
                    label: statusLabel,
                    tone: tone,
                    showDot: true,
                  ),
                ],
              ),
              if (code != null && code.isNotEmpty) ...[
                const SizedBox(height: 2),
                Text(
                  code,
                  style: TextStyle(color: context.colors.muted, fontSize: 13),
                ),
              ],
              const SizedBox(height: 12),
              Row(
                children: [
                  Expanded(
                    child: _DetailMetric(
                      label: l10n.mapDetailArea,
                      value: area != null
                          ? l10n.mapArea(formatNumber(l10n.localeName, area / 10000))
                          : '—',
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _DetailMetric(
                      label: l10n.mapDetailAlerts,
                      value: '${zAlerts.length}',
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _DetailMetric(
                      label: l10n.mapDetailType,
                      value: formatEnumLabel(l10n, type),
                    ),
                  ),
                ],
              ),
              if (isZone && canCrop) ...[
                const SizedBox(height: 14),
                PrimaryButton(
                  label: l10n.actionDailyReading,
                  icon: Icons.water_drop_outlined,
                  onPressed: () => context.push('/ops/reading?zoneId=$id'),
                ),
                const SizedBox(height: 8),
                SecondaryButton(
                  label: l10n.actionActualIrrigation,
                  icon: Icons.opacity_outlined,
                  onPressed: () => context.push('/ops/irrigation?zoneId=$id'),
                ),
              ],
              const SizedBox(height: 8),
              SecondaryButton(
                label: l10n.mapViewTasks,
                icon: Icons.checklist_outlined,
                onPressed: () => context.push('/tasks'),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _FloatingCircleBtn extends StatelessWidget {
  const _FloatingCircleBtn({
    required this.icon,
    required this.tooltip,
    required this.onTap,
    this.active = false,
  });

  final IconData icon;
  final String tooltip;
  final VoidCallback onTap;
  final bool active;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    label: tooltip,
    child: Tooltip(
      message: tooltip,
      excludeFromSemantics: true,
      child: Material(
        color: active ? context.colors.brand : context.colors.card,
        shape: CircleBorder(
          side: BorderSide(color: context.colors.border, width: 1),
        ),
        child: InkWell(
          customBorder: const CircleBorder(),
          onTap: onTap,
          child: SizedBox(
            width: 48,
            height: 48,
            child: Icon(
              icon,
              color: active ? context.colors.onBrand : context.colors.text,
              size: 22,
            ),
          ),
        ),
      ),
    ),
  );
}

class _DetailMetric extends StatelessWidget {
  const _DetailMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(10),
    decoration: BoxDecoration(
      color: context.colors.subtle,
      borderRadius: BorderRadius.circular(10),
      border: Border.all(color: context.colors.border),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(color: context.colors.muted, fontSize: 12),
        ),
        const SizedBox(height: 2),
        Text(
          value,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            color: context.colors.text,
            fontSize: 14,
            fontWeight: FontWeight.w700,
          ),
        ),
      ],
    ),
  );
}
