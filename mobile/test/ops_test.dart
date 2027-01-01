import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _Fresh implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Refuse implements MutationTransport {
  _Refuse(this.refused);
  final String refused;
  final sent = <String>[];

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    sent.add(record.localId);
    return record.localId == refused
        ? const MutationOutcome.conflict('held')
        : const MutationOutcome.success();
  }
}

class _Work extends FieldWorkController {
  _Work(super.ref, {List<CareCue> cues = const []}) {
    state = FieldWorkState(
      careCues: cues,
      groups: const [
        {'id': 'g1', 'name': 'Herd', 'headCount': 10, 'quarantined': true},
      ],
    );
  }
  final saved = <Map<String, Object?>>[];

  @override
  Future<String?> submitOp(
    OpsAction action,
    Map<String, Object?> values, {
    List<CapturedPhoto> photos = const [],
    String? replaceLocalId,
    void Function()? onPhotoFailed,
  }) async {
    saved.add(Map.of(values));
    return null;
  }

  @override
  Future<void> sync() async {}
}

final _now = DateTime.utc(2026, 4, 1, 8);

SyncRecord _record(String id, int minute, {required bool hold}) => SyncRecord(
  localId: id,
  tenantId: 'o',
  farmId: 'f',
  recordType: 'livestock_event',
  payload: {'group': 'g1', 'holdOnRefusal': hold, 'body': {}},
  createdAt: _now.add(Duration(minutes: minute)),
  updatedAt: _now,
  syncStatus: 'pending',
  idempotencyKey: id,
);

