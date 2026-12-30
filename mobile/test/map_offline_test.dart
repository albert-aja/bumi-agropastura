import 'package:bumi_mobile/features/map/farm_map_screen.dart';
import 'package:bumi_mobile/features/map/map_pack_store.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:maplibre_gl/maplibre_gl.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';

class _Packs implements MapPacks {
  @override
  Future<SavedPack?> saved(String farmId) async => SavedPack(
    farmId: farmId,
    version: 'v1',
    path: '/data/map_packs/f-v1.pmtiles',
    glyphDir: '/data/map_packs/glyphs',
    bytes: 1,
    savedAt: DateTime(2026, 12, 1),
  );

  @override
  Future<MapPackInfo> info(String farmId) async => const MapPackInfo(available: false, reason: 'not_configured');

  @override
  Future<SavedPack> download(String farmId, MapPackInfo info, {void Function(double)? onProgress, cancel}) =>
      throw UnimplementedError();

  @override
  Future<void> delete(String farmId) async {}
}

const _features = <String, Object?>{
  'type': 'FeatureCollection',
  'features': [
    {
      'type': 'Feature',
      'geometry': {'type': 'Point', 'coordinates': [106.8, -6.6]},
      'properties': {'subjectType': 'farm', 'subjectId': 'f'},
    },
  ],
};

void main() {
  testWidgets('offline with a saved pack, the map is drawn from it', (tester) async {
    phoneScreen(tester);
    final base = session();
    await tester.pumpWidget(
      wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const FarmMapScreen())],
        state: base.copyWith(isOnline: false),
        work: const FieldWorkState(mapFeatures: _features),
        overrides: [mapPacksProvider.overrideWith((ref) async => _Packs())],
      ),
    );
    await tester.pumpAndSettle();

    final map = tester.widget<MapLibreMap>(find.byType(MapLibreMap));
    expect(map.styleString, contains('pmtiles://file:///data/map_packs/f-v1.pmtiles'));
    expect(find.textContaining('OpenStreetMap contributors'), findsOneWidget);
  });

  testWidgets('a connection lost with the map open offers the saved pack', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const FarmMapScreen())],
        state: session(),
        work: const FieldWorkState(mapFeatures: _features),
        overrides: [mapPacksProvider.overrideWith((ref) async => _Packs())],
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Use offline map'), findsNothing);

    final scope = ProviderScope.containerOf(tester.element(find.byType(FarmMapScreen)));
    (scope.read(sessionControllerProvider.notifier) as FakeSession).online(false);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Use offline map'));
    await tester.pumpAndSettle();

    final map = tester.widget<MapLibreMap>(find.byType(MapLibreMap));
    expect(map.styleString, contains('pmtiles://'));
    expect(find.text('Use offline map'), findsNothing);
  });
}
