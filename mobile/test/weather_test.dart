import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/weather_models.dart';
import 'package:bumi_mobile/features/home/weather_strip.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

Map<String, Object?> day(String date, {num? rain = 4.2, int? chance = 80}) => {
  'date': date,
  'rainMm': rain,
  'rainProbPct': chance,
  'tempMaxC': 31.0,
  'tempMinC': 22.0,
  'weatherCode': 61,
};

Map<String, Object?> response({bool located = true, List<Map<String, Object?>>? days}) => {
  'farmId': 'f',
  'hasCoordinates': located,
  'fetchedAt': '2026-03-10T01:00:00Z',
  'days': days ?? [for (var i = 10; i < 17; i++) day('2026-03-$i')],
};

final now = DateTime(2026, 3, 10, 9);

Widget strip(WeatherCache cache, {Locale locale = const Locale('en'), double textScale = 1}) => wrapRoutes(
  [GoRoute(path: '/home', builder: (_, _) => Scaffold(body: SingleChildScrollView(child: WeatherStrip(cache: cache, now: now))))],
  state: session(),
  locale: locale,
  textScale: textScale,
);

void main() {
  setUpAll(sqfliteFfiInit);

  Future<LocalDatabase> open() async {
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    return db;
  }

  test('forecast is cached per farm and missing stays missing', () async {
    final db = await open();
    await db.cacheForecast('f', response(days: [day('2026-03-10', rain: null, chance: null), day('2026-03-11', rain: 0)]), now);
    final cache = (await db.readForecast('f'))!;
    expect(cache.hasCoordinates, isTrue);
    expect(cache.days.map((d) => d.rainMm), [null, 0]);
    expect(cache.days.first.rainProbPct, isNull);
    expect(cache.syncedAt, now);
    expect(await db.readForecast('other'), isNull);
  });

  test('a new pull replaces the old one and remembers a missing location', () async {
    final db = await open();
    await db.cacheForecast('f', response(), now);
    await db.cacheForecast('f', response(located: false, days: []), now);
    final cache = (await db.readForecast('f'))!;
    expect(cache.hasCoordinates, isFalse);
    expect(cache.days, isEmpty);
    await db.clearAll();
    expect(await db.readForecast('f'), isNull);
  });

  test('an old database gains the table without losing rows', () async {
    final dir = await databaseFactoryFfi.getDatabasesPath();
    final path = '$dir/weather_upgrade_test.db';
    await databaseFactoryFfi.deleteDatabase(path);
    final first = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: path);
    await first.close();
    final raw = await databaseFactoryFfi.openDatabase(path);
    await raw.execute('DROP TABLE cached_weather_forecasts');
    await raw.setVersion(2);
    await raw.close();
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: path);
    await db.cacheForecast('f', response(), now);
    expect((await db.readForecast('f'))!.days, hasLength(7));
    await db.close();
    await databaseFactoryFfi.deleteDatabase(path);
  });

  testWidgets('shows three days, seven on request, and when it was synced', (tester) async {
    phoneScreen(tester);
    final cache = WeatherCache.fromResponse('f', response(), now);
    await tester.pumpWidget(strip(cache));
    await tester.pumpAndSettle();
    expect(find.text('Forecast · Open-Meteo'), findsOneWidget);
    expect(find.textContaining('4.2 mm'), findsNWidgets(3));
    expect(find.textContaining('Last synced'), findsOneWidget);
    await tester.ensureVisible(find.text('Show 7 days'));
    await tester.tap(find.text('Show 7 days'));
    await tester.pumpAndSettle();
    expect(find.textContaining('4.2 mm'), findsNWidgets(7));
  });

  testWidgets('drops past days and shows a dash for a missing value', (tester) async {
    final cache = WeatherCache.fromResponse(
      'f',
      response(days: [day('2026-03-09'), day('2026-03-10', rain: null, chance: null)]),
      now,
    );
    await tester.pumpWidget(strip(cache));
    await tester.pumpAndSettle();
    expect(find.textContaining('4.2 mm'), findsNothing);
    expect(find.textContaining('— · —'), findsOneWidget);
  });

  testWidgets('says the location is not set', (tester) async {
    await tester.pumpWidget(strip(WeatherCache.fromResponse('f', response(located: false, days: []), now)));
    await tester.pumpAndSettle();
    expect(find.text('Location not set'), findsOneWidget);
  });

  testWidgets('no overflow in Indonesian with large text', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(strip(WeatherCache.fromResponse('f', response(), now), locale: const Locale('id'), textScale: 1.6));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });
}
