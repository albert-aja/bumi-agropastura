import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  late LocalDatabase db;
  setUp(() async {
    db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    db.owner = 'me';
  });
  tearDown(() => db.close());

  List<Map<String, Object?>> docs(String id) => [{'id': id}];
  Future<List<String>> ids(String farm, String kind) async =>
      [for (final d in await db.readDocs(farm, kind)) d['id']! as String];

  test('a second read reuses the decoded rows', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    await db.cacheZones('f', docs('z'), DateTime.utc(2026));

    expect(identical((await db.readDocs('f', 'k')).single, (await db.readDocs('f', 'k')).single), isTrue);
    expect(identical((await db.readCachedZones('f')).single, (await db.readCachedZones('f')).single), isTrue);
  });

  test('changing a returned list does not change the next read', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    (await db.readDocs('f', 'k')).clear();

    expect(await ids('f', 'k'), ['a']);
  });

  test('a write replaces what is read', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    await db.readDocs('f', 'k');
    await db.cacheZones('f', docs('z'), DateTime.utc(2026));
    await db.readCachedZones('f');

    await db.cacheDocs('f', 'k', docs('b'));
    await db.cacheZones('f', docs('y'), DateTime.utc(2026));

    expect(await ids('f', 'k'), ['b']);
    expect((await db.readCachedZones('f')).single['id'], 'y');
  });

  test('farms and kinds do not mix', () async {
    await db.cacheDocs('f1', 'k', docs('a'));
    await db.cacheDocs('f2', 'k', docs('b'));
    await db.cacheDocs('f1', 'other', docs('c'));

    expect(await ids('f1', 'k'), ['a']);
    expect(await ids('f2', 'k'), ['b']);
    expect(await ids('f1', 'other'), ['c']);
  });

  test('a write during a read wins', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    final reading = db.readDocs('f', 'k');
    await db.cacheDocs('f', 'k', docs('b'));
    await reading;

    expect(await ids('f', 'k'), ['b']);
  });

  test('clearing removes the memory too', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    await db.cacheDocs('f', 'fire_patrol:me', docs('p'));
    await db.cacheZones('f', docs('z'), DateTime.utc(2026));
    for (final kind in ['k', 'fire_patrol:me']) {
      await db.readDocs('f', kind);
    }
    await db.readCachedZones('f');

    await db.clearCaches();
    expect(await ids('f', 'k'), isEmpty);
    expect(await db.readCachedZones('f'), isEmpty);
    expect(await ids('f', 'fire_patrol:me'), ['p']);

    await db.deleteOwnQueue();
    expect(await ids('f', 'fire_patrol:me'), isEmpty);

    await db.cacheDocs('f', 'k', docs('a'));
    await db.readDocs('f', 'k');
    await db.clearAll();
    expect(await ids('f', 'k'), isEmpty);
  });

  test('a failed write does not hide the stored rows', () async {
    await db.cacheDocs('f', 'k', docs('a'));
    await db.readDocs('f', 'k');

    await expectLater(db.cacheDocs('f', 'k', [...docs('x'), ...docs('x')]), throwsA(anything));

    expect(await ids('f', 'k'), ['a']);
  });
}
