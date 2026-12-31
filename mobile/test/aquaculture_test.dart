import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_models.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_forms.dart';
import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/care/care_cue_banner.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'support/app_harness.dart';
import 'support/fake_session.dart';

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  group('aquaculture phone rules', () {
    const catfish = AquaCohort(
      id: 'c-cat',
      code: 'C-01',
      waterUnitId: 'u-1',
      waterUnitCode: 'P-1',
      profileCode: 'CATFISH',
      commodityGroup: 'finfish_fresh_brackish',
      usesFeed: true,
      status: 'active',
    );
    const mussel = AquaCohort(
      id: 'c-mus',
      code: 'C-02',
      waterUnitId: 'u-2',
      waterUnitCode: 'R-1',
      profileCode: 'GREEN_MUSSEL',
      commodityGroup: 'bivalve',
      usesFeed: false,
      status: 'active',
    );
    const seaweed = AquaCohort(
      id: 'c-sea',
      code: 'C-03',
      waterUnitId: 'u-3',
      waterUnitCode: 'L-1',
      profileCode: 'COTTONII',
      commodityGroup: 'macroalgae',
      usesFeed: false,
      status: 'active',
    );
    const heldCatfish = AquaCohort(
      id: 'c-held',
      code: 'C-04',
      waterUnitId: 'u-1',
      waterUnitCode: 'P-1',
      profileCode: 'CATFISH',
      commodityGroup: 'finfish_fresh_brackish',
      usesFeed: true,
      status: 'active',
      withdrawalActive: true,
      withdrawalUntilDate: '2027-01-10',
    );

    test('menu entry is hidden without the module or the scope', () {
      expect(
        canShowAquacultureMenu(
          enabledModules: const {'livestock': true},
          scopes: const ['all'],
        ),
        isFalse,
      );
      expect(
        canShowAquacultureMenu(
          enabledModules: const {'aquaculture': true},
          scopes: const ['crop'],
        ),
        isFalse,
      );
      expect(
        canShowAquacultureMenu(
          enabledModules: const {'aquaculture': true},
          scopes: const ['aquaculture'],
        ),
        isTrue,
      );
      expect(
        canShowAquacultureMenu(
          enabledModules: const {'aquaculture': true},
          scopes: const ['all'],
        ),
        isTrue,
      );
    });

    test('empty oxygen is not in the body', () {
      final body = buildWaterReadingBody(
        readingAt: DateTime.utc(2026, 12, 28, 1),
        tempC: const TriStateReadingValue.recorded(28.5),
        doMgL: const TriStateReadingValue.missing(),
        ph: const TriStateReadingValue.missing(),
        salinityPsu: const TriStateReadingValue.missing(),
        nh3MgL: const TriStateReadingValue.missing(),
      );
      expect(body.containsKey('doMgL'), isFalse);
      expect(body['tempC'], 28.5);
      expect(body['quality'], 'measured');
    });

    test('typed zero is sent as 0', () {
      final body = buildWaterReadingBody(
        readingAt: DateTime.utc(2026, 12, 28, 1),
        tempC: const TriStateReadingValue.missing(),
        doMgL: const TriStateReadingValue.missing(),
        ph: const TriStateReadingValue.missing(),
        salinityPsu: const TriStateReadingValue.missing(),
        nh3MgL: const TriStateReadingValue.recorded(0),
      );
      expect(body['nh3MgL'], 0);
      expect(body['quality'], 'measured');
    });

    test('mussel cohort offers no feeding and seaweed shows drying_yield', () {
      expect(eventTypesForCohort(mussel), isNot(contains('feeding')));
      expect(eventTypesForCohort(mussel), isNot(contains('drying_yield')));
      expect(eventTypesForCohort(seaweed), isNot(contains('feeding')));
      expect(eventTypesForCohort(seaweed), contains('drying_yield'));
      expect(eventTypesForCohort(catfish), contains('feeding'));
      expect(eventTypesForCohort(catfish), isNot(contains('drying_yield')));
    });

    test('harvest is disabled during withdrawal and shows the date', () {
      expect(isEventTypeDisabled(heldCatfish, 'cutting_harvest'), isTrue);
      expect(isEventTypeDisabled(heldCatfish, 'full_harvest'), isTrue);
      expect(isEventTypeDisabled(heldCatfish, 'feeding'), isFalse);
      expect(heldCatfish.withdrawalUntilDate, '2027-01-10');
    });

    test('holdOnRefusal applies to treatment, mortality, and both harvests', () {
      expect(shouldHoldAquaEventOnRefusal('treatment'), isTrue);
      expect(shouldHoldAquaEventOnRefusal('mortality'), isTrue);
      expect(shouldHoldAquaEventOnRefusal('cutting_harvest'), isTrue);
      expect(shouldHoldAquaEventOnRefusal('full_harvest'), isTrue);
      expect(shouldHoldAquaEventOnRefusal('feeding'), isFalse);
      expect(shouldHoldAquaEventOnRefusal('sampling'), isFalse);
    });

    test('offline event is queued with the cohort as group and held on refusal', () async {
      final db = await LocalDatabase.open(
        factory: databaseFactoryFfi,
        pathOverride: inMemoryDatabasePath,
      );
      addTearDown(db.close);
      final now = DateTime.utc(2026, 12, 28, 1);
      final record = SyncRecord(
        localId: 'local-1',
        tenantId: 'org-1',
        farmId: 'farm-1',
        recordType: 'aqua_event',
        idempotencyKey: 'idem-1',
        payload: {
          'group': 'c-cat',
          'path': '/aquaculture/cohorts/c-cat/events',
          'body': buildCohortEventBody(
            eventAt: now,
            eventType: 'full_harvest',
            weightKg: 100,
          ),
          'holdOnRefusal': shouldHoldAquaEventOnRefusal('full_harvest'),
        },
        syncStatus: 'pending',
        createdAt: now,
        updatedAt: now,
      );
      await db.enqueue(record);

      final queued = await db.pendingRecords(now: now);
      expect(queued, hasLength(1));
      expect(queued.first.recordType, 'aqua_event');
      expect(queued.first.payload['group'], 'c-cat');
      expect(holdsOnRefusal(queued.first), isTrue);

      // Refused harvest stays visible as conflict (held)
      await db.markConflict(
        localId: 'local-1',
        conflictStatus: 'rejected',
        detail: 'withdrawal active',
        now: now,
      );
      final all = await db.unsyncedRecords();
      expect(all.single.syncStatus, 'conflict');
      expect(all.single.lastError, 'withdrawal active');
    });

    test('feeding body includes itemId only when selected', () {
      final now = DateTime.utc(2026, 12, 28, 2);
      final linked = buildCohortEventBody(
        eventAt: now,
        eventType: 'feeding',
        weightKg: 10,
        itemId: 'item-1',
      );
      expect(linked['itemId'], 'item-1');

      final unlinked = buildCohortEventBody(
        eventAt: now,
        eventType: 'feeding',
        weightKg: 10,
      );
      expect(unlinked.containsKey('itemId'), isFalse);

      final mortality = buildCohortEventBody(
        eventAt: now,
        eventType: 'mortality',
        countQty: 2,
        itemId: 'item-1',
      );
      expect(mortality.containsKey('itemId'), isFalse);
    });
  });

  group('pond water check on the feeding form', () {
    AquaCohort cohort(String id, String unit) => AquaCohort.fromJson({
      'id': id,
      'code': id,
      'waterUnitId': unit,
      'waterUnitCode': unit,
      'profileCode': 'CATFISH',
      'commodityGroup': 'finfish_fresh_brackish',
      'status': 'active',
    });

    final now = DateTime.now().toUtc();
    final readingAt = now.subtract(const Duration(hours: 2));
    final cue = CareCue(
      id: 'c',
      code: 'POND_WATER_CHECK',
      subjectType: 'water_unit',
      subjectId: 'u1',
      subjectLabel: 'P1',
      showFrom: readingAt,
      showUntil: readingAt.add(const Duration(hours: 24)),
      params: {
        'reasons': ['DO_LOW'],
        'readingAt': readingAt.toIso8601String(),
      },
    );

    Future<void> pump(
      WidgetTester tester, {
      List<SyncRecord> records = const [],
      List<CareCue>? cues,
      bool feeding = true,
    }) async {
      await tester.pumpWidget(wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) => Scaffold(body: AquaEventForm(cohorts: [cohort('c1', 'u1'), cohort('c2', 'u2')])),
          ),
        ],
        state: session(),
        work: FieldWorkState(careCues: cues ?? [cue], records: records),
      ));
      await tester.pumpAndSettle();
      if (!feeding) return;
      final type = find.byType(DropdownButtonFormField<String>).at(1);
      await tester.ensureVisible(type);
      await tester.tap(type);
      await tester.pumpAndSettle();
      await tester.tap(find.text('Feeding').last);
      await tester.pumpAndSettle();
    }

    testWidgets('is above the cohort selector and follows the cohort; saving stays enabled', (tester) async {
      await pump(tester);

      expect(find.textContaining('Check the pond water'), findsOneWidget);
      expect(
        tester.getTopLeft(find.byType(CareCueBanner)).dy,
        lessThan(tester.getTopLeft(find.byType(DropdownButtonFormField<String>).first).dy),
      );
      expect(find.text('A newer reading is waiting to be sent'), findsNothing);
      expect(tester.widgetList<ButtonStyleButton>(find.byType(FilledButton)).every((b) => b.enabled), isTrue);

      await tester.ensureVisible(find.byType(DropdownButtonFormField<String>).first);
      await tester.tap(find.byType(DropdownButtonFormField<String>).first);
      await tester.pumpAndSettle();
      await tester.tap(find.textContaining('c2 ·').last);
      await tester.pumpAndSettle();
      expect(find.byType(CareCueBanner), findsNothing);
    });

    testWidgets('says when a newer reading waits to be sent', (tester) async {
      await pump(tester, records: [
        SyncRecord(
          localId: 'r',
          tenantId: 'o',
          farmId: 'f',
          recordType: 'aqua_reading',
          payload: {
            'group': 'u1',
            'body': {'readingAt': now.toIso8601String()},
          },
          createdAt: now,
          updatedAt: now,
          syncStatus: 'pending',
          idempotencyKey: 'k',
        ),
      ]);

      expect(find.text('A newer reading is waiting to be sent'), findsOneWidget);
    });

    testWidgets('holds feed before harvest without mentioning drinking water', (tester) async {
      final hold = CareCue(
        id: 'h',
        code: 'HOLD_FEED',
        subjectType: 'aqua_cohort',
        subjectId: 'c1',
        subjectLabel: 'c1',
        showFrom: now.subtract(const Duration(hours: 1)),
        showUntil: now.add(const Duration(hours: 24)),
        params: const {'reason': 'harvest', 'plannedOn': '2027-01-10', 'waterUnitId': 'u1'},
      );
      await pump(tester, cues: [hold]);

      expect(find.textContaining('Hold feed before harvest'), findsOneWidget);
      expect(find.textContaining('water available'), findsNothing);
      expect(find.text('Record a water reading'), findsNothing);
    });

    testWidgets('shows the feed-tray check of the selected cohort', (tester) async {
      final tray = CareCue(
        id: 't',
        code: 'CHECK_FEED_TRAY',
        subjectType: 'aqua_cohort',
        subjectId: 'c1',
        subjectLabel: 'c1',
        showFrom: now.subtract(const Duration(hours: 1)),
        showUntil: now.add(const Duration(hours: 24)),
      );
      await pump(tester, cues: [tray]);

      expect(find.textContaining('Check the feed tray'), findsOneWidget);
    });

    testWidgets('is absent for another event type', (tester) async {
      await pump(tester, feeding: false);

      expect(find.byType(CareCueBanner), findsNothing);
    });
  });
}
