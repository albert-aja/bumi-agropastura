import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/home/today_logic.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/sync_sheet.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';

SyncRecord _record(
  String id,
  String type,
  Map<String, Object?> body, {
  String group = 'z1',
  String status = 'pending',
  String userId = '',
  DateTime? syncedAt,
}) {
  final at = DateTime.now().toUtc();
  return SyncRecord(
    localId: id,
    tenantId: 'o',
    farmId: 'f',
    recordType: type,
    payload: {'group': group, 'path': '/x', 'body': body},
    createdAt: at,
    updatedAt: at,
    syncStatus: status,
    idempotencyKey: id,
    userId: userId,
    lastSyncedAt: syncedAt,
  );
}

const _zones = [
  {'id': 'z1', 'name': 'North'},
  {'id': 'z2', 'name': 'South'},
];

void main() {
  setUpAll(sqfliteFfiInit);

  group('water advice', () {
    test('nothing recorded stays null, never 0', () {
      final doc = waterAdviceDoc(zoneId: 'z1', today: '2026-01-02');
      expect(doc['moistureMm'], isNull);
      expect(doc['moistureQuality'], 'missing');
      expect(doc['recommendedMm'], isNull);
      expect(doc['runs'], isEmpty);
      expect(doc['readingDate'], isNull);
    });

    test('takes the accepted day, keeps a real 0 and either input shape', () {
      for (final inputs in [
        {'sensor': {'value': 21, 'quality': 'imported'}},
        {'soilMoistureMm': 21, 'soilMoistureQuality': 'imported'},
      ]) {
        final doc = waterAdviceDoc(
          zoneId: 'z1',
          today: '2026-01-02',
          snapshots: [
            {'latestAccepted': false, 'outputs': {'recommendedIrrigationMm': 99}},
            {
              'latestAccepted': true,
              'snapshotDate': '2026-01-01',
              'inputs': inputs,
              'outputs': {
                'recommendedIrrigationMm': 0,
                'recommendations': [
                  {'lineCode': 'L1', 'durationMin': 0},
                ],
              },
            },
          ],
        );
        expect(doc['moistureMm'], 21);
        expect(doc['moistureQuality'], 'imported');
        expect(doc['recommendedMm'], 0);
        expect((doc['runs']! as List).single, {'lineCode': 'L1', 'durationMin': 0});
      }
    });
  });

  group('still missing today', () {
    test('a queued or confirmed reading counts, a refused one does not', () {
      final missing = zonesMissingReading(
        zones: _zones,
        advice: const [],
        records: [
          _record('1', 'field_reading', {'zoneId': 'z1', 'readingDate': '2026-01-02'}),
          _record('2', 'field_reading', {'zoneId': 'z2', 'readingDate': '2026-01-02'}, status: 'conflict'),
        ],
        today: '2026-01-02',
      );
      expect(missing.single['id'], 'z2');
    });

    test('a server reading counts only on its own day', () {
      const advice = [
        {'id': 'z1', 'readingDate': '2026-01-02'},
        {'id': 'z2', 'readingDate': '2026-01-01'},
      ];
      final missing = zonesMissingReading(
        zones: _zones,
        advice: advice,
        records: const [],
        today: '2026-01-02',
      );
      expect(missing.single['id'], 'z2');
    });

    test('herd feeding uses the farm-local day', () {
      final missing = herdsMissingFeeding(
        groups: const [
          {'id': 'g1', 'headCount': 5},
          {'id': 'g2', 'headCount': 5},
          {'id': 'g3', 'headCount': 0},
        ],
        fed: const [],
        records: [
          // 18:00 UTC on the 1st is the 2nd in Jakarta
          _record(
            '1',
            'livestock_event',
            {'type': 'feeding', 'observedAt': '2026-01-01T18:00:00Z'},
            group: 'g1',
          ),
        ],
        today: '2026-01-02',
        timezone: 'Asia/Jakarta',
      );
      expect(missing.single['id'], 'g2');
    });

    test('work orders narrow the zones; without one all are listed', () {
      const order = WorkOrder(id: 'w', title: 't', status: 'assigned', zoneId: 'z2', assignedTo: 'u');
      expect(assignedZones(_zones, const [order], 'u').single['id'], 'z2');
      expect(assignedZones(_zones, const [order], 'other'), hasLength(2));
    });
  });

  test('confirmed rows are read back for their owner only', () async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);
    for (final (id, user) in [('1', 'a'), ('2', 'b'), ('3', 'a')]) {
      await db.enqueue(_record(id, 'field_reading', const {}, userId: user));
    }
    for (final id in ['1', '2']) {
      await db.markSynced(localId: id, syncedAt: DateTime.now());
    }
    db.owner = 'a';
    final sent = await db.syncedRecords(
      since: DateTime.now().subtract(const Duration(days: 1)),
    );
    expect(sent.map((r) => r.localId), ['1']);
  });

  testWidgets('home shows dashes for unknown values and lists what is missing', (tester) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: HomeScreen())),
          stub('/ops/:action'),
        ],
        state: session(active: farm(modules: const {'crop_plantation': true})),
        work: const FieldWorkState(zones: [{'id': 'z1', 'name': 'North'}]),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Water advice'), findsOneWidget);
    expect(find.text('—'), findsNWidgets(3));
    expect(find.text('0 mm'), findsNothing);
    expect(find.text('Not recorded'), findsOneWidget);
    expect(find.text('No reading yet today'), findsOneWidget);

    await tester.tap(find.text('No reading yet today'));
    await tester.pumpAndSettle();
    expect(find.text('at /ops/:action'), findsOneWidget);
  });

  testWidgets('a recorded 0 is shown as 0', (tester) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: HomeScreen()))],
        state: session(active: farm(modules: const {'crop_plantation': true})),
        work: const FieldWorkState(
          zones: [{'id': 'z1', 'name': 'North'}],
          waterAdvice: [
            {'id': 'z1', 'moistureMm': 0, 'moistureQuality': 'measured', 'recommendedMm': 0},
          ],
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('0 mm'), findsNWidgets(2));
    expect(find.text('Measured'), findsOneWidget);
  });

  testWidgets('sync sheet lists what was confirmed today', (tester) async {
    await tester.pumpWidget(
      wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: SyncSheet()))],
        state: session(),
        work: FieldWorkState(
          zones: const [{'id': 'z1', 'name': 'North'}],
          sent: [_record('1', 'field_reading', const {}, status: 'synced', syncedAt: DateTime.now().toUtc())],
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(find.text('Synced'), 200);
    expect(find.text('Sent today'), findsOneWidget);
    expect(find.text('Daily Field Reading'), findsOneWidget);
    expect(find.textContaining('North'), findsOneWidget);
  });
}
