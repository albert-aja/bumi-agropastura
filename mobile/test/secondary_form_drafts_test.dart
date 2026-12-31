import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:bumi_mobile/core/db/form_draft_store.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/harvest/mill_ticket_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/harvest/truck_load_screen.dart';
import 'package:bumi_mobile/features/stock/stock_screen.dart';
import 'package:bumi_mobile/core/network/fire_models.dart';
import 'package:bumi_mobile/core/widgets/photo_viewer.dart';
import 'package:bumi_mobile/features/fire/stop_form.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_models.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_prep_form.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_screen.dart';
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

  /// Holds a save open until completed.
  static Completer<void>? gate;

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

  @override
  Future<void> addPatrolStop({
    required Map<String, bool> answers,
    String note = '',
    GpsFix? gps,
    List<CapturedPhoto> photos = const [],
    String? pointId,
    DateTime? at,
  }) async => _record({
    'answers': Map.of(answers),
    'note': note,
    'lat': gps?.latitude,
    'lon': gps?.longitude,
    'pointId': pointId,
    'at': at?.toUtc().toIso8601String(),
    'photos': photos.length,
  });

  @override
  Future<void> queueAquaPrepLog(String waterUnitId, Map<String, Object?> body) async {
    _record({...body, 'unit': waterUnitId});
    await gate?.future;
  }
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

  group('fire stop', () {
    const answers = {
      'smoke_or_fire': false,
      'dry_fuel': true,
      'firebreak_clear': true,
      'water_usable': true,
      'burning_nearby': false,
    };
    const full = <String, Object?>{
      'answers': answers,
      'note': 'dry grass',
      'pointId': 'a',
      'gps': [1.5, 102.1, 4],
      'at': '2026-12-01T03:00:00.000Z',
    };
    FieldWorkState patrol(String id) => FieldWorkState(
      activePatrol: {'id': id, 'startedAt': '2026-12-01T01:00:00Z', 'stops': <Object?>[]},
      firePoints: const FirePointsCache(
        date: '2000-01-01',
        visits: [
          PatrolPointVisit(pointId: 'a', name: 'North gate', lat: 1.5, lon: 102.1, radiusM: 50),
          PatrolPointVisit(pointId: 'b', name: 'South gate', lat: 2.0, lon: 103.0, radiusM: 50),
        ],
      ),
    );
    final gps = [
      gpsReaderProvider.overrideWithValue(() async => const GpsFix(2.0, 103.0, 5)),
    ];
    Map<String, Object?> photoRow(String path) => {'path': path, 'mimeType': 'image/png'};

    File shot() {
      final dir = Directory.systemTemp.createTempSync('stop');
      addTearDown(() {
        // Windows may still hold the file the thumbnail is reading
        try {
          dir.deleteSync(recursive: true);
        } on FileSystemException catch (_) {}
      });
      return File('${dir.path}/shot.png')..writeAsBytesSync(
        base64Decode(
          'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==',
        ),
      );
    }

    testWidgets('fire stop comes back, unanswered stays empty', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps);
      await tester.tap(find.text(l10n.fireYes).first);
      await settleDb(tester);
      await type(tester, l10n.fireNote, 'dry grass');

      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps);

      expect(find.text('dry grass'), findsOneWidget);
      expect(find.text(l10n.draftRestored), findsOneWidget);
      final buttons = tester
          .widgetList<SegmentedButton<bool>>(find.byType(SegmentedButton<bool>))
          .toList();
      expect(buttons.first.selected, {true});
      expect(buttons.skip(1).every((b) => b.selected.isEmpty), isTrue);
    });

    testWidgets('another patrol starts empty', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', full);

      await openForm(tester, const StopForm(), db, work: patrol('p2'), overrides: gps);

      expect(find.text('dry grass'), findsNothing);
      expect(find.text(l10n.draftRestored), findsNothing);
    });

    testWidgets('restored stop keeps its place, point and time', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', full);
      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps, sent: sent);

      await tester.tap(find.text(l10n.fireSaveStop));
      await settleDb(tester);

      expect(sent.single, {
        'answers': answers,
        'note': 'dry grass',
        'lat': 1.5,
        'lon': 102.1,
        'pointId': 'a',
        'at': '2026-12-01T03:00:00.000Z',
        'photos': 0,
      });
      expect(await readDraft(tester, db, 'fireStop:p1:f'), isNull);
    });

    testWidgets('recovered photo is added, but never a fourth', (tester) async {
      final file = shot();
      for (final (kept, expected) in [(1, 2), (3, 3)]) {
        final db = await openDb(tester);
        await saveDraftRow(tester, db, 'fireStop:p1:f', {
          'photos': [for (var i = 0; i < kept; i++) photoRow(file.path)],
        });
        await tester.runAsync(() => FormDraftStore(db, 'me').markPhotoPending('fireStop:p1:f'));

        await openForm(
          tester,
          const StopForm(),
          db,
          work: patrol('p1'),
          overrides: [
            ...gps,
            lostPhotoProvider.overrideWithValue(() async => CapturedPhoto(file.path, 'image/png')),
          ],
        );

        expect(find.byType(PhotoThumb), findsNWidgets(expected));
      }
    });

    testWidgets('missing photo file is ignored', (tester) async {
      final file = shot();
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', {
        'photos': [photoRow(file.path), photoRow('no/such.png')],
      });

      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps);

      expect(find.byType(PhotoThumb), findsOneWidget);
    });

    testWidgets('only a position is not input', (tester) async {
      final db = await openDb(tester);
      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps);

      expect(await readDraft(tester, db, 'fireStop:p1:f'), isNull);
    });

    testWidgets('failed save keeps the draft', (tester) async {
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', full);
      await openForm(tester, const StopForm(), db, work: patrol('p1'), overrides: gps, fail: true);

      await tester.tap(find.text(l10n.fireSaveStop));
      await settleDb(tester);

      expect(find.text(l10n.localSaveFailed), findsOneWidget);
      expect(canTap(tester, l10n.fireSaveStop), isTrue);
      expect(await readDraft(tester, db, 'fireStop:p1:f'), isNotNull);
    });
  });

  group('pond preparation', () {
    const units = [
      WaterUnit(id: 'u1', code: 'P1', name: 'Pond 1', unitType: 'pond', waterType: 'fresh'),
      WaterUnit(id: 'u2', code: 'P2', name: 'Pond 2', unitType: 'pond', waterType: 'fresh'),
    ];
    const screen = Scaffold(body: AquaPrepLogForm(units: units, cohorts: []));

    testWidgets('comes back after changing tabs', (tester) async {
      final db = await openDb(tester);
      const work = FieldWorkState(
        waterUnits: [
          {'id': 'u1', 'code': 'P1', 'name': 'Pond 1', 'unitType': 'pond', 'waterType': 'fresh'},
        ],
      );
      await openForm(tester, const AquacultureScreen(), db, work: work);
      await tester.tap(find.text(l10n.aquaTabPrep));
      await settleDb(tester);
      await type(tester, l10n.aquaPrepQuantity, '25');
      // a focused field would keep the tab alive
      FocusManager.instance.primaryFocus?.unfocus();
      await settleDb(tester);

      await tester.tap(find.text(l10n.aquaTabHeld));
      await settleDb(tester);
      expect(find.text('25'), findsNothing);
      await tester.tap(find.text(l10n.aquaTabPrep));
      await settleDb(tester);

      expect(find.text('25'), findsOneWidget);
    });

    testWidgets('removed pond falls back to the first pond', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'aquaPrep:f', {
        'unitId': 'gone',
        'previousCohortId': 'c-gone',
        'nextCohortId': 'c-gone',
        'quantity': '25',
      });
      await openForm(tester, screen, db, sent: sent);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent.single['unit'], 'u1');
      expect(sent.single['quantity'], 25);
      expect(sent.single.containsKey('previousCohortId'), isFalse);
      expect(sent.single.containsKey('nextCohortId'), isFalse);
    });

    testWidgets('restored time is used once, and saving clears the draft', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'aquaPrep:f', {
        'unitId': 'u2',
        'quantity': '25',
        'at': '2026-12-01T03:00:00.000Z',
      });
      await openForm(tester, screen, db, sent: sent);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);
      expect(sent.last['performedAt'], '2026-12-01T03:00:00.000Z');
      expect(sent.last['unit'], 'u2');
      expect(await readDraft(tester, db, 'aquaPrep:f'), isNull);

      await type(tester, l10n.aquaPrepQuantity, '10');
      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);
      expect(sent.last['performedAt'], isNot('2026-12-01T03:00:00.000Z'));
    });
  });

  group('after review', () {
    const old = '2026-12-01T03:00:00.000Z';
    const zones = FieldWorkState(
      zones: [
        {'id': 'z1', 'code': 'Z1', 'name': 'North'},
      ],
    );
    const patrol = FieldWorkState(
      activePatrol: {'id': 'p1', 'startedAt': '2026-12-01T01:00:00Z', 'stops': <Object?>[]},
      firePoints: FirePointsCache(
        date: '2000-01-01',
        visits: [
          PatrolPointVisit(pointId: 'b', name: 'South gate', lat: 2.0, lon: 103.0, radiusM: 50),
        ],
      ),
    );
    final gps = [
      gpsReaderProvider.overrideWithValue(() async => const GpsFix(2.0, 103.0, 5)),
    ];
    Future<void> answerAll(WidgetTester tester) async {
      for (var i = 0; i < 5; i++) {
        await tester.tap(find.text(l10n.fireNo).at(i));
        await settleDb(tester);
      }
    }

    testWidgets('emptying a restored load forgets its old time', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'truckLoad:f', {'plate': 'BK 1', 'at': old});
      await openForm(tester, const TruckLoadScreen(), db, work: zones, sent: sent);

      await type(tester, l10n.harvestPlate, '');
      await type(tester, l10n.harvestPlate, 'BK 2');
      await type(tester, l10n.harvestDriver, 'Budi');
      await type(tester, 'Z1 · North', '10');
      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent.single['loadedAt'], isNot(old));
    });

    testWidgets('emptying a restored stop forgets its old place and time', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', {
        'note': 'x',
        'pointId': null,
        'gps': [1.5, 102.1, 4],
        'at': old,
      });
      await openForm(tester, const StopForm(), db, work: patrol, overrides: gps, sent: sent);

      await type(tester, l10n.fireNote, '');
      await answerAll(tester);
      await tester.tap(find.text(l10n.fireSaveStop));
      await settleDb(tester);

      expect(sent.single['lat'], 2.0);
      expect(sent.single['pointId'], 'b');
      expect(sent.single['at'], isNull);
    });

    testWidgets('a stop drafted before the GPS fix uses the live place and time', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'fireStop:p1:f', {'note': 'x', 'pointId': null, 'at': old});
      await openForm(tester, const StopForm(), db, work: patrol, overrides: gps, sent: sent);

      await answerAll(tester);
      await tester.tap(find.text(l10n.fireSaveStop));
      await settleDb(tester);

      expect(sent.single['lat'], 2.0);
      expect(sent.single['pointId'], 'b');
      expect(sent.single['at'], isNull);
    });

    testWidgets('a draft that cannot be deleted does not report a failed save', (tester) async {
      final sent = <Map<String, Object?>>[];
      final db = await openDb(tester);
      await saveDraftRow(tester, db, 'truckLoad:f', {
        'plate': 'BK 1',
        'driver': 'Budi',
        'zones': {'z1': '10'},
      });
      await openForm(tester, const TruckLoadScreen(), db, work: zones, sent: sent);
      await tester.runAsync(db.close);

      await tester.tap(find.text(l10n.opsSave));
      await settleDb(tester);

      expect(sent, hasLength(1));
      expect(find.text(l10n.localSaveFailed), findsNothing);
      expect(find.byType(TruckLoadScreen), findsNothing);
    });

    testWidgets('leaving while a preparation saves leaves no draft', (tester) async {
      RecordingWork.gate = Completer<void>();
      addTearDown(() => RecordingWork.gate = null);
      final db = await openDb(tester);
      await openForm(
        tester,
        const Scaffold(
          body: AquaPrepLogForm(
            units: [WaterUnit(id: 'u1', code: 'P1', name: 'Pond 1', unitType: 'pond', waterType: 'fresh')],
            cohorts: [],
          ),
        ),
        db,
      );
      await type(tester, l10n.aquaPrepQuantity, '25');
      await tester.tap(find.text(l10n.opsSave));
      await tester.pump();

      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      RecordingWork.gate!.complete();
      await settleDb(tester);

      expect(await readDraft(tester, db, 'aquaPrep:f'), isNull);
    });
  });
}
