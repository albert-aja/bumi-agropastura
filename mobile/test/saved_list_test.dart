import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/saved_list.dart';
import 'package:bumi_mobile/features/work/field_reports.dart';
import 'package:bumi_mobile/features/work/report_data.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

final _now = DateTime.utc(2026, 12, 18, 12);

DioException _offline() => DioException(
  requestOptions: RequestOptions(),
  type: DioExceptionType.connectionError,
);

DioException _refused() => DioException(
  requestOptions: RequestOptions(),
  response: Response(requestOptions: RequestOptions(), statusCode: 403),
);

void main() {
  setUpAll(sqfliteFfiInit);

  late LocalDatabase db;
  late SavedListSource source;

  setUp(() async {
    db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    source = SavedListSource(database: () async => db, now: () => _now);
  });
  tearDown(() => db.close());

  Future<SavedList> load(String farmId, Future<List<Map<String, Object?>>> Function() fetch) =>
      source.load(farmId, 'thing', fetch);

  test('offline returns the saved items and their time', () async {
    await load('a', () async => [{'id': '1'}]);

    final list = await load('a', () async => throw _offline());

    expect(list.offline, isTrue);
    expect(list.items.single['id'], '1');
    expect(list.loadedAt, _now);
  });

  test('403 clears the saved items and rethrows', () async {
    await load('a', () async => [{'id': '1'}]);

    await expectLater(load('a', () async => throw _refused()), throwsA(isA<DioException>()));

    expect(await source.saved('a', 'thing'), isNull);
  });

  test('an empty farm differs from one never loaded', () async {
    await load('a', () async => []);

    expect((await source.saved('a', 'thing'))?.loadedAt, _now);
    expect(await source.saved('b', 'thing'), isNull);
    expect((await load('b', () async => throw _offline())).loadedAt, isNull);
  });

  test('a fetch still running at sign-out saves nothing', () async {
    var epoch = 0;
    final guarded = SavedListSource(database: () async => db, now: () => _now, epoch: () => epoch);

    await guarded.load('a', 'thing', () async {
      epoch++;
      return [{'id': '1'}];
    });

    expect(await guarded.saved('a', 'thing'), isNull);
  });

  test('a refusal on the forms also drops the saved reports', () async {
    await fetchReportData(
      source,
      'a',
      forms: () async => [{'id': 't1'}],
      reports: () async => [{'id': 'r1'}],
    );

    await expectLater(
      fetchReportData(source, 'a', forms: () async => throw _refused(), reports: () async => []),
      throwsA(isA<DioException>()),
    );

    expect(await source.saved('a', reportKind), isNull);
    expect(await source.saved('a', reportTemplateKind), isNull);
  });

  test('farm A data is never returned for farm B', () async {
    await load('a', () async => [{'id': '1'}]);

    expect((await load('b', () async => throw _offline())).items, isEmpty);
  });
}
