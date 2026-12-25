import 'dart:async';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/sensors/sensor_detail_screen.dart';
import 'package:bumi_mobile/features/sensors/sensors_repository.dart';
import 'package:bumi_mobile/features/sensors/sensor_text.dart';
import 'package:bumi_mobile/features/sensors/sensors_screen.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:dio/dio.dart';
import 'package:fl_chart/fl_chart.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

final _now = DateTime.utc(2026, 12, 18, 12);

Map<String, Object?> _reading([Map<String, Object?> over = const {}]) => {
  'channel': 'temp_c',
  'unit': '°C',
  'value': 9,
  'ts': '2026-12-18T11:55:00Z',
  'stale': false,
  'level': 'critical',
  'kind': 'value',
  ...over,
};

Map<String, Object?> _place([Map<String, Object?> over = const {}]) => {
  'targetType': 'cold_room',
  'targetId': 'p1',
  'name': 'Milk room',
  'level': 'critical',
  'sensors': 1,
  'missing': false,
  'readings': [_reading()],
  ...over,
};

DioException _offline() => DioException(
  requestOptions: RequestOptions(),
  type: DioExceptionType.connectionError,
);

class _FakeSensors implements SensorsSource {
  _FakeSensors(this.snapshot, [this.histories]);
  final SensorSnapshot snapshot;
  final Map<String, Object?> Function(String range)? histories;
  final asked = <String>[];
  var loads = 0;
  SensorSnapshot? kept;

  /// When set, each load waits for the test to answer it.
  List<Completer<SensorSnapshot>>? held;

  @override
  Future<SensorSnapshot?> saved(String farmId) async => kept;

  @override
  Future<SensorSnapshot> load(String farmId) {
    loads++;
    final wait = held;
    if (wait == null) return Future.value(snapshot);
    wait.add(Completer<SensorSnapshot>());
    return wait.last.future;
  }
  @override
  Future<Map<String, Object?>> history(
    String farmId,
    String targetType,
    String targetId,
    String channel,
    String range,
  ) async {
    final load = histories;
    if (load == null) throw _offline();
    asked.add('$channel $range');
    return load(range);
  }
}

Widget _app(SensorSnapshot snapshot, {Locale locale = const Locale('en'), _FakeSensors? source}) =>
    ProviderScope(
      overrides: [
        sensorsSourceProvider.overrideWithValue(source ?? _FakeSensors(snapshot)),
      ],
      child: wrapRoutes(
        [GoRoute(path: '/home', builder: (_, _) => const SensorsScreen())],
        state: session(),
        locale: locale,
      ),
    );

SensorSnapshot _snapshot(
  List<Map<String, Object?>> places, {
  bool offline = false,
  DateTime? loadedAt,
}) => SensorSnapshot(places, loadedAt ?? DateTime.now(), offline);

