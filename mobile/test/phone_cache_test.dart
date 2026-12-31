import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/work/phone_cache.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _Server implements HttpClientAdapter {
  _Server(this.body, {this.status = 200});
  final Map<String, Object?> body;
  final int status;
  final paths = <String>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? stream, Future<void>? cancel) async {
    paths.add(options.uri.path);
    return ResponseBody.fromString(jsonEncode(body), status, headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    });
  }

  @override
  void close({bool force = false}) {}
}

ApiClient _client(_Server server) =>
    ApiClient(tokenProvider: () async => 't', dio: Dio()..httpClientAdapter = server);

Map<String, Object?> _answer({Object? water, Object? fed, Object? trips}) =>
    {'date': '2026-04-01', 'water': water, 'fedHerdIds': fed, 'trips': trips};

const _zone1 = {
  'zoneId': 'z1',
  'reading': {'soilMoistureMm': 120, 'soilMoistureQuality': 'measured'},
  'snapshot': {
    'snapshotDate': '2026-03-30',
    'latestAccepted': true,
    'inputs': {'soilMoistureMm': 90, 'soilMoistureQuality': 'measured'},
    'outputs': {'recommendedIrrigationMm': 8, 'recommendations': <Object?>[]},
  },
};

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  late LocalDatabase db;
  setUp(() async {
    db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
  });
  tearDown(() => db.close());

  Future<_Server> pull(Map<String, Object?> body, {int status = 200}) async {
    final server = _Server(body, status: status);
    await pullPhoneCache(api: _client(server), db: db, farmId: 'f', syncedAt: 'now');
    return server;
  }

  Future<void> seed() async {
    await db.cacheDocs('f', 'trip', [{'id': 't0'}]);
    await db.cacheDocs('f', 'herd_fed', [{'id': 'h0', 'date': '2026-03-31'}]);
    await db.cacheDocs('f', 'water_advice', [{'id': 'z0'}]);
  }

  test('one request fills all three lists', () async {
    final server = await pull(_answer(
      water: [_zone1, {'zoneId': 'z2', 'reading': null, 'snapshot': null}],
      fed: ['h1'],
      trips: [{'id': 't1', 'code': 'TR-1'}],
    ));

    expect(server.paths, ['/farms/f/phone-cache']);
    final water = await db.readDocs('f', 'water_advice');
    expect(water.length, 2);
    expect(water.first['moistureMm'], 120);
    expect(water.first['readingDate'], '2026-04-01');
    expect(water.first['recommendedMm'], 8);
    expect(await db.readDocs('f', 'herd_fed'), [{'id': 'h1', 'date': '2026-04-01'}]);
    expect((await db.readDocs('f', 'trip')).single['syncedAt'], 'now');
  });

  test('a zone without data stays unknown', () async {
    await pull(_answer(water: [{'zoneId': 'z2', 'reading': null, 'snapshot': null}]));

    final zone = (await db.readDocs('f', 'water_advice')).single;
    expect(zone['moistureMm'], isNull);
    expect(zone['moistureQuality'], 'missing');
    expect(zone['readingDate'], isNull);
    expect(zone['recommendedMm'], isNull);
  });

  test('a null part keeps what was cached', () async {
    await seed();
    await pull(_answer());

    expect((await db.readDocs('f', 'trip')).single['id'], 't0');
    expect((await db.readDocs('f', 'herd_fed')).single['id'], 'h0');
    expect((await db.readDocs('f', 'water_advice')).single['id'], 'z0');
  });

  test('an empty part clears the list', () async {
    await seed();
    await pull(_answer(trips: <Object?>[]));

    expect(await db.readDocs('f', 'trip'), isEmpty);
  });

  test('an older server keeps the cache and reports the failure', () async {
    await seed();

    await expectLater(pull(const {}, status: 404), throwsA(isA<DioException>()));

    expect((await db.readDocs('f', 'trip')).single['id'], 't0');
    expect((await db.readDocs('f', 'herd_fed')).single['id'], 'h0');
    expect((await db.readDocs('f', 'water_advice')).single['id'], 'z0');
  });
}
