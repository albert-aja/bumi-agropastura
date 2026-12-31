import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'dart:io';

import 'package:flutter/rendering.dart';
import 'package:bumi_mobile/core/db/form_draft_store.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/tasks/create_work_order_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/report_screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'push_test.dart' show MemStore;

Future<LocalDatabase> _open(DatabaseFactory factory) async {
  final db = await LocalDatabase.open(factory: factory, pathOverride: inMemoryDatabasePath);
  addTearDown(db.close);
  return db;
}

void main() {
  setUpAll(sqfliteFfiInit);

  test('save, restore and clear, each person on their own', () async {
    final db = await _open(databaseFactoryFfi);
    final a = FormDraftStore(db, 'a');
    final b = FormDraftStore(db, 'b');
    await a.save('ops:reading:f', {'rainfallMm': 3});

    expect(await a.read('ops:reading:f'), {'rainfallMm': 3});
    expect(await b.read('ops:reading:f'), isNull);

    await a.clear('ops:reading:f');
    expect(await a.read('ops:reading:f'), isNull);
  });

  test('wipeAll drops every draft and leaves preferences', () async {
    final db = await _open(databaseFactoryFfi);
    await db.setSetting('locale', 'id');
    await FormDraftStore(db, 'a').save('x', {'n': 1});
    await FormDraftStore(db, 'b').save('x', {'n': 2});

    await FormDraftStore.wipeAll(db);

    expect(await FormDraftStore(db, 'a').read('x'), isNull);
    expect(await FormDraftStore(db, 'b').read('x'), isNull);
    expect(await db.getSetting('locale'), 'id');
  });

  test('signing out wipes the drafts', () async {
    final db = await _open(databaseFactoryFfi);
    db.owner = 'a';
    await FormDraftStore(db, 'a').save('x', {'n': 1});
    final container = ProviderContainer(
      overrides: [
        localDatabaseProvider.overrideWith((ref) => db),
        secureStoreProvider.overrideWithValue(MemStore()),
      ],
    );
    addTearDown(container.dispose);

    await container.read(sessionControllerProvider.notifier).signOut();

    expect(await FormDraftStore(db, 'a').read('x'), isNull);
  });

  testWidgets('a half-typed irrigation entry comes back, and Clear drops it', (tester) async {
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    Widget screen() => wrapRoutes(
      [
        GoRoute(
          path: '/home',
          builder: (_, _) => const OpsScreen(action: OpsAction.irrigation),
        ),
      ],
      state: session(),
      overrides: [localDatabaseProvider.overrideWith((ref) => db)],
    );
    Future<void> settle() async {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
    }

    await tester.pumpWidget(screen());
    await settle();
    await tester.enterText(find.widgetWithText(TextFormField, 'Duration (minutes) *'), '45');
    await settle();

    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(screen());
    await settle();
    expect(find.text('45'), findsOneWidget);
    expect(find.text('Draft restored'), findsOneWidget);

    await tester.tap(find.text('Clear'));
    await settle();
    expect(find.text('45'), findsNothing);
    expect(find.text('Draft restored'), findsNothing);

    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(screen());
    await settle();
    expect(find.text('45'), findsNothing);
  });

  test('pending photo belongs to one form', () async {
    final db = await _open(databaseFactoryFfi);
    final store = FormDraftStore(db, 'a');
    await store.markPhotoPending('a:f');

    expect(await store.takePendingPhoto('b:f'), isFalse);
    expect(await store.takePendingPhoto('a:f'), isTrue);
    expect(await store.takePendingPhoto('a:f'), isFalse);
  });

  test('wipeAll drops the pending photo marker', () async {
    final db = await _open(databaseFactoryFfi);
    await FormDraftStore(db, 'a').markPhotoPending('x:f');

    await FormDraftStore.wipeAll(db);

    expect(await FormDraftStore(db, 'a').takePendingPhoto('x:f'), isFalse);
  });

  Future<void> settleReport(WidgetTester tester) async {
    for (var i = 0; i < 3; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
    }
  }

  Widget reportScreen(LocalDatabase db, Future<CapturedPhoto?> Function() lost) => wrapRoutes(
    [GoRoute(path: '/home', builder: (_, _) => const ReportScreen(kind: 'inspection'))],
    state: session(),
    overrides: [
      localDatabaseProvider.overrideWith((ref) => db),
      lostPhotoProvider.overrideWithValue(lost),
    ],
  );

  testWidgets('report gets back a photo lost to a killed app', (tester) async {
    final dir = Directory.systemTemp.createTempSync('lost');
    addTearDown(() => dir.deleteSync(recursive: true));
    final file = File('${dir.path}/shot.jpg')..writeAsBytesSync([1]);
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    final store = FormDraftStore(db, 'me');
    await tester.runAsync(() => store.markPhotoPending('report:inspection::f'));

    await tester.pumpWidget(
      reportScreen(db, () async => CapturedPhoto(file.path, 'image/jpeg')),
    );
    await settleReport(tester);

    final draft = (await tester.runAsync(() => store.read('report:inspection::f')))!;
    expect(draft['photos'], [
      {'path': file.path, 'mimeType': 'image/jpeg'},
    ]);
  });

  testWidgets('no marker means the camera is not asked', (tester) async {
    var asked = 0;
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;

    await tester.pumpWidget(
      reportScreen(db, () async {
        asked++;
        return null;
      }),
    );
    await settleReport(tester);

    expect(asked, 0);
  });

  testWidgets('a discarded irrigation entry does not come back', (tester) async {
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (context, _) => Scaffold(
              body: TextButton(
                onPressed: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => const OpsScreen(action: OpsAction.irrigation),
                  ),
                ),
                child: const Text('Open'),
              ),
            ),
          ),
        ],
        state: session(),
        overrides: [localDatabaseProvider.overrideWith((ref) => db)],
      ),
    );
    Future<void> open() async {
      await tester.tap(find.text('Open'));
      await settleReport(tester);
    }

    await open();
    await tester.enterText(find.widgetWithText(TextFormField, 'Duration (minutes) *'), '45');
    await settleReport(tester);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    await tester.tap(find.text('Discard'));
    await settleReport(tester);

    await open();
    expect(find.text('45'), findsNothing);
  });

  Widget createScreen(LocalDatabase db) => wrapRoutes(
    [
      GoRoute(path: '/home', builder: (_, _) => const CreateWorkOrderScreen()),
    ],
    state: session(),
    overrides: [localDatabaseProvider.overrideWith((ref) => db)],
  );

  Future<void> settleDb(WidgetTester tester) async {
    await tester.runAsync(
      () => Future<void>.delayed(const Duration(milliseconds: 50)),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('create order sends trimmed hint and omits blank', (tester) async {
    tester.view.physicalSize = const Size(800, 2000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    await tester.pumpWidget(createScreen(db));
    await settleDb(tester);

    await tester.enterText(find.byType(TextField).first, 'Flush lines');
    for (var i = 0; i < 2; i++) {
      await tester.tap(find.text('Add item'));
      await tester.pumpAndSettle();
    }
    final steps = find.widgetWithText(TextFormField, 'Checklist step');
    final hints = find.widgetWithText(
      TextFormField,
      'Common mistake to avoid (optional)',
    );
    await tester.enterText(steps.at(0), 'A');
    await tester.enterText(hints.at(0), '  Do not guess  ');
    await tester.enterText(steps.at(1), 'B');
    await tester.enterText(hints.at(1), '   ');
    await tester.tap(find.text('Save work order'));
    await settleDb(tester);

    final queued = (await tester.runAsync(
      () => db.unsyncedRecords(userId: db.owner),
    ))!;
    final body = queued.single.payload['body']! as Map;
    final items = (body['checklist'] as List).cast<Map>();
    expect(items[0]['watchOut'], 'Do not guess');
    expect(items[1].containsKey('watchOut'), isFalse);
  });

  testWidgets('draft saved without watchOut still opens', (tester) async {
    tester.view.physicalSize = const Size(800, 2000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    await tester.runAsync(
      () => FormDraftStore(db, 'me').save('work_order_create:f', {
        'title': 'Old draft',
        'checklist': [
          {'label': 'Old step', 'required': true},
        ],
      }),
    );
    await tester.pumpWidget(createScreen(db));
    await settleDb(tester);

    expect(find.text('Old step'), findsOneWidget);
    final hint = tester.widget<TextFormField>(
      find.widgetWithText(TextFormField, 'Common mistake to avoid (optional)'),
    );
    expect(hint.initialValue, '');
  });

  testWidgets('hint field prompt is not cut off on a small phone, large text', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(360, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final l10n = lookupAppLocalizations(const Locale('id'));
    final db = (await tester.runAsync(() => _open(databaseFactoryFfiNoIsolate)))!;
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(path: '/home', builder: (_, _) => const CreateWorkOrderScreen()),
        ],
        state: session(),
        locale: const Locale('id'),
        textScale: 1.5,
        overrides: [localDatabaseProvider.overrideWith((ref) => db)],
      ),
    );
    await settleDb(tester);
    await tester.tap(find.text(l10n.woCreateChecklistAdd));
    await tester.pumpAndSettle();
    final prompt = find.text(l10n.woCreateChecklistWatchOut);
    expect(tester.renderObject<RenderParagraph>(prompt).didExceedMaxLines, isFalse);
  });
}
