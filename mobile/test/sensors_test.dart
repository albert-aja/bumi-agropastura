import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/sensors/sensors_repository.dart';
import 'package:bumi_mobile/features/sensors/sensors_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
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
  _FakeSensors(this.snapshot);
  final SensorSnapshot snapshot;
  @override
  Future<SensorSnapshot> load(String farmId) async => snapshot;
  @override
  Future<Map<String, Object?>> history(
    String farmId,
    String targetType,
    String targetId,
    String channel,
    String range,
  ) async => throw _offline();
}

Widget _app(SensorSnapshot snapshot, {Locale locale = const Locale('en')}) =>
    ProviderScope(
      overrides: [
        sensorsSourceProvider.overrideWithValue(_FakeSensors(snapshot)),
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
