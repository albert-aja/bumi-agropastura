import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/gate/gate_check_in_screen.dart';
import 'package:bumi_mobile/features/gate/gate_pass.dart';
import 'package:bumi_mobile/features/scan/nfc_reader.dart';
import 'package:bumi_mobile/features/scan/scan_screen.dart';
import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

final l10n = lookupAppLocalizations(const Locale('en'));
const _asset = 'bumi://v1/zone/00000000-0000-0000-0000-000000000001';

class _Nfc implements NfcReader {
  void Function(String raw)? onTag;

  @override
  Future<bool> isAvailable() async => true;

  @override
  Future<void> start(void Function(String raw) tag) async => onTag = tag;

  @override
  Future<void> stop() async => onTag = null;

  @override
  Future<NfcWriteResult> writeUri(String uri) async => NfcWriteResult.unavailable;
}

class _Recording extends FakeWork {
  _Recording(super.ref, this.sent);

  final List<Map<String, Object?>> sent;

  @override
  Future<void> submitGateCheckIn(Map<String, Object?> body) async => sent.add(body);
}

Future<LocalDatabase> _openDb(WidgetTester tester) async => (await tester.runAsync(() async {
  final db = await LocalDatabase.open(factory: databaseFactoryFfiNoIsolate, pathOverride: inMemoryDatabasePath);
  addTearDown(db.close);
  return db;
}))!;

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
    await tester.pumpAndSettle();
  }
}

