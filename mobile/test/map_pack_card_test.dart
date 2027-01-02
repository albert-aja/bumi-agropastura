import 'dart:async';

import 'package:bumi_mobile/features/map/map_pack_card.dart';
import 'package:bumi_mobile/features/map/map_pack_store.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/ui_harness.dart';

class FakePacks implements MapPacks {
  FakePacks({this.kept, required this.server});

  SavedPack? kept;
  MapPackInfo server;
  int downloads = 0;

  @override
  Future<SavedPack?> saved(String farmId) async => kept;

  bool reachable = true;
  bool refuses = false;
  Completer<void>? slow;

  @override
  Future<MapPackInfo> info(String farmId) async {
    await slow?.future;
    if (!reachable) throw Exception('no connection');
    return server;
  }

  @override
  Future<SavedPack> download(String farmId, MapPackInfo info, {void Function(double)? onProgress, cancel}) async {
    downloads++;
    if (refuses) {
      server = const MapPackInfo(available: true, version: 'v3', byteSize: 5 * 1048576, sha256: 'y');
      throw Exception('404');
    }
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
  final sheetOpen = ValueNotifier(true);

  Future<FakePacks> pump(WidgetTester tester, FakePacks packs, {bool mobile = false}) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          mapPacksProvider.overrideWith((ref) async => packs),
          onMobileDataProvider.overrideWithValue(() async => mobile),
        ],
        child: wrapUi(
          ValueListenableBuilder(
            valueListenable: sheetOpen..value = true,
            builder: (_, open, _) => open ? const MapPackCard(farmId: 'a') : const SizedBox(),
          ),
        ),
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

  Future<void> reopen(WidgetTester tester) async {
    sheetOpen.value = false;
    await tester.pumpAndSettle();
    sheetOpen.value = true;
    await tester.pumpAndSettle();
  }

  testWidgets('opening the sheet again asks the server again', (tester) async {
    final packs = await pump(tester, FakePacks(server: _offered)..reachable = false);
    expect(find.textContaining('Download'), findsNothing);

    packs.reachable = true;
    await reopen(tester);

    expect(find.text('Download (3 MB)'), findsOneWidget);
  });

  testWidgets('after a failed download the next try uses the current offer', (tester) async {
    await pump(tester, FakePacks(server: _offered)..refuses = true);

    await tester.tap(find.text('Download (3 MB)'));
    await tester.pumpAndSettle();

    expect(find.text('Download (5 MB)'), findsOneWidget);
    expect(find.text('Download failed. Your earlier map is unchanged.'), findsOneWidget);
  });

  testWidgets('background failed info does not flash Download failed', (tester) async {
    await pump(
      tester,
      FakePacks(server: const MapPackInfo(available: false, reason: 'failed')),
    );

    expect(find.text('Download failed. Your earlier map is unchanged.'), findsNothing);
    expect(find.textContaining('Download'), findsNothing);
  });

  testWidgets('deleting while the server is still answering stays deleted', (tester) async {
    final gate = Completer<void>();
    await pump(tester, FakePacks(kept: _pack('v2'), server: _offered)..slow = gate);

    await tester.tap(find.text('Delete offline map'));
    await tester.pumpAndSettle();
    gate.complete();
    await tester.pumpAndSettle();

    expect(find.textContaining('Saved '), findsNothing);
  });
}
