import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/care/care_cue_banner.dart';
import 'package:bumi_mobile/features/passport/asset_passport_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

class _Server implements HttpClientAdapter {
  _Server(this.body, {this.status = 200});
  final Map<String, Object?> body;
  final int status;

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? stream, Future<void>? cancel) async =>
      ResponseBody.fromString(jsonEncode(body), status, headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      });

  @override
  void close({bool force = false}) {}
}

ApiClient _client(_Server server) =>
    ApiClient(tokenProvider: () async => 't', dio: Dio()..httpClientAdapter = server);

Map<String, Object?> _json(String code, {String subjectId = 's1', bool placeholder = false}) => {
  'id': '$code:$subjectId:2027-01-10T00:00:00Z',
  'code': code,
  'subjectType': 'herd',
  'subjectId': subjectId,
  'subjectLabel': 'Pen 1 heifers with a rather long herd name',
  'showFrom': '2027-01-10T00:00:00Z',
  'showUntil': '2027-01-11T00:00:00Z',
  'params': <String, Object?>{},
  'placeholder': placeholder,
};

CareCue _cue(String code, {String subjectId = 's1', bool placeholder = false}) =>
    CareCue.fromJson(_json(code, subjectId: subjectId, placeholder: placeholder));

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });
  setUp(() => careCueTexts['test.long'] = (l10n, cue) =>
      'A long care reminder that needs several lines on a narrow phone screen for ${cue.subjectLabel}.');
  tearDown(() => careCueTexts.remove('test.long'));

  group('activeCues', () {
    final cue = _cue('a');

    test('includes showFrom and excludes showUntil', () {
      expect(activeCues([cue], cue.showFrom), [cue]);
      expect(activeCues([cue], cue.showUntil), isEmpty);
      expect(activeCues([cue], cue.showFrom.subtract(const Duration(seconds: 1))), isEmpty);
    });

    test('filters by subject', () {
      final other = _cue('a', subjectId: 's2');
      expect(activeCues([cue, other], cue.showFrom, subjectId: 's2'), [other]);
    });
  });

  group('download', () {
    late LocalDatabase db;
    setUp(() async {
      db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    });
    tearDown(() => db.close());

    test('caches the cues with their time and spray hours', () async {
      await pullCareCues(
        api: _client(_Server({
          'generatedAt': '2027-01-09T08:00:00Z',
          'recentSprayHours': 24,
          'cues': [_json('a')],
        })),
        db: db,
        farmId: 'f',
      );

      final cached = await readCareCues(db, 'f');
      expect(cached.cues.single.code, 'a');
      expect(cached.asOf, DateTime.utc(2027, 1, 9, 8));
      expect(cached.recentSprayHours, 24);
    });

    test('a 404 from an older server keeps the cached list and does not fail', () async {
      await pullCareCues(
        api: _client(_Server({'generatedAt': '2027-01-09T08:00:00Z', 'cues': [_json('a')]})),
        db: db,
        farmId: 'f',
      );

      await pullCareCues(api: _client(_Server({}, status: 404)), db: db, farmId: 'f');

      expect((await readCareCues(db, 'f')).cues, hasLength(1));
    });

    test('any other error fails the step', () async {
      expect(
        () => pullCareCues(api: _client(_Server({}, status: 500)), db: db, farmId: 'f'),
        throwsA(isA<DioException>()),
      );
    });
  });

  group('CareCueBanner', () {
    testWidgets('an unknown code draws nothing', (tester) async {
      await tester.pumpWidget(wrapUi(CareCueBanner(cues: [_cue('from.a.newer.server')], asOf: DateTime.utc(2027))));
      await tester.pumpAndSettle();

      expect(tester.getSize(find.byType(CareCueBanner)).height, 0);
    });

    testWidgets('fits 360x640 at text scale 1.5', (tester) async {
      tester.view.physicalSize = const Size(360, 640);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);

      await tester.pumpWidget(wrapUi(
        ListView(children: [
          CareCueBanner(cues: [_cue('test.long', placeholder: true)], asOf: DateTime.utc(2027, 1, 9, 8)),
        ]),
        textScale: 1.5,
      ));
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull);
      expect(find.textContaining('A long care reminder'), findsOneWidget);
      expect(find.text('Not yet confirmed by an expert'), findsOneWidget);
      expect(find.textContaining('As of'), findsOneWidget);
    });
  });

  group('CareTodaySection', () {
    testWidgets('shows five cues until "Show all"', (tester) async {
      tester.view.physicalSize = const Size(360, 640);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final cues = [for (var i = 0; i < 7; i++) _cue('test.long', subjectId: 's$i')];

      await tester.pumpWidget(wrapUi(
        SingleChildScrollView(child: CareTodaySection(cues: cues)),
        textScale: 1.5,
      ));
      await tester.pumpAndSettle();

      expect(find.byType(ListTile), findsNWidgets(5));
      await tester.ensureVisible(find.text('Show all'));
      await tester.tap(find.text('Show all'));
      await tester.pumpAndSettle();
      expect(find.byType(ListTile), findsNWidgets(7));
      expect(tester.takeException(), isNull);
    });

    testWidgets('hides itself when no cue has a known code', (tester) async {
      await tester.pumpWidget(wrapUi(CareTodaySection(cues: [_cue('unknown')])));
      await tester.pumpAndSettle();

      expect(tester.getSize(find.byType(CareTodaySection)).height, 0);
    });
  });

  testWidgets('the passport shows the cached cues of a subject it cannot download', (tester) async {
    final now = DateTime.now().toUtc();
    final cue = CareCue.fromJson({
      ..._json('test.long'),
      'showFrom': now.subtract(const Duration(hours: 1)).toIso8601String(),
      'showUntil': now.add(const Duration(hours: 1)).toIso8601String(),
    });

    await tester.pumpWidget(wrapRoutes(
      [
        GoRoute(
          path: '/home',
          builder: (_, _) => const AssetPassportScreen(assetType: 'herd', assetId: 's1'),
        ),
      ],
      state: session(),
      work: FieldWorkState(careCues: [cue]),
    ));
    await tester.pumpAndSettle();

    expect(find.byType(CareCueBanner), findsOneWidget);
    expect(find.textContaining('A long care reminder'), findsOneWidget);
  });

  group('localSprayCues', () {
    final applied = DateTime.utc(2027, 1, 10, 8);

    SyncRecord spray({Object? rei = 24, String status = 'pending'}) => SyncRecord(
      localId: 'r-$rei-$status',
      tenantId: 'o',
      farmId: 'f',
      recordType: 'crop_treatment',
      payload: {
        'group': 'z1',
        'body': {'appliedAt': applied.toIso8601String(), 'productName': 'Copper', 'reiHours': ?rei},
      },
      createdAt: applied,
      updatedAt: applied,
      syncStatus: status,
      idempotencyKey: 'k-$rei-$status',
    );

    test('a queued spray gives the cue the server would', () {
      final cue = localSprayCues([spray()]).single;

      expect(cue.code, 'REENTRY_CAUTION');
      expect(cue.subjectType, 'zone');
      expect(cue.subjectId, 'z1');
      expect(cue.showFrom, applied);
      expect(cue.showUntil, applied.add(const Duration(hours: 24)));
      expect(cue.params['product'], 'Copper');
    });

    test('an untimed spray counts only with configured hours; zero and refused sprays give none', () {
      expect(localSprayCues([spray(rei: null)]), isEmpty);
      expect(localSprayCues([spray(rei: null)], recentSprayHours: 24).single.code, 'RECENT_SPRAY_NO_REENTRY');
      expect(localSprayCues([spray(rei: 0)], recentSprayHours: 24), isEmpty);
      expect(localSprayCues([spray(status: 'conflict')]), isEmpty);
    });

    test('a spray is not shown twice around its sync', () {
      final local = localSprayCues([spray()]);

      expect(localSprayCues([spray(status: 'synced')]), isEmpty);
      expect(withLocalSprayCues(local, local), hasLength(1));
    });
  });

  testWidgets('the zone passport warns when the spray list is more than a day old', (tester) async {
    await tester.pumpWidget(wrapRoutes(
      [
        GoRoute(
          path: '/home',
          builder: (_, _) => const AssetPassportScreen(assetType: 'zone', assetId: 'z1'),
        ),
      ],
      state: session(),
      // offline, the passport of a zone is built from the cached zone list
      work: FieldWorkState(
        zones: const [{'id': 'z1', 'code': 'Z1', 'name': 'Corn field 1'}],
        careCuesAt: DateTime.now().subtract(const Duration(hours: 25)),
      ),
    ));
    await tester.pumpAndSettle();

    expect(find.textContaining('Spray information last updated'), findsOneWidget);
  });

  testWidgets('a critical stage names the crop, now and when expected', (tester) async {
    CareCue stage(String? expectedOn) => CareCue(
      id: 'stage:$expectedOn',
      code: criticalStage,
      subjectType: 'zone',
      subjectId: 'z1',
      subjectLabel: 'Corn field 1',
      showFrom: DateTime.utc(2020),
      showUntil: DateTime.utc(2100),
      params: {'cropName': 'Corn', 'kind': 'silking', 'expectedOn': expectedOn},
    );

    await tester.pumpWidget(wrapUi(CareCueBanner(cues: [stage(null), stage('2027-01-06')])));

    expect(find.text('Corn is silking. Check with your supervisor before spraying.'), findsOneWidget);
    expect(find.textContaining('Corn: silking expected'), findsOneWidget);
  });
}
