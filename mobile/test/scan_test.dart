import 'dart:convert';

import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/scan/nfc_reader.dart';
import 'package:bumi_mobile/features/scan/scan_screen.dart';
import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

const _penId = '00000000-0000-0000-0012-000000000201';
const _groupId = '00000000-0000-0000-0012-000000000301';
const _zoneId = '00000000-0000-0000-0012-000000000401';
const _lotId = '00000000-0000-0000-0012-000000000501';

class _FakeNfcReader implements NfcReader {
  _FakeNfcReader({required this.available});

  final bool available;
  void Function(String raw)? _onTag;
  bool stopped = false;

  @override
  Future<bool> isAvailable() async => available;

  @override
  Future<void> start(void Function(String raw) onTag) async {
    _onTag = onTag;
  }

  @override
  Future<void> stop() async {
    stopped = true;
    _onTag = null;
  }

  @override
  Future<NfcWriteResult> writeUri(String uri) async {
    lastWrittenUri = uri;
    return writeResult;
  }

  String? lastWrittenUri;
  NfcWriteResult writeResult = NfcWriteResult.written;

  void emit(String raw) => _onTag?.call(raw);
}

class _Session extends SessionController {
  _Session(super.ref) {
    state = const SessionState(
      isAuthenticated: true,
      userId: 'u1',
      activeFarmId: 'f1',
      farms: [
        BootstrapFarm(
          id: 'f1',
          organizationId: 'o1',
          code: 'F1',
          name: 'Farm One',
          timezone: 'Asia/Jakarta',
          role: 'field_operator',
          scopes: ['livestock'],
          enabledModules: {'livestock': true},
        ),
      ],
    );
  }
}

class _StaticWork extends FieldWorkController {
  _StaticWork(super.ref, FieldWorkState initial) {
    state = initial;
  }
}