Future<List<Map<String, Object?>>> _open(WidgetTester tester, {String? scanned, bool moduleOn = true}) async {
  tester.view.physicalSize = const Size(800, 3000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final sent = <Map<String, Object?>>[];
  final db = await _openDb(tester);
  final router = GoRouter(routes: [
    GoRoute(path: '/', builder: (_, _) => const Scaffold()),
    GoRoute(path: '/gate', builder: (_, _) => GateCheckInScreen(scanned: scanned)),
  ]);
  await tester.pumpWidget(ProviderScope(
    overrides: [
      sessionControllerProvider.overrideWith((ref) => FakeSession(
        ref,
        session(active: farm(modules: {'health_biosecurity': moduleOn})),
      )),
      localDatabaseProvider.overrideWith((ref) async => db),
      fieldWorkProvider.overrideWith((ref) => _Recording(ref, sent)),
    ],
    child: MaterialApp.router(
      routerConfig: router,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
    ),
  ));
  router.push('/gate');
  await _settle(tester);
  return sent;
}

String _value(WidgetTester tester, String key) =>
    tester.widget<TextField>(find.byKey(ValueKey('gate-$key'))).controller!.text;

void main() {
  setUpAll(sqfliteFfiInit);

  group('GatePass', () {
    test('reads the gate link', () {
      final pass = GatePass.parse(
        'bumi://gate/v1?farm=F&gate=GATE-N&plate=bk%201234%20xy&org=Feed%20Co&cat=feed_truck&risk=PMK,ASF',
      )!;
      expect(pass.plate, 'BK 1234 XY');
      expect(pass.gateCode, 'GATE-N');
      expect(pass.organizationName, 'Feed Co');
      expect(pass.category, 'feed_truck');
      expect(pass.riskFocus, ['PMK', 'ASF']);
    });

    test('reads the JSON envelope and maps unknown values', () {
      final pass = GatePass.parse(
        '{"v":1,"kind":"biosecurity_gate","farmId":"x","visitorCategory":"pilot","riskFocus":["FLU"]}',
      )!;
      expect(pass.category, 'other');
      expect(pass.riskFocus, ['GENERAL']);
      expect(pass.plate, isNull);
    });

    test('reads a bare plate and nothing else from it', () {
      final pass = GatePass.parse('  bk  1234 xy ')!;
      expect(pass.plate, 'BK 1234 XY');
      expect(pass.category, isNull);
      expect(pass.reference, isNull);
    });

    test('refuses links, control characters, long text and asset labels', () {
      for (final bad in [
        'javascript:alert(1)',
        'https://example.com/1',
        'bumi://gate/v2?plate=BK1',
        'BK\u00001234',
        'bumi://gate/v1?plate=${'A' * 1100}',
        '{"kind":"biosecurity_gate"',
        '',
        _asset,
      ]) {
        expect(GatePass.parse(bad), isNull, reason: bad);
      }
    });

    test('asset labels still parse as before', () {
      expect(ScanTarget.parse(_asset)!.type, 'zone');
      expect(ScanTarget.parse('bumi://gate/v1?plate=BK1'), isNull);
    });

    test('knows a pass for another farm', () {
      expect(const GatePass(farmId: 'ABC').isForAnotherFarm('abc'), isFalse);
      expect(const GatePass(farmId: 'abd').isForAnotherFarm('abc'), isTrue);
      expect(const GatePass().isForAnotherFarm('abc'), isFalse);
    });
  });

  test('a queued gate check-in is append-only', () {
    expect(policyForRecordType(gateCheckInType), ConflictPolicy.appendOnly);
  });

  testWidgets('a pass fills the form without confirming the wheel dip or sending', (tester) async {
    final sent = await _open(tester, scanned: 'bumi://gate/v1?farm=f&plate=BK1234XY&cat=feed_truck&risk=ASF');

    expect(_value(tester, 'vehiclePlate'), 'BK1234XY');
    expect(find.text(l10n.gateCategoryFeedTruck), findsOneWidget);
    expect(tester.widget<SwitchListTile>(find.byType(SwitchListTile)).value, isFalse);
    expect(sent, isEmpty);

    await tester.tap(find.text(l10n.gateCheckIn).last);
    await _settle(tester);
    expect(sent.single['vehiclePlate'], 'BK1234XY');
    expect(sent.single['wheelDipVerified'], false);
    expect(sent.single['priorFarmVisited'], isNull);
    expect(sent.single['riskFocus'], ['ASF']);
    expect(sent.single['sourceClient'], 'mobile');
  });

  testWidgets('a pass for another farm fills nothing', (tester) async {
    await _open(tester, scanned: 'bumi://gate/v1?farm=other&plate=BK1234XY');

    expect(find.text(l10n.gateWrongFarmTitle), findsOneWidget);
    expect(_value(tester, 'vehiclePlate'), isEmpty);
  });

  testWidgets('unreadable text leaves the plate to be typed', (tester) async {
    await _open(tester, scanned: 'https://example.com');

    expect(find.text(l10n.gateScanUnreadable), findsOneWidget);
    expect(_value(tester, 'vehiclePlate'), isEmpty);
  });

  testWidgets('the screen is closed when the health module is off', (tester) async {
    await _open(tester, moduleOn: false);

    expect(find.text(l10n.gateUnavailable), findsOneWidget);
    expect(find.byType(TextField), findsNothing);
  });

  for (final moduleOn in [true, false]) {
    testWidgets('the main scanner ${moduleOn ? 'opens' : 'ignores'} a gate pass', (tester) async {
      final nfc = _Nfc();
      const pass = 'bumi://gate/v1?plate=BK1';
      final router = GoRouter(routes: [
        GoRoute(path: '/', builder: (_, _) => const ScanScreen()),
        GoRoute(path: '/gate', builder: (_, state) => Scaffold(body: Text('gate:${state.extra}'))),
      ]);
      await tester.pumpWidget(ProviderScope(
        overrides: [
          nfcReaderProvider.overrideWithValue(nfc),
          sessionControllerProvider.overrideWith((ref) => FakeSession(
            ref,
            session(active: farm(modules: {'health_biosecurity': moduleOn})),
          )),
          fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
        ],
        child: MaterialApp.router(
          routerConfig: router,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
        ),
      ));
      await tester.pumpAndSettle();

      nfc.onTag!(pass);
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));

      expect(find.text('gate:$pass'), moduleOn ? findsOneWidget : findsNothing);
      expect(find.text(l10n.scanNotBumi), moduleOn ? findsNothing : findsOneWidget);
      await tester.pump(const Duration(seconds: 3));
      await tester.pumpAndSettle();
    });
  }
}
