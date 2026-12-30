import 'package:bumi_mobile/features/map/map_pack_card.dart';
import 'package:bumi_mobile/features/map/map_pack_store.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/ui_harness.dart';

class FakePacks implements MapPacks {
  FakePacks({this.kept, required this.server});

  SavedPack? kept;
  MapPackInfo server;
  int downloads = 0;

  @override
  Future<SavedPack?> saved(String farmId) async => kept;

  @override
  Future<MapPackInfo> info(String farmId) async => server;

  @override
  Future<SavedPack> download(String farmId, MapPackInfo info, {void Function(double)? onProgress, cancel}) async {
    downloads++;
    return kept = _pack(info.version!);
  }

  @override
  Future<void> delete(String farmId) async => kept = null;
}

SavedPack _pack(String version) => SavedPack(
  farmId: 'a',
  version: version,
  path: '/x',
  glyphDir: '/g',
  bytes: 3 * 1048576,
  savedAt: DateTime(2026, 12, 1),
);

const _offered = MapPackInfo(available: true, version: 'v2', byteSize: 3 * 1048576, sha256: 'x');

void main() {
  Future<FakePacks> pump(WidgetTester tester, FakePacks packs, {bool mobile = false}) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          mapPacksProvider.overrideWith((ref) async => packs),
          onMobileDataProvider.overrideWithValue(() async => mobile),
        ],
        child: wrapUi(const MapPackCard(farmId: 'a')),
      ),
    );
    await tester.pumpAndSettle();
    return packs;
  }

  testWidgets('shows the size before downloading', (tester) async {
    await pump(tester, FakePacks(server: _offered));

    expect(find.text('Download (3 MB)'), findsOneWidget);
  });

  testWidgets('asks again on mobile data', (tester) async {
    final packs = await pump(tester, FakePacks(server: _offered), mobile: true);

    await tester.tap(find.text('Download (3 MB)'));
    await tester.pumpAndSettle();

    expect(find.text('You are on mobile data. Download 3 MB?'), findsOneWidget);
    expect(packs.downloads, 0);
  });

  testWidgets('does not ask on Wi-Fi', (tester) async {
    final packs = await pump(tester, FakePacks(server: _offered));

    await tester.tap(find.text('Download (3 MB)'));
    await tester.pumpAndSettle();

    expect(packs.downloads, 1);
    expect(find.text('Delete offline map'), findsOneWidget);
    expect(find.textContaining('Saved '), findsOneWidget);
  });

  testWidgets('a server without offline maps shows why and no button', (tester) async {
    await pump(
      tester,
      FakePacks(server: const MapPackInfo(available: false, reason: 'not_configured')),
    );

    expect(find.text('Offline maps are not set up for this server.'), findsOneWidget);
    expect(find.textContaining('Download'), findsNothing);
  });

  testWidgets('a newer version shows Update', (tester) async {
    await pump(tester, FakePacks(kept: _pack('v1'), server: _offered));

    expect(find.text('Update (3 MB)'), findsOneWidget);
    expect(find.text('Delete offline map'), findsOneWidget);
  });
}