void main() {
  setUpAll(sqfliteFfiInit);

  group('repository', () {
    late LocalDatabase db;
    setUp(() async {
      db = await LocalDatabase.open(
        factory: databaseFactoryFfi,
        pathOverride: inMemoryDatabasePath,
      );
    });
    tearDown(() => db.close());

    SensorsRepository repo(Future<List<Map<String, Object?>>> Function() cards) =>
        SensorsRepository(
          cards: (_) => cards(),
          series: (_, _, _, _, _) async => {},
          database: () async => db,
          now: () => _now,
        );

    test('keeps the last list for when the server cannot be reached', () async {
      final online = await repo(() async => [_place()]).load('f');
      expect(online.offline, isFalse);
      final offline = await repo(() async => throw _offline()).load('f');
      expect(offline.offline, isTrue);
      expect(offline.places.single['name'], 'Milk room');
      expect(offline.loadedAt, _now);
    });

    test('has nothing to show before the first load', () async {
      final empty = await repo(() async => throw _offline()).load('f');
      expect(empty.offline, isTrue);
      expect(empty.loadedAt, isNull);
    });

    test('does not show a saved list to someone refused access', () async {
      await repo(() async => [_place()]).load('f');
      final refused = DioException(
        requestOptions: RequestOptions(),
        response: Response(requestOptions: RequestOptions(), statusCode: 403),
      );
      await expectLater(
        repo(() async => throw refused).load('f'),
        throwsA(isA<DioException>()),
      );
    });
  });

  group('saved list', () {
    late LocalDatabase db;
    setUp(() async {
      db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    });
    tearDown(() => db.close());

    test('is readable without asking the server', () async {
      var calls = 0;
      final repo = SensorsRepository(
        cards: (_) async {
          calls++;
          return [_place()];
        },
        series: (_, _, _, _, _) async => {},
        database: () async => db,
      );
      expect(await repo.saved('f'), isNull);
      await repo.load('f');
      expect((await repo.saved('f'))!.places.single['name'], 'Milk room');
      expect(calls, 1);
    });
  });

  group('repository freshness', () {
    late LocalDatabase db;
    setUp(() async {
      db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    });
    tearDown(() => db.close());

    test('renews the sign-in before asking the server', () async {
      final calls = <String>[];
      final repo = SensorsRepository(
        cards: (_) async {
          calls.add('cards');
          return [];
        },
        series: (_, _, _, _, _) async {
          calls.add('series');
          return {};
        },
        database: () async => db,
        refresh: () async {
          calls.add('refresh');
          return true;
        },
      );
      await repo.load('f');
      await repo.history('f', 'tank', 't', 'level_pct', '24h');
      expect(calls, ['refresh', 'cards', 'refresh', 'series']);
    });

    test('forgets the saved list once access is refused', () async {
      Object? failure;
      final repo = SensorsRepository(
        cards: (_) async => failure == null ? [_place()] : throw failure,
        series: (_, _, _, _, _) async => {},
        database: () async => db,
      );
      await repo.load('f');
      failure = DioException(
        requestOptions: RequestOptions(),
        response: Response(requestOptions: RequestOptions(), statusCode: 403),
      );
      await expectLater(repo.load('f'), throwsA(isA<DioException>()));
      failure = _offline();
      expect((await repo.load('f')).loadedAt, isNull);
    });
  });

  test('a total that is no longer fresh is not called today\'s', () async {
    final l10n = await AppLocalizations.delegate.load(const Locale('en'));
    final total = _reading({'channel': 'egg_count', 'unit': 'eggs', 'kind': 'total', 'value': 120});
    expect(readingText(l10n, total), '120 eggs today');
    expect(readingText(l10n, {...total, 'stale': true}), '120 eggs');
  });

  testWidgets('coming back to the app reloads at once', (tester) async {
    final source = _FakeSensors(_snapshot([_place()]));
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(source.loads, 2);
  });

  testWidgets('large Indonesian text keeps the place name readable', (tester) async {
    tester.view.physicalSize = const Size(320, 700);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final snapshot = _snapshot([_place({'level': 'none', 'missing': true})]);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [sensorsSourceProvider.overrideWithValue(_FakeSensors(snapshot))],
        child: wrapRoutes(
          [GoRoute(path: '/home', builder: (_, _) => const SensorsScreen())],
          state: session(),
          locale: const Locale('id'),
          textScale: 1.6,
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(tester.getSize(find.text('Milk room')).width, greaterThan(120));
  });

  test('values that could not be refreshed lose their level', () {
    final places = expirePlaces([_place()], _now, _now.add(const Duration(minutes: 5)));
    expect(places.single['level'], 'none');
    expect((places.single['readings']! as List).single['stale'], isTrue);
    expect(
      expirePlaces([_place()], _now, _now.add(const Duration(minutes: 2))).single['level'],
      'critical',
    );
  });

  testWidgets('shows cards with the level in words and no edit controls', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(_app(_snapshot([_place()])));
    await tester.pumpAndSettle();
    expect(find.text('Milk room'), findsOneWidget);
    expect(find.text('Critical'), findsWidgets);
    expect(find.text('Temperature'), findsOneWidget);
    expect(find.text('9 °C'), findsOneWidget);
    expect(find.text('Cold rooms'), findsOneWidget);
    expect(find.byIcon(Icons.edit), findsNothing);
    expect(find.byIcon(Icons.add), findsNothing);
  });

  testWidgets('tells a silent place from one without a sensor', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      _app(_snapshot([
        _place({'level': 'none', 'missing': true}),
        _place({'targetId': 'p2', 'name': 'Spare', 'level': 'none', 'sensors': 0, 'readings': <Object?>[]}),
      ])),
    );
    await tester.pumpAndSettle();
    expect(find.text('No recent data'), findsOneWidget);
    expect(find.text('No sensor'), findsOneWidget);
  });

  testWidgets('shows the saved list offline with its load time', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      _app(_snapshot([_place()], offline: true, loadedAt: DateTime.now().subtract(const Duration(hours: 2)))),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('Offline. Saved'), findsOneWidget);
    expect(find.text('Critical'), findsNothing);
  });

  testWidgets('says there is nothing saved yet when offline at first', (tester) async {
    await tester.pumpWidget(_app(const SensorSnapshot([], null, true)));
    await tester.pumpAndSettle();
    expect(find.textContaining('Nothing saved yet'), findsOneWidget);
  });

  testWidgets('speaks Indonesian', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(_app(_snapshot([_place()]), locale: const Locale('id')));
    await tester.pumpAndSettle();
    expect(find.text('Ruang pendingin'), findsOneWidget);
    expect(find.text('Suhu'), findsOneWidget);
  });

  Map<String, Object?> history(List<num?> means) => {
    'channel': 'temp_c',
    'unit': '°C',
    'kind': 'value',
    'period': 'hour',
    'points': [
      for (var i = 0; i < means.length; i++)
        {'start': DateTime.utc(2026, 12, 18, i).toIso8601String(), 'mean': means[i], 'min': null, 'max': null, 'total': null, 'minutesOn': null},
    ],
  };

  test('a gap breaks the line instead of dropping to zero', () {
    final spots = chartSpots(history([4, null, 5]));
    expect(spots, [const FlSpot(0, 4), FlSpot.nullSpot, const FlSpot(2, 5)]);
  });

  testWidgets('a card opens its charts and the range can be changed', (tester) async {
    phoneScreen(tester);
    final source = _FakeSensors(_snapshot([_place()]), (range) => history([4, 5]));
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    expect(find.byType(LineChart), findsOneWidget);
    await tester.tap(find.text('7 days'));
    await tester.pumpAndSettle();
    expect(source.asked, ['temp_c 24h', 'temp_c 7d']);
  });

  testWidgets('says so when a range has no data', (tester) async {
    phoneScreen(tester);
    final source = _FakeSensors(_snapshot([_place()]), (range) => history([null, null]));
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    expect(find.text('No data for this period'), findsOneWidget);
    expect(find.byType(LineChart), findsNothing);
  });

  testWidgets('charts need a connection', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(_app(_snapshot([_place()], offline: true)));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    expect(find.textContaining('need a connection'), findsOneWidget);
  });

  testWidgets('shows the saved list while the server is slow', (tester) async {
    final source = _FakeSensors(_snapshot([_place()]))
      ..kept = _snapshot([_place({'name': 'Saved room'})])
      ..held = [];
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pump();
    await tester.pump();
    expect(find.text('Saved room'), findsOneWidget);
    expect(find.textContaining('Updating'), findsOneWidget);
    source.held!.single.complete(source.snapshot);
    await tester.pumpAndSettle();
    expect(find.text('Milk room'), findsOneWidget);
    expect(find.textContaining('Updating'), findsNothing);
  });

  testWidgets('an older refresh that finishes late is ignored', (tester) async {
    final source = _FakeSensors(_snapshot([_place()]))..held = [];
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pump();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pump();
    source.held![1].complete(_snapshot([_place({'name': 'Newer'})]));
    source.held![0].complete(_snapshot([_place({'name': 'Older'})], offline: true));
    await tester.pumpAndSettle();
    expect(find.text('Newer'), findsOneWidget);
    expect(find.text('Older'), findsNothing);
  });

  testWidgets('a server error is not called a missing connection', (tester) async {
    phoneScreen(tester);
    final refused = DioException(
      requestOptions: RequestOptions(),
      response: Response(requestOptions: RequestOptions(), statusCode: 500),
    );
    final source = _FakeSensors(_snapshot([_place()]), (_) => throw refused);
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    expect(find.text('Could not load this chart.'), findsOneWidget);
  });

  testWidgets('a measurement chart shades the lowest to highest', (tester) async {
    phoneScreen(tester);
    final data = history([4, 5]);
    for (final p in data['points']! as List) {
      (p as Map)['min'] = 3;
      p['max'] = 6;
    }
    final source = _FakeSensors(_snapshot([_place()]), (_) => data);
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    final chart = tester.widget<LineChart>(find.byType(LineChart)).data;
    expect(chart.betweenBarsData, hasLength(1));
    expect(chart.lineBarsData[1].spots.first.y, 3);
    expect(chart.lineBarsData[2].spots.first.y, 6);
    // tapping: one readable line, none for the invisible edges of the shading
    final touched = [
      for (var i = 0; i < 3; i++) LineBarSpot(chart.lineBarsData[i], i, FlSpot(0, i == 0 ? 4.166666 : 3)),
    ];
    final items = chart.lineTouchData.touchTooltipData.getTooltipItems(touched);
    expect(items.map((item) => item?.text), ['4.17', null, null]);
  });

  testWidgets('a door chart counts minutes open', (tester) async {
    phoneScreen(tester);
    final data = {...history([null]), 'channel': 'door_open', 'kind': 'flag'};
    (data['points']! as List).cast<Map>().single['minutesOn'] = 4;
    final source = _FakeSensors(
      _snapshot([_place({'readings': [_reading({'channel': 'door_open', 'unit': '', 'value': 0, 'kind': 'flag'})]})]),
      (_) => data,
    );
    await tester.pumpWidget(_app(source.snapshot, source: source));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Milk room'));
    await tester.pumpAndSettle();
    expect(find.textContaining('(minutes open)'), findsOneWidget);
  });

  testWidgets('the home screen opens sensors', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes([
        GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: HomeScreen())),
        stub('/sensors'),
      ], state: session()),
    );
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Sensors'));
    await tester.tap(find.text('Sensors'));
    await tester.pumpAndSettle();
    expect(find.text('at /sensors'), findsOneWidget);
  });
}