void main() {
  setUpAll(sqfliteFfiInit);

  test('blank reading is sent as missing, never 0; a measured 0 stays 0', () {
    final body = buildRequest(
      OpsAction.reading,
      {
        'zoneId': 'z',
        'date': '2026-04-01',
        'rainfallMm': const TriStateReadingValue.recorded(0),
        'tempMaxC': const TriStateReadingValue.missing(),
      },
      id: 'i',
      now: _now,
    ).body;

    expect(body['rainfallMm'], 0);
    expect(body['rainfallQuality'], 'measured');
    expect(body['tempMaxC'], isNull);
    expect(body['tempMaxQuality'], 'missing');
    expect(body.containsKey('soilMoistureQuality'), isFalse);
  });

  test('actual irrigation and a plan go to different endpoints', () {
    final actual = buildRequest(OpsAction.irrigation,
        {'zoneId': 'z', 'lineId': 'l', 'date': '2026-04-01', 'durationMin': '30'},
        id: 'i', now: _now);
    final plan = buildRequest(OpsAction.irrigationPlan,
        {'zoneId': 'z', 'date': '2026-04-02', 'plannedDepthMm': '5'},
        id: 'i', now: _now);

    expect(actual.path, '/irrigation-events');
    expect(actual.body['irrigationLineId'], 'l');
    expect(actual.body.containsKey('startTime'), isFalse);
    expect(plan.path, '/irrigation-plans');
    expect(plan.body['planDate'], '2026-04-02');
  });

  test('an actual start stays farm-local in the queued payload', () {
    final actual = buildRequest(OpsAction.irrigation, {
      'zoneId': 'z',
      'lineId': 'l',
      'date': '2027-01-03',
      'startTime': '00:15',
      'durationMin': '30',
    }, id: 'i', now: _now);
    expect(actual.body['eventDate'], '2027-01-03');
    expect(actual.body['startTime'], '00:15');
    expect(actual.body['durationMin'], 30);
    expect(actual.body.containsKey('startedAt'), isFalse);
  });

  test('scheduled irrigation requires a line and duration and preserves local time', () {
    const action = OpsAction.irrigationPlan;
    final values = <String, Object?>{
      'zoneId': 'z',
      'date': '2027-01-03',
      'plannedDepthMm': '5',
      'startTime': '08:15',
    };
    expect(invalidFields(action, values), ['lineId', 'durationMin']);
    values.addAll({'lineId': 'l', 'durationMin': '1441'});
    expect(invalidFields(action, values), ['durationMin']);
    values['durationMin'] = '30.5';
    expect(invalidFields(action, values), isEmpty);
    expect(buildRequest(action, values, id: 'i', now: _now).body, {
      'zoneId': 'z',
      'planDate': '2027-01-03',
      'plannedDepthMm': 5,
      'irrigationLineId': 'l',
      'startTime': '08:15',
      'durationMin': 30.5,
    });

    values.remove('startTime');
    expect(invalidFields(action, values), ['startTime']);
  });

  test('optional water v2 readings keep stored blanks and validate humidity', () {
    const action = OpsAction.reading;
    final values = <String, Object?>{
      'zoneId': 'z',
      'date': '2027-01-03',
      'tempMinC': const TriStateReadingValue.recorded(18, quality: 'estimated'),
      'rhMeanPct': const TriStateReadingValue.recorded(101),
      'et0ForecastMm': const TriStateReadingValue.missing(),
    };
    expect(invalidFields(action, values), ['rhMeanPct']);
    values['rhMeanPct'] = const TriStateReadingValue.recorded(0);
    expect(invalidFields(action, values), isEmpty);
    final body = buildRequest(action, values, id: 'i', now: _now).body;
    expect(body['tempMinC'], 18);
    expect(body['tempMinQuality'], 'estimated');
    expect(body['rhMeanPct'], 0);
    expect(body['rhMeanQuality'], 'measured');
    expect(body.containsKey('et0ForecastQuality'), isFalse);
  });

  test('hidden answers are not sent and required ones depend on the type', () {
    final values = <String, Object?>{'groupId': 'g', 'type': 'treatment', 'item': 'X'};
    expect(invalidFields(OpsAction.health, values), ['withdrawalDays']);
    values['withdrawalDays'] = '0';
    expect(invalidFields(OpsAction.health, values), isEmpty);

    values['type'] = 'health';
    final body = buildRequest(OpsAction.health, values, id: 'i', now: _now).body;
    expect(body.containsKey('item'), isFalse);
    expect(body.containsKey('withdrawalDays'), isFalse);
    expect(invalidFields(OpsAction.birthDeath, {'groupId': 'g', 'type': 'birth', 'head': '1.5'}), ['head']);
  });

  test('a refused treatment holds the herd; a refused output does not', () async {
    Future<List<String>> run({required bool hold}) async {
      final db = await LocalDatabase.open(
          factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
      await db.enqueue(_record('first', 0, hold: hold));
      await db.enqueue(_record('second', 1, hold: false));
      final transport = _Refuse('first');
      final engine = SyncEngine(db: db, tokenRefresher: _Fresh(), transport: transport);
      await engine.flushQueue();
      await engine.flushQueue();
      await db.close();
      return transport.sent;
    }

    expect(await run(hold: true), ['first']);
    expect(await run(hold: false), ['first', 'second']);
  });

  test('equipment logs: facility gets no meter actions, repair says if usable', () {
    expect(equipmentActions('facility'), [OpsAction.maintenance, OpsAction.equipmentFault]);
    expect(OpsAction.fuel.isLivestock, isFalse);

    final r = buildRequest(
      OpsAction.equipmentFault,
      {'equipmentId': 'e1', 'type': 'repair', 'description': 'fixed', 'backInService': 'yes', 'engineHours': ''},
      id: 'i',
      now: _now,
    );
    expect(r.path, '/equipment/e1/logs');
    expect(r.body['type'], 'repair');
    expect(r.body['backInService'], isTrue);
    expect(r.body.containsKey('engineHours'), isFalse);
  });

  testWidgets('the feeding form of a herd shows its hold-feed reminder', (tester) async {
    final now = DateTime.now().toUtc();
    final cue = CareCue(
      id: 'h',
      code: 'HOLD_FEED',
      subjectType: 'herd',
      subjectId: 'g1',
      subjectLabel: 'Herd',
      showFrom: now.subtract(const Duration(hours: 1)),
      showUntil: now.add(const Duration(hours: 24)),
      params: const {'reason': 'transport', 'plannedOn': '2027-01-10'},
    );
    await tester.pumpWidget(ProviderScope(
      overrides: [fieldWorkProvider.overrideWith((ref) => _Work(ref, cues: [cue]))],
      child: const MaterialApp(
        locale: Locale('en'),
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: OpsScreen(action: OpsAction.feed, initial: {'groupId': 'g1'}),
      ),
    ));
    await tester.pumpAndSettle();

    expect(find.textContaining('Hold feed, keep water available'), findsOneWidget);
  });

  testWidgets('held herd shows a warning and required fields block save', (tester) async {
    tester.view.physicalSize = const Size(800, 2000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    late _Work work;
    await tester.pumpWidget(ProviderScope(
      overrides: [fieldWorkProvider.overrideWith((ref) => work = _Work(ref))],
      child: const MaterialApp(
        locale: Locale('en'),
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: OpsScreen(action: OpsAction.weight),
      ),
    ));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Herd or flock *'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Herd (10)').last);
    await tester.pumpAndSettle();
    expect(find.textContaining('quarantine or withdrawal'), findsOneWidget);

    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(work.saved, isEmpty);
    expect(find.text('Fill this in with a valid value.'), findsOneWidget);
  });

  test('naming a tagged animal makes it one head and needs no count', () {
    for (final (action, values) in [
      (OpsAction.birthDeath, {'groupId': 'g1', 'type': 'mortality', 'animalId': 'a1'}),
      (OpsAction.output, {'groupId': 'g1', 'product': 'live_animal', 'animalId': 'a1'}),
    ]) {
      expect(invalidFields(action, values), isEmpty);
      final body = buildRequest(action, values, id: 'e1', now: _now).body;
      expect(body['animalId'], 'a1');
      expect(body['head'], 1);
    }
    // the "not a tagged animal" choice sends no animal and still needs a count
    final none = {'groupId': 'g1', 'type': 'mortality', 'animalId': ''};
    expect(invalidFields(OpsAction.birthDeath, none), ['head']);
    // a birth never names an animal
    final birth = buildRequest(
      OpsAction.birthDeath,
      {'groupId': 'g1', 'type': 'birth', 'head': '2', 'animalId': 'a1'},
      id: 'e2',
      now: _now,
    ).body;
    expect(birth.containsKey('animalId'), isFalse);
  });

  test('animals already reported, gone or in another herd are not offered', () {
    final work = FieldWorkState(
      animals: const [
        {'id': 'a1', 'groupId': 'g1', 'status': 'active'},
        {'id': 'a2', 'groupId': 'g1', 'status': 'dead'},
        {'id': 'a3', 'groupId': 'g2', 'status': 'active'},
        {'id': 'a4', 'groupId': 'g1', 'status': 'active'},
      ],
      records: [
        SyncRecord(
          localId: 'r1',
          tenantId: 'o',
          farmId: 'f',
          recordType: 'livestock_event',
          payload: const {'group': 'g1', 'body': {'animalId': 'a4'}},
          createdAt: _now,
          updatedAt: _now,
          syncStatus: 'pending',
          idempotencyKey: 'r1',
        ),
      ],
    );
    expect(work.taggedAnimals('g1').map((a) => a['id']), ['a1']);
  });

  test('feed with a picked item sends itemId and the unit of the item', () {
    final req = buildRequest(
      OpsAction.feed,
      {
        'groupId': 'g1',
        'itemId': 'i1',
        'item': 'Corn Feed',
        'quantity': '12.5',
        'uom': 'kg',
      },
      id: 'f1',
      now: _now,
    );
    expect(req.path, '/animal-groups/g1/events');
    expect(req.body['type'], 'feeding');
    expect(req.body['itemId'], 'i1');
    expect(req.body['uom'], 'kg');
    expect(req.body['quantity'], 12.5);
  });

  test('feed not in the list sends the typed name and no itemId', () {
    final req = buildRequest(
      OpsAction.feed,
      {
        'groupId': 'g1',
        'itemId': unlistedFeed,
        'item': 'jagung',
        'quantity': '5',
        'uom': 'piece',
      },
      id: 'f2',
      now: _now,
    );
    expect(req.path, '/animal-groups/g1/events');
    expect(req.body.containsKey('itemId'), isFalse);
    expect(req.body['item'], 'jagung');
    expect(req.body['uom'], 'piece');
  });

  test('a feeding queued by the old form is sent unchanged', () {
    final req = buildRequest(
      OpsAction.feed,
      {
        'groupId': 'g1',
        'item': 'Hay',
        'quantity': '8',
        'uom': 'kg',
      },
      id: 'f3',
      now: _now,
    );
    expect(req.path, '/animal-groups/g1/events');
    expect(req.body['type'], 'feeding');
    expect(req.body.containsKey('itemId'), isFalse);
    expect(req.body['item'], 'Hay');
    expect(req.body['uom'], 'kg');
    expect(req.body['quantity'], 8);
  });

}
