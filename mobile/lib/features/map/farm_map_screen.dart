import 'dart:convert';
import '../../core/widgets/data_as_of.dart';
import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:maplibre_gl/maplibre_gl.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_sync_banner.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/sync_sheet.dart';
import 'farm_geo.dart';
import 'map_drawing.dart';
import 'map_feature_detail.dart';
import 'map_layer_sheet.dart';
import 'map_pack_store.dart';
import 'offline_map_style.dart';
import 'tracker_panel.dart';
import 'trackers.dart';
import 'work_pin_sheet.dart';
import 'work_pins.dart';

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

  Future<void> _draw(Map<String, Object?> features) async {
    final map = _map;
    if (map == null || !_styleLoaded) return;
    final alerts = ref.read(sessionControllerProvider).alerts;
    final enriched = enrichFeatures(
      features,
      alerts,
      showZones: _showZones,
      showBlocks: _showBlocks,
      showAssets: _showAssets,
    );
    final colors = context.colors;
    try {
      await map.setGeoJsonSource('farm', enriched);
    } catch (_) {
      await map.addGeoJsonSource('farm', enriched);
      await map.addFillLayer(
        'farm',
        'farm-fill',
        FillLayerProperties(
          fillColor: fillColorExpr(colors),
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
          lineColor: lineColorExpr(colors),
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
        await pinPng(pin.count > 9 ? '9+' : '${pin.count}', color, colors.onDark),
        false,
        pinScale, // same size on every screen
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
    await map.addImage('tracker-animal', await emojiPng('\u{1F404}'));
    await map.addImage('tracker-tractor', await emojiPng('\u{1F69C}'));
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
    void toggle(VoidCallback change) {
      setState(change);
      _draw(features);
    }

    openLayerSheet(
      context,
      basemap: () => _basemap,
      onBasemap: (bm) => setState(() {
        _basemap = bm;
        _styleLoaded = false;
      }),
      farmId: () => ref.read(sessionControllerProvider).activeFarm?.id,
      toggles: [
        (title: l10n.mapLayerZones, value: () => _showZones, onChanged: (v) => toggle(() => _showZones = v)),
        (title: l10n.mapLayerBlocks, value: () => _showBlocks, onChanged: (v) => toggle(() => _showBlocks = v)),
        (title: l10n.mapLayerAssets, value: () => _showAssets, onChanged: (v) => toggle(() => _showAssets = v)),
        (
          title: l10n.mapTrackersLayer,
          value: () => _showTrackers,
          onChanged: (v) {
            setState(() => _showTrackers = v);
            _drawTrackers();
          },
        ),
        (
          title: l10n.mapPinsLayer,
          value: () => _showPins,
          onChanged: (v) {
            setState(() => _showPins = v);
            _drawPins();
          },
        ),
      ],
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
                    buildFeatureDetail(
                      context,
                      l10n,
                      _selectedFeature!,
                      state.alerts,
                      canCrop: canCrop,
                      onBack: () => setState(() => _selectedFeature = null),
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
                      buildFeatureRow(context, l10n, f, state.alerts, onTap: () => _selectFeature(f)),
                  ],
                ],
              ),
            ),
          ),
        ],
      ),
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