void main() {
  test('ScanTarget accepts pen UUIDs and rejects invalid values', () {
    final target = ScanTarget.parse('bumi://v1/pen/${_penId.toUpperCase()}');
    expect(target?.type, 'pen');
    expect(target?.id, _penId);
    expect(ScanTarget.parse('https://example.com/pen/$_penId'), isNull);
    expect(ScanTarget.parse('bumi://v1/pen/not-a-uuid'), isNull);
    expect(ScanTarget.parse('bumi://v1/unknown/$_penId'), isNull);
  });

  test('ScanTarget accepts a manure lot sticker and rejects a bad id', () {
    final target = ScanTarget.parse('bumi://v1/manure_lot/${_lotId.toUpperCase()}');
    expect(target?.type, 'manure_lot');
    expect(target?.id, _lotId);
    expect(ScanTarget.parse('bumi://v1/manure_lot/not-a-uuid'), isNull);
    expect(ScanTarget.parse('bumi://v1/manure_lot/'), isNull);
  });

  test('actionsFor manure lot offers digester feed only for usable stock', () {
    const target = ScanTarget('manure_lot', _lotId);
    FieldWorkState work({bool held = false, num onHand = 5}) => FieldWorkState(
      manureLots: [
        {'id': _lotId, 'lotCode': 'MNR-1', 'held': held, 'onHand': onHand},
      ],
      digesters: const [
        {'id': 'd1'},
      ],
    );
    expect(actionsFor(target, const FieldWorkState(), (_) => true), isNull);
    expect(actionsFor(target, work(), (_) => false), isNull);
    final found = actionsFor(target, work(), (s) => s == 'livestock')!;
    expect(found.name, 'MNR-1');
    expect(found.routes, [(OpsAction.digesterFeed, '/ops/digesterFeed?lotId=$_lotId')]);
    expect(actionsFor(target, work(held: true), (_) => true)!.routes, isEmpty);
    expect(actionsFor(target, work(onHand: 0), (_) => true)!.routes, isEmpty);
  });

  test('decodeNdefRecord handles URI, text, absolute URI and malformed payloads', () {
    final penUri = 'bumi://v1/pen/$_penId';
    expect(
      decodeNdefRecord(
        tnf: 1,
        type: const [0x55],
        payload: [0x00, ...utf8.encode(penUri)],
      ),
      penUri,
    );
    expect(
      decodeNdefRecord(
        tnf: 1,
        type: const [0x55],
        payload: [0x04, ...utf8.encode('example.com/a')],
      ),
      'https://example.com/a',
    );
    final zoneUri = 'bumi://v1/zone/$_zoneId';
    expect(
      decodeNdefRecord(
        tnf: 1,
        type: const [0x54],
        payload: [0x02, ...utf8.encode('en'), ...utf8.encode(zoneUri)],
      ),
      zoneUri,
    );
    final groupUri = 'bumi://v1/group/$_groupId';
    expect(
      decodeNdefRecord(
        tnf: 3,
        type: utf8.encode('U'),
        payload: utf8.encode(groupUri),
      ),
      groupUri,
    );
    expect(decodeNdefRecord(tnf: 1, type: const [0x55], payload: const []), isNull);
    expect(
      decodeNdefRecord(tnf: 1, type: const [0x54], payload: const [0x05, 0x65]),
      isNull,
    );
    expect(
      decodeNdefRecord(tnf: 1, type: const [0x55], payload: const [0x00, 0xFF, 0xFE]),
      isNull,
    );
    expect(
      decodeNdefRecords([
        (tnf: 1, type: const [0x55], payload: [0x04, ...utf8.encode('bumi.id')]),
        (tnf: 1, type: const [0x55], payload: [0x00, ...utf8.encode(penUri)]),
      ]),
      penUri,
    );
  });

  test('actionsFor pen handles scope, empty pen, and groups inside pen', () {
    const emptyPenState = FieldWorkState(
      pens: [
        {'id': _penId, 'code': 'P-01', 'name': 'North Barn'},
      ],
    );
    const target = ScanTarget('pen', _penId);
    expect(actionsFor(target, const FieldWorkState(), (_) => true), isNull);
    expect(actionsFor(target, emptyPenState, (_) => false), isNull);

    final emptyResult = actionsFor(target, emptyPenState, (s) => s == 'livestock')!;
    expect(emptyResult.name, 'P-01 · North Barn');
    expect(emptyResult.routes, [(OpsAction.movement, '/ops/movement?toPenId=$_penId')]);

    const occupiedState = FieldWorkState(
      pens: [
        {'id': _penId, 'code': 'P-01', 'name': 'North Barn'},
      ],
      groups: [
        {'id': _groupId, 'name': 'Dairy A', 'penId': _penId},
      ],
    );
    final occupied = actionsFor(target, occupiedState, (s) => s == 'livestock')!;
    expect(occupied.routes.first, (OpsAction.movement, '/ops/movement?toPenId=$_penId'));
    expect(
      occupied.routes.map((r) => r.$2),
      containsAll([
        '/ops/feed?groupId=$_groupId',
        '/ops/weight?groupId=$_groupId',
        '/ops/health?groupId=$_groupId',
        '/ops/output?groupId=$_groupId',
        '/ops/birthDeath?groupId=$_groupId',
      ]),
    );
    expect(occupied.subtitles['/ops/feed?groupId=$_groupId'], 'Dairy A');
  });

  testWidgets('closing the ear tag lookup does not use a disposed text box', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          nfcReaderProvider.overrideWithValue(_FakeNfcReader(available: false)),
          sessionControllerProvider.overrideWith(_Session.new),
          fieldWorkProvider.overrideWith((ref) => _StaticWork(ref, const FieldWorkState())),
        ],
        child: MaterialApp.router(
          theme: buildAppTheme(),
          localizationsDelegates: bumiLocalizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          routerConfig: GoRouter(routes: [GoRoute(path: '/', builder: (_, _) => const ScanScreen())]),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('Ear tag / RFID lookup'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'A1');
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();

    expect(tester.takeException(), isNull);
  });

  testWidgets('ScanScreen reads NFC tags and shows pen sheet or invalid notice', (tester) async {
    final nfc = _FakeNfcReader(available: true);
    const work = FieldWorkState(
      pens: [
        {'id': _penId, 'code': 'P-01', 'name': 'North Barn'},
      ],
      groups: [
        {'id': _groupId, 'name': 'Dairy A', 'penId': _penId},
      ],
    );

    final router = GoRouter(
      routes: [
        GoRoute(path: '/', builder: (_, _) => const ScanScreen()),
        GoRoute(
          path: '/ops/:action',
          builder: (_, state) => Scaffold(body: Text('route:${state.uri}')),
        ),
      ],
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          nfcReaderProvider.overrideWithValue(nfc),
          sessionControllerProvider.overrideWith(_Session.new),
          fieldWorkProvider.overrideWith((ref) => _StaticWork(ref, work)),
        ],
        child: MaterialApp.router(
          theme: buildAppTheme(),
          localizationsDelegates: bumiLocalizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          routerConfig: router,
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('NFC ready'), findsOneWidget);
    expect(
      find.text('Point camera at a Bumi QR label or tap an NFC tag'),
      findsOneWidget,
    );

    nfc.emit('bumi://v1/pen/$_penId');
    await tester.pumpAndSettle();
    expect(find.text('P-01 · North Barn'), findsOneWidget);
    expect(find.text('Dairy A'), findsWidgets);

    Navigator.of(tester.element(find.text('P-01 · North Barn'))).pop();
    await tester.pumpAndSettle();

    nfc.emit('https://example.com');
    await tester.pump();
    expect(find.text('Not a Bumi label.'), findsOneWidget);
    await tester.pump(const Duration(seconds: 3));
  });

  testWidgets('OpsScreen movement prefills toPenId from scan route', (tester) async {
    const work = FieldWorkState(
      pens: [
        {'id': _penId, 'code': 'P-01', 'name': 'North Barn'},
      ],
      groups: [
        {'id': _groupId, 'name': 'Dairy A', 'penId': null},
      ],
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionControllerProvider.overrideWith(_Session.new),
          fieldWorkProvider.overrideWith((ref) => _StaticWork(ref, work)),
        ],
        child: MaterialApp(
          theme: buildAppTheme(),
          localizationsDelegates: bumiLocalizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: const OpsScreen(
            action: OpsAction.movement,
            initial: {'toPenId': _penId},
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('North Barn'), findsWidgets);
  });
}
