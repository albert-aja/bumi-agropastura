import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_models.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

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
}
