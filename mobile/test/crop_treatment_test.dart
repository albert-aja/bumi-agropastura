import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/theme/enum_formatter.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/app_localizations_en.dart';
import 'package:bumi_mobile/l10n/app_localizations_id.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _Fresh implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Sent implements MutationTransport {
  final records = <SyncRecord>[];

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    records.add(record);
    return const MutationOutcome.success();
  }
}

class _Work extends FieldWorkController {
  _Work(super.ref) {
    state = const FieldWorkState(
      zones: [
        {'id': 'z1', 'code': 'A', 'name': 'North', 'activePhiUntilDate': '2999-01-01'},
        {'id': 'z2', 'code': 'B', 'name': 'South', 'activePhiUntilDate': null},
      ],
    );
  }

  @override
  Future<void> sync() async {}
}

final _now = DateTime(2026, 4, 1, 8);

SyncRecord _queued(String id, int minute, OpsRequest r, {String status = 'pending'}) => SyncRecord(
  localId: id,
  tenantId: 'o',
  farmId: 'f',
  recordType: r.recordType,
  payload: {'group': r.group, 'path': '/farms/f${r.path}', 'body': r.body},
  createdAt: _now.add(Duration(minutes: minute)),
  updatedAt: _now,
  syncStatus: status,
  idempotencyKey: id,
);

OpsRequest _spray(String days, {DateTime? at}) => buildRequest(
  OpsAction.cropTreatment,
  {'zoneId': 'z2', 'productName': ' Spray X ', 'phiDays': days},
  id: 'i',
  now: at ?? _now,
);

void main() {
  setUpAll(sqfliteFfiInit);

  test('days to harvest is required, whole and not negative; blank is never 0', () {
    final values = <String, Object?>{'zoneId': 'z', 'productName': 'Spray X'};
    expect(invalidFields(OpsAction.cropTreatment, values), ['phiDays']);
    for (final bad in ['', '-1', '1.5', 'x']) {
      expect(invalidFields(OpsAction.cropTreatment, {...values, 'phiDays': bad}), ['phiDays'], reason: bad);
    }
    expect(invalidFields(OpsAction.cropTreatment, {...values, 'phiDays': '0'}), isEmpty);
    expect(OpsAction.cropTreatment.isLivestock, isFalse);
    expect(OpsAction.cropTreatment.isEquipment, isFalse);
  });

  test('a treatment goes to its zone with the device time', () {
    final r = _spray('14');
    expect(r.recordType, 'crop_treatment');
    expect(r.path, '/zones/z2/treatments');
    expect(r.group, 'z2');
    expect(r.body, {'productName': 'Spray X', 'phiDays': 14, 'appliedAt': _now.toUtc().toIso8601String()});
    expect(policyForRecordType(r.recordType), ConflictPolicy.appendOnly);
  });

  test('queued offline, then sent once with its key and before the later harvest', () async {
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    await db.enqueue(_queued('spray', 0, _spray('14')));
    final harvest = buildRequest(OpsAction.harvest, {'zoneId': 'z2', 'quantity': '5', 'uom': 'kg'},
        id: 'h', now: _now);
    await db.enqueue(_queued('harvest', 1, harvest));
    final transport = _Sent();
    final engine = SyncEngine(db: db, tokenRefresher: _Fresh(), transport: transport);

    await engine.flushQueue();
    await engine.flushQueue();
    await db.close();

    expect(transport.records.map((r) => r.localId), ['spray', 'harvest']);
    expect(transport.records.first.idempotencyKey, 'spray');
  });

  test('a harvest warning comes from the server date or a treatment still queued', () {
    const zones = [
      {'id': 'z1', 'activePhiUntilDate': '2026-04-10'},
      {'id': 'z2', 'activePhiUntilDate': null},
    ];
    String? until(String zone, List<SyncRecord> records, [DateTime? now]) =>
        phiHoldUntil(zones: zones, records: records, zoneId: zone, now: now ?? _now);

    expect(until('z1', const []), '2026-04-10');
    expect(until('z1', const [], DateTime(2026, 4, 11)), isNull);
    expect(until('z2', const []), isNull);
    expect(until('z2', [_queued('s', 0, _spray('14'))]), '2026-04-15');
    expect(until('z2', [_queued('s', 0, _spray('14'), status: 'synced')]), isNull);
    expect(until('z1', [_queued('s', 0, _spray('14'))]), '2026-04-10');
  });

  testWidgets('harvest form warns for a held zone and still saves', (tester) async {
    tester.view.physicalSize = const Size(800, 2000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(ProviderScope(
      overrides: [fieldWorkProvider.overrideWith(_Work.new)],
      child: const MaterialApp(
        locale: Locale('en'),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: OpsScreen(action: OpsAction.harvest, initial: {'zoneId': 'z1'}),
      ),
    ));
    await tester.pumpAndSettle();

    expect(find.textContaining('2999-01-01'), findsOneWidget);
    expect(tester.widget<FilledButton>(find.byType(FilledButton)).onPressed, isNotNull);
  });

  test('alert codes read as words in both languages', () {
    for (final code in const [
      'PHI_HOLD_ACTIVE',
      'PHI_CONFLICT_ON_HARVEST',
      'RETROACTIVE_PHI_CONFLICT',
      'RETROACTIVE_WITHDRAWAL_CONFLICT',
    ]) {
      for (final l10n in [AppLocalizationsEn(), AppLocalizationsId()]) {
        expect(describeEnum(l10n, code).label, isNot(code), reason: code);
      }
    }
    expect(describeEnum(AppLocalizationsEn(), 'SOMETHING_NEW').label, 'Something New');
  });
}
