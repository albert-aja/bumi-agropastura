import 'package:bumi_mobile/core/db/form_draft_store.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/theme/theme_mode_provider.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/profile/profile_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/widgets/ui/bumi_glove_mode_tile.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'push_test.dart' show MemStore;
import 'support/app_harness.dart';
import 'support/fake_session.dart';

const _work = FieldWorkState(
  zones: [
    {'id': 'z1', 'code': 'A', 'name': 'North'},
  ],
  lines: [
    {'lineId': 'l1', 'zoneId': 'z1', 'code': 'L1', 'name': 'Drip'},
  ],
);

class _Work extends FieldWorkController {
  _Work(super.ref) {
    state = _work;
  }

  @override
  Future<void> sync() async {}
}

Future<LocalDatabase> _open(DatabaseFactory factory) async {
  final db = await LocalDatabase.open(factory: factory, pathOverride: inMemoryDatabasePath);
  addTearDown(db.close);
  return db;
}

void main() {
  setUpAll(sqfliteFfiInit);

  const key = 'ops:f:irrigation';
  const last = {'zoneId': 'z1', 'lineId': 'l1', 'durationMin': '45'};

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 3; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
    }
  }

  Future<LocalDatabase> pumpIrrigation(
    WidgetTester tester, {
    Map<String, Object?>? stored,
    Map<String, String> initial = const {},
  }) async {
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    final state = session();
    if (stored != null) {
      await tester.runAsync(() => LastEntryStore(db, state.userId!).save(key, stored));
    }
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(path: '/', builder: (_, _) => const Scaffold()),
          GoRoute(
            path: '/home',
            builder: (_, _) => OpsScreen(action: OpsAction.irrigation, initial: initial),
          ),
        ],
        state: state,
        controller: _Work.new,
        overrides: [localDatabaseProvider.overrideWith((ref) => db)],
      ),
    );
    await settle(tester);
    return db;
  }

  testWidgets('no button until something was saved', (tester) async {
    await pumpIrrigation(tester);
    expect(find.text('Repeat last entry'), findsNothing);
  });

  testWidgets('repeat fills the saved values, keeps blanks blank, and Clear undoes it', (tester) async {
    await pumpIrrigation(tester, stored: last);
    final button = find.widgetWithText(OutlinedButton, 'Repeat last entry');
    expect(tester.getSize(button).height, greaterThanOrEqualTo(48));

    await tester.tap(button);
    await settle(tester);

    expect(find.text('45'), findsOneWidget);
    expect(find.textContaining('Copied from last entry'), findsOneWidget);
    expect(find.text('0'), findsNothing);

    await tester.tap(find.text('Clear'));
    await settle(tester);
    expect(find.text('45'), findsNothing);
    expect(find.textContaining('Copied from last entry'), findsNothing);
  });

  testWidgets('an id that no longer exists is not copied', (tester) async {
    await pumpIrrigation(tester, stored: {...last, 'lineId': 'gone'});
    await tester.tap(find.text('Repeat last entry'));
    await settle(tester);
    expect(find.textContaining('Copied from last entry'), findsOneWidget);
    expect(find.textContaining('L1 · Drip'), findsNothing);
  });

  testWidgets('not offered when another zone is already picked', (tester) async {
    await pumpIrrigation(tester, stored: last, initial: {'zoneId': 'z9'});
    expect(find.text('Repeat last entry'), findsNothing);
  });

  test('only form defaults are remembered, and blanks are left out', () {
    expect(
      lastEntryDefaults(OpsAction.irrigation, {
        ...last,
        'date': '2026-04-01',
        'startTime': '07:00',
        'volumeL': '900',
        'owner_user_id': 'me',
      }),
      last,
    );
    expect(
      lastEntryDefaults(OpsAction.feed, {'groupId': 'g', 'quantity': '', 'item': null, 'note': 'private'}),
      {'groupId': 'g'},
    );
    // measured values are never repeated
    expect(lastEntryDefaults(OpsAction.reading, {'zoneId': 'z1', 'rainfallMm': 3}), isEmpty);
  });

  test('signing out wipes last entries', () async {
    final db = await _open(databaseFactoryFfi);
    db.owner = 'a';
    await LastEntryStore(db, 'a').save(key, last);
    final container = ProviderContainer(
      overrides: [
        localDatabaseProvider.overrideWith((ref) => db),
        secureStoreProvider.overrideWithValue(MemStore()),
      ],
    );
    addTearDown(container.dispose);

    await container.read(sessionControllerProvider.notifier).signOut();

    expect(await LastEntryStore(db, 'a').read(key), isNull);
  });

  testWidgets('Profile shows the glove mode switch and an active banner can turn it off', (tester) async {
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('plugins.flutter.io/local_auth'),
      (call) async => false,
    );
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) => const Scaffold(
              body: Column(
                children: [GloveModeBanner(), Expanded(child: ProfileScreen())],
              ),
            ),
          ),
        ],
        state: session(),
        overrides: [
          localDatabaseProvider.overrideWith((ref) => db),
          secureStoreProvider.overrideWithValue(MemStore()),
        ],
      ),
    );
    await settle(tester);
    expect(find.text('Glove mode is on'), findsNothing);

    await tester.scrollUntilVisible(find.byType(BumiGloveModeTile), 200);
    await tester.ensureVisible(find.byType(BumiGloveModeTile));
    await tester.pumpAndSettle();
    await tester.tap(find.descendant(of: find.byType(BumiGloveModeTile), matching: find.byType(Switch)));
    await settle(tester);
    final container = ProviderScope.containerOf(tester.element(find.byType(ProfileScreen)));
    expect(container.read(gloveModeProvider), isTrue);
    expect(find.text('Glove mode is on'), findsOneWidget);

    final off = find.widgetWithText(TextButton, 'Turn off');
    expect(tester.getSize(off).height, greaterThanOrEqualTo(48));
    await tester.tap(off);
    await settle(tester);
    expect(find.text('Glove mode is on'), findsNothing);
  });
}
