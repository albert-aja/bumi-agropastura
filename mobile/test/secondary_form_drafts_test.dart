import 'dart:io';

import 'package:bumi_mobile/core/db/form_draft_store.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/harvest/mill_ticket_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/harvest/truck_load_screen.dart';
import 'package:bumi_mobile/features/stock/stock_screen.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';

final l10n = lookupAppLocalizations(const Locale('en'));

Future<LocalDatabase> openDb(WidgetTester tester) async => (await tester.runAsync(() async {
  final db = await LocalDatabase.open(
    factory: databaseFactoryFfiNoIsolate,
    pathOverride: inMemoryDatabasePath,
  );
  addTearDown(db.close);
  return db;
}))!;

Future<void> settleDb(WidgetTester tester) async {
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
    await tester.pumpAndSettle();
  }
}

/// Keeps what a form sends.
class RecordingWork extends FakeWork {
  RecordingWork(super.ref, this.sent, [super.initial, this.fail = false]);

  final List<Map<String, Object?>> sent;
  final bool fail;

  void _record(Map<String, Object?> body) {
    if (fail) throw StateError('disk full');
    sent.add(body);
  }

  @override
  Future<void> submitMillTicket(Map<String, Object?> body, CapturedPhoto? photo) async =>
      _record(body);

  @override
  Future<void> submitTruckLoad(Map<String, Object?> body) async => _record(body);

  @override
  Future<void> consume({
    required String itemId,
    required num quantity,
    required String referenceType,
    required String referenceId,
  }) async => _record({'itemId': itemId, 'quantity': quantity, 'target': referenceId});
}

/// Opens [form] from a start page, so leaving it can be tested. Pumping again starts over.
Future<void> openForm(
  WidgetTester tester,
  Widget form,
  LocalDatabase db, {
  FieldWorkState? work,
  List<Map<String, Object?>>? sent,
  bool fail = false,
  List<Override> overrides = const [],
}) async {
  tester.view.physicalSize = const Size(800, 2400);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(const SizedBox());
  await tester.pumpWidget(
    wrapRoutes(
      [
        GoRoute(
          path: '/home',
          builder: (context, _) => Scaffold(
            body: TextButton(
              onPressed: () => Navigator.of(
                context,
              ).push(MaterialPageRoute<void>(builder: (_) => form)),
              child: const Text('Open'),
            ),
          ),
        ),
      ],
      state: session(),
      controller: (ref) => RecordingWork(ref, sent ?? [], work, fail),
      overrides: [localDatabaseProvider.overrideWith((ref) => db), ...overrides],
    ),
  );
  await tester.tap(find.text('Open'));
  await settleDb(tester);
}

Future<void> saveDraftRow(
  WidgetTester tester,
  LocalDatabase db,
  String key,
  Map<String, Object?> data,
) => tester.runAsync(() => FormDraftStore(db, 'me').save(key, data));

Future<Map<String, Object?>?> readDraft(WidgetTester tester, LocalDatabase db, String key) =>
    tester.runAsync<Map<String, Object?>?>(() => FormDraftStore(db, 'me').read(key));

Future<void> type(WidgetTester tester, String label, String text) async {
  await tester.enterText(find.widgetWithText(TextField, label), text);
  await settleDb(tester);
}

bool canTap(WidgetTester tester, String label) =>
    tester.widget<FilledButton>(find.widgetWithText(FilledButton, label)).onPressed != null;

const _ticketWork = FieldWorkState(
  mills: [
    {'id': 'm1', 'name': 'PKS A'},
  ],
  openLoads: [
    {'id': 'l1', 'rootId': 'l1', 'plate': 'BK 1', 'driverName': 'Budi', 'loadedAt': '2026-04-10T08:00:00Z'},
  ],
);

const _fullTicket = <String, Object?>{
  'loadId': 'l1',
  'millId': 'm1',
  'ticketNo': 'T-9',
  'gross': '8000',
  'tare': '3000',
  'at': '2026-12-01T03:00:00.000Z',
};

