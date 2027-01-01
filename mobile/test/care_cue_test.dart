import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/care/care_cue_banner.dart';
import 'package:bumi_mobile/features/passport/asset_passport_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:bumi_mobile/features/work/work_order_screen.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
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

    test('a re-entry cue shows even when the phone clock is behind its start', () {
      for (final code in [reentryCaution, recentSprayNoReentry]) {
        final spray = _cue(code);
        expect(activeCues([spray], spray.showFrom.subtract(const Duration(hours: 3))), [spray]);
        expect(activeCues([spray], spray.showUntil), isEmpty);
      }
    });

    test('a fast phone clock does not end a re-entry cue early', () {
      for (final code in [reentryCaution, recentSprayNoReentry]) {
        final spray = _cue(code);
        final serverAsOf = spray.showUntil.subtract(const Duration(hours: 2));
        // Phone clock is 6 hours ahead of server at fetch time
        final fetchedAt = serverAsOf.add(const Duration(hours: 6));
        // 1 hour later in real time: server time is still 1h before showUntil,
        // even though phone clock reads 5h past showUntil.
        final localNow = fetchedAt.add(const Duration(hours: 1));
        expect(
          activeCues([spray], localNow, serverAsOf: serverAsOf, fetchedAt: fetchedAt),
          [spray],
        );
        // 2 hours later in real time: server time hits showUntil -> expires.
        final localExpired = fetchedAt.add(const Duration(hours: 2));
        expect(
          activeCues([spray], localExpired, serverAsOf: serverAsOf, fetchedAt: fetchedAt),
          isEmpty,
        );
        // Clock jumped backwards after fetch -> falls back to serverAsOf (still active).
        final localBack = fetchedAt.subtract(const Duration(hours: 3));
        expect(
          activeCues([spray], localBack, serverAsOf: serverAsOf, fetchedAt: fetchedAt),
          [spray],
        );
        expect(hasClockSkew(serverAsOf: serverAsOf, fetchedAt: fetchedAt), isTrue);
        expect(
          hasClockSkew(serverAsOf: serverAsOf, fetchedAt: serverAsOf.add(const Duration(minutes: 2))),
          isFalse,
        );
      }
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

    Future<void> pull(Map<String, Object?> answer) => pullCareCues(
      api: _client(_Server({'generatedAt': '2027-01-09T08:00:00Z', 'cues': <Object>[], ...answer})),
      db: db,
      farmId: 'f',
    );

    test('a failed spray rule keeps the old spray cues and says they are unavailable', () async {
      await pull({'cues': [_json(reentryCaution, subjectId: 'z1'), _json('a')]});

      await pull({'failedFamilies': ['spray'], 'cues': [_json('b')]});

      var cached = await readCareCues(db, 'f');
      expect(cached.cues.map((c) => c.code), unorderedEquals([reentryCaution, 'b']));
      expect(cached.spray, SprayInfo.unavailable);

      await pull({'failedFamilies': <Object>[], 'sprayVisible': true});

      cached = await readCareCues(db, 'f');
      expect(cached.cues, isEmpty);
      expect(cached.spray, SprayInfo.shown);
    });

    test('spray information the server withholds is marked as not visible', () async {
      await pull({'sprayVisible': false});

      expect((await readCareCues(db, 'f')).spray, SprayInfo.hidden);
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

  group('zone banner', () {
    const unavailable = 'Spray information unavailable. Ask your supervisor.';
    const hidden = 'Spray information is not visible to you. Ask your supervisor.';

    Future<void> pump(WidgetTester tester, {DateTime? asOf, SprayInfo spray = SprayInfo.shown}) async {
      await tester.pumpWidget(wrapUi(CareCueBanner(cues: const [], asOf: asOf, zone: true, spray: spray)));
      await tester.pumpAndSettle();
    }

    testWidgets('with no list yet asks the supervisor', (tester) async {
      await pump(tester);

      expect(find.text(unavailable), findsOneWidget);
    });

    testWidgets('after a failed spray rule shows no "As of" time', (tester) async {
      await pump(tester, asOf: DateTime.now(), spray: SprayInfo.unavailable);

      expect(find.text(unavailable), findsOneWidget);
      expect(find.textContaining('As of'), findsNothing);
    });

    testWidgets('without the crop scope says it is not visible and shows no "As of" time', (tester) async {
      await pump(tester, asOf: DateTime.now(), spray: SprayInfo.hidden);

      expect(find.text(hidden), findsOneWidget);
      expect(find.textContaining('As of'), findsNothing);
    });

    testWidgets('with the phone clock behind the list calls it stale', (tester) async {
      await pump(tester, asOf: DateTime.now().add(const Duration(hours: 2)));

      expect(find.textContaining('Spray information last updated'), findsOneWidget);
    });

    testWidgets('a few seconds of clock difference are not stale', (tester) async {
      await pump(tester, asOf: DateTime.now().add(const Duration(seconds: 20)));

      expect(find.textContaining('As of'), findsOneWidget);
    });

    testWidgets('the work order of a person without the crop scope says so', (tester) async {
      await tester.pumpWidget(wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const WorkOrderScreen(orderId: 'wo1'))],
        state: session(),
        work: FieldWorkState(
          orders: const [WorkOrder(id: 'wo1', title: 'Weed', status: 'open', zoneId: 'z1')],
          careCuesAt: DateTime.now(),
          sprayInfo: SprayInfo.hidden,
        ),
      ));
      await tester.pumpAndSettle();

      expect(find.text(hidden), findsOneWidget);
      expect(find.textContaining('As of'), findsNothing);
    });

    testWidgets('the zone passport with no list yet asks the supervisor', (tester) async {
      await tester.pumpWidget(wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const AssetPassportScreen(assetType: 'zone', assetId: 'z1'))],
        state: session(),
        work: const FieldWorkState(zones: [{'id': 'z1', 'code': 'Z1', 'name': 'Corn field 1'}]),
      ));
      await tester.pumpAndSettle();

      expect(find.text(unavailable), findsOneWidget);
    });
  });

  group('CareTodaySection', () {
    testWidgets('shows re-entry cues first and never hides them behind "Show all"', (tester) async {
      tester.view.physicalSize = const Size(360, 1600);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final cues = [
        for (var i = 0; i < 7; i++) _cue('test.long', subjectId: 's$i'),
        for (var i = 0; i < 6; i++) _cue(reentryCaution, subjectId: 'z$i'),
      ];

      await tester.pumpWidget(wrapUi(SingleChildScrollView(child: CareTodaySection(cues: cues))));
      await tester.pumpAndSettle();

      expect(find.textContaining('Do not enter until'), findsNWidgets(6));
      expect(find.byType(ListTile), findsNWidgets(6));
      expect(find.text('Show all'), findsOneWidget);
    });

    testWidgets('puts a re-entry cue above older reminders', (tester) async {
      await tester.pumpWidget(wrapUi(SingleChildScrollView(
        child: CareTodaySection(cues: [_cue('test.long'), _cue(recentSprayNoReentry, subjectId: 'z1')]),
      )));
      await tester.pumpAndSettle();

      expect(
        tester.getTopLeft(find.textContaining('Recently sprayed')).dy,
        lessThan(tester.getTopLeft(find.textContaining('A long care reminder')).dy),
      );
    });

    testWidgets('says when spray information is unavailable, even with no reminder', (tester) async {
      await tester.pumpWidget(wrapUi(
        CareTodaySection(cues: const [], asOf: DateTime.now(), spray: SprayInfo.unavailable),
      ));
      await tester.pumpAndSettle();

      expect(find.text('Spray information unavailable. Ask your supervisor.'), findsOneWidget);
      expect(find.textContaining('As of'), findsNothing);
    });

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

  group('offline passport', () {
    Future<void> pump(WidgetTester tester, FieldWorkState work) async {
      tester.view.physicalSize = const Size(400, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const AssetPassportScreen(assetType: 'herd', assetId: 's1'))],
        state: session(),
        work: work,
      ));
      await tester.pumpAndSettle();
    }

    testWidgets('never calls unknown holds clear', (tester) async {
      await pump(tester, const FieldWorkState(groups: [{'id': 's1', 'name': 'Heifers'}]));

      expect(find.text('Heifers'), findsWidgets);
      expect(find.text('Clear'), findsNothing);
      expect(find.text('No active holds or compliance conflicts.'), findsNothing);
    });

    testWidgets('is not built from an ended reminder or one of an unknown code', (tester) async {
      final ended = CareCue.fromJson(_json('test.long'));
      final unknown = CareCue.fromJson({..._json('from.a.newer.server'), 'showUntil': '2100-01-01T00:00:00Z'});

      await pump(tester, FieldWorkState(careCues: [ended, unknown]));

      expect(find.textContaining('Pen 1 heifers'), findsNothing);
    });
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
      final sent = localSprayCues([spray(status: 'synced')]);

      expect(sent.single.showUntil, local.single.showUntil);
      expect(withLocalSprayCues(local, sent), hasLength(1));
      expect(localSprayCues([spray(), spray(status: 'synced')]), hasLength(1));
    });

    test('a sent spray still warns when the sync stopped before the reminders', () async {
      final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
      addTearDown(db.close);
      final farmId = session().activeFarm!.id;
      // sent weeks ago with a long interval: outside the two days of "sent" work, still running
      final appliedAt = DateTime.now().toUtc().subtract(const Duration(days: 10));
      await db.enqueue(SyncRecord(
        localId: 'sent',
        userId: 'someone-else-on-this-phone',
        tenantId: 'o',
        farmId: farmId,
        recordType: 'crop_treatment',
        payload: {
          'group': 'z1',
          'body': {'appliedAt': appliedAt.toIso8601String(), 'productName': 'Copper', 'reiHours': 24 * 20},
        },
        createdAt: appliedAt,
        updatedAt: appliedAt,
        lastSyncedAt: appliedAt,
        syncStatus: 'synced',
        idempotencyKey: 'sent',
      ));
      final container = ProviderContainer(overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
        fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
      ]);
      addTearDown(container.dispose);
      final work = container.read(fieldWorkProvider.notifier);

      await work.load();

      final cue = activeCues(work.state.careCues, DateTime.now(), subjectId: 'z1').single;
      expect(cue.code, 'REENTRY_CAUTION');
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

  testWidgets('a hold-feed cue says how many heads travel', (tester) async {
    final cue = CareCue.fromJson({
      ..._json(holdFeed),
      'params': {'reason': 'transport', 'plannedOn': '2027-01-10', 'heads': 5},
    });

    await tester.pumpWidget(wrapUi(CareCueBanner(cues: [cue])));

    expect(find.textContaining('Heads travelling: 5.'), findsOneWidget);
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