void main() {
  setUpAll(sqfliteFfiInit);

  group('mill ticket', () {
    const screen = MillTicketScreen();

    testWidgets('mill ticket comes back, and Clear drops it', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, screen, db, work: _ticketWork);
      await type(tester, l10n.harvestTicketNo, 'T-9');
      await type(tester, l10n.harvestGrossKg, '8000');

      await openForm(tester, screen, db, work: _ticketWork);
      expect(find.text('T-9'), findsOneWidget);
      expect(find.text('8000'), findsOneWidget);
      expect(find.text(l10n.draftRestored), findsOneWidget);

      await tester.tap(find.text(l10n.draftClear));
      await settleDb(tester);
      expect(find.text('T-9'), findsNothing);
      expect(await readDraft(tester, db, 'millTicket:f'), isNull);
    });

    testWidgets('recovered ticket photo is attached', (tester) async {
      final dir = Directory.systemTemp.createTempSync('lost');
      addTearDown(() => dir.deleteSync(recursive: true));
      final file = File('${dir.path}/shot.jpg')..writeAsBytesSync([1]);
      final db = await openDb(tester);
      await tester.runAsync(() => FormDraftStore(db, 'me').markPhotoPending('millTicket:f'));

      await openForm(
        tester,
        screen,
        db,
        work: _ticketWork,
        overrides: [
          lostPhotoProvider.overrideWithValue(() async => CapturedPhoto(file.path, 'image/jpeg')),
        ],
      );

      expect(find.text(l10n.harvestPhotoReady), findsOneWidget);
    });

    testWidgets('missing photo file is ignored', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'millTicket:f', {
        'ticketNo': 'T-9',
        'photo': {'path': 'no/such/file.jpg', 'mimeType': 'image/jpeg'},
      });

      await openForm(tester, screen, db, work: _ticketWork);

      expect(find.text(l10n.harvestAddPhoto), findsOneWidget);
    });

    testWidgets('closed load blocks Save', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'millTicket:f', {..._fullTicket, 'loadId': 'gone'});

      await openForm(tester, screen, db, work: _ticketWork);

      expect(canTap(tester, l10n.opsSave), isFalse);
    });

    testWidgets('restored ticket keeps its time and leaves no draft', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'millTicket:f', _fullTicket);
      await openForm(tester, screen, db, work: _ticketWork, sent: sent);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent.single['weighedAt'], '2026-12-01T03:00:00.000Z');
      expect(await readDraft(tester, db, 'millTicket:f'), isNull);
    });

    testWidgets('Back asks before leaving', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, screen, db, work: _ticketWork);
      await type(tester, l10n.harvestTicketNo, 'T-9');

      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();

      expect(find.text(l10n.unsavedTitle), findsOneWidget);
    });
  });

  group('truck load', () {
    const screen = TruckLoadScreen();
    const work = FieldWorkState(
      zones: [
        {'id': 'z1', 'code': 'Z1', 'name': 'North'},
      ],
    );
    const full = <String, Object?>{
      'plate': 'BK 1',
      'driver': 'Budi',
      'zones': {'z1': '120'},
      'at': '2026-12-01T03:00:00.000Z',
    };

    testWidgets('truck load comes back', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, screen, db, work: work);
      await type(tester, l10n.harvestPlate, 'BK 1');
      await type(tester, 'Z1 · North', '120');

      await openForm(tester, screen, db, work: work);

      expect(find.text('BK 1'), findsOneWidget);
      expect(find.text('120'), findsOneWidget);
      expect(find.text(l10n.draftRestored), findsOneWidget);
    });

    testWidgets('removed zone is not sent, and the time is kept', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'truckLoad:f', {
        ...full,
        'zones': {'z1': '120', 'gone': '50'},
      });
      await openForm(tester, screen, db, work: work, sent: sent);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent.single['lines'], [
        {'zoneId': 'z1', 'bunches': 120},
      ]);
      expect(sent.single['loadedAt'], '2026-12-01T03:00:00.000Z');
      expect(await readDraft(tester, db, 'truckLoad:f'), isNull);
    });

    testWidgets('failed save keeps the draft', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'truckLoad:f', full);
      await openForm(tester, screen, db, work: work, fail: true);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(find.text(l10n.localSaveFailed), findsOneWidget);
      expect(canTap(tester, l10n.opsSave), isTrue);
      expect(await readDraft(tester, db, 'truckLoad:f'), isNotNull);
    });
  });

  group('stock usage', () {
    const work = FieldWorkState(
      stock: [
        {'itemId': 'item-1', 'name': 'Urea', 'uomCode': 'kg', 'available': 70},
        {'itemId': 'item-2', 'name': 'Salt', 'uomCode': 'kg', 'available': 3},
      ],
      zones: [
        {'id': 'z1', 'name': 'Zone A1'},
      ],
    );
    const screen = StockUseScreen(itemId: 'item-1');
    const full = <String, Object?>{'type': 'zone', 'target': 'z1', 'quantity': '5'};

    testWidgets('stock usage comes back and is sent once', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await openForm(tester, screen, db, work: work);
      await tester.enterText(find.byKey(const Key('stockQuantity')), '5');
      await tester.tap(find.byKey(const Key('stockTargetType')));
      await tester.pumpAndSettle();
      await tester.tap(find.text(l10n.opsFieldZoneId).last);
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('stockTarget')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Zone A1').last);
      await settleDb(tester);

      await openForm(tester, screen, db, work: work, sent: sent);
      expect(find.text('5'), findsOneWidget);
      expect(find.text('Zone A1'), findsOneWidget);
      expect(find.text(l10n.draftRestored), findsOneWidget);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);
      expect(sent, [
        {'itemId': 'item-1', 'quantity': 5, 'target': 'z1'},
      ]);
      expect(find.text(l10n.unsavedTitle), findsNothing);
      expect(find.byType(StockUseScreen), findsNothing);
      expect(await readDraft(tester, db, 'stockUse:item-1:f'), isNull);
    });

    testWidgets('each item has its own draft', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'stockUse:item-1:f', full);

      await openForm(tester, const StockUseScreen(itemId: 'item-2'), db, work: work);

      expect(find.text('5'), findsNothing);
    });

    testWidgets('opening an item is not input', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, screen, db, work: work);

      expect(await readDraft(tester, db, 'stockUse:item-1:f'), isNull);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.text(l10n.unsavedTitle), findsNothing);
      expect(find.byType(StockUseScreen), findsNothing);
    });

    testWidgets('a target that is gone is not sent', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'stockUse:item-1:f', {...full, 'target': 'gone'});
      await openForm(tester, screen, db, work: work, sent: sent);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent, isEmpty);
      expect(find.text(l10n.opsInvalid), findsOneWidget);
    });

    testWidgets('failed save keeps the draft', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'stockUse:item-1:f', full);
      await openForm(tester, screen, db, work: work, fail: true);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(find.text(l10n.localSaveFailed), findsOneWidget);
      expect(canTap(tester, l10n.opsSave), isTrue);
      expect(await readDraft(tester, db, 'stockUse:item-1:f'), isNotNull);
    });
  });
}
