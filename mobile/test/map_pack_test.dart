import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/features/map/map_pack_store.dart';
import 'package:bumi_mobile/features/map/offline_map_style.dart';
import 'package:crypto/crypto.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

MapPackInfo infoFor(List<int> bytes, {String version = 'v1'}) => MapPackInfo(
  available: true,
  version: version,
  byteSize: bytes.length,
  sha256: sha256.convert(bytes).toString(),
);

void main() {
  setUpAll(sqfliteFfiInit);

  late Directory dir;
  late LocalDatabase db;
  late Stream<List<int>> Function(String farmId) body;
  late MapPackStore store;

  setUp(() async {
    dir = await Directory.systemTemp.createTemp('bumi_pack');
    db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: p.join(dir.path, 'test.db'),
    );
    body = (farmId) => Stream.value(utf8.encode(farmId));
    store = MapPackStore(db: db, content: (farmId, version, cancel) async => body(farmId));
  });

  tearDown(() async {
    await db.close();
    await dir.delete(recursive: true);
  });

  List<String> files() {
    final packs = Directory(p.join(dir.path, 'map_packs'));
    if (!packs.existsSync()) return [];
    return [for (final f in packs.listSync().whereType<File>()) p.basename(f.path)];
  }

  Future<void> keepOld() => store.download('a', infoFor(utf8.encode('a')));

  test('a good download replaces the old pack', () async {
    await keepOld();
    body = (_) => Stream.value([1, 2, 3]);

    await store.download('a', infoFor([1, 2, 3], version: 'v2'));

    final saved = (await store.saved('a'))!;
    expect(saved.version, 'v2');
    expect(saved.bytes, 3);
    expect(File(saved.path).readAsBytesSync(), [1, 2, 3]);
    expect(files(), ['a-v2.pmtiles']);
  });

  Future<void> expectOldKept(Future<Object?> download) async {
    await expectLater(download, throwsA(anything));
    expect((await store.saved('a'))!.version, 'v1');
    expect(files(), ['a-v1.pmtiles']);
  }

  test('a wrong checksum keeps the old pack and removes the partial file', () async {
    await keepOld();
    body = (_) => Stream.value([9, 9, 9]);

    await expectOldKept(store.download('a', infoFor([1, 2, 3], version: 'v2')));
  });

  test('a cancelled download keeps the old pack', () async {
    await keepOld();
    final cancel = CancelToken();
    body = (_) async* {
      yield [1];
      cancel.cancel();
      yield [2, 3];
    };

    await expectOldKept(store.download('a', infoFor([1, 2, 3], version: 'v2'), cancel: cancel));
  });

  test('a full disk keeps the old pack', () async {
    await keepOld();
    body = (_) async* {
      yield [1];
      throw const FileSystemException('No space left on device');
    };

    await expectOldKept(store.download('a', infoFor([1, 2, 3], version: 'v2')));
  });

  test('signing out during a download leaves nothing behind', () async {
    body = (_) async* {
      yield [1];
      await db.clearCaches();
      yield [2, 3];
    };

    await expectLater(store.download('a', infoFor([1, 2, 3])), throwsA(anything));
    expect(await store.saved('a'), isNull);
    expect(files(), isEmpty);
  });

  test("farm A's pack is never returned for farm B", () async {
    final gate = Completer<void>();
    body = (farmId) async* {
      if (farmId == 'a') await gate.future;
      yield utf8.encode(farmId);
    };

    final first = store.download('a', infoFor(utf8.encode('a')));
    expect(await store.saved('b'), isNull);
    await store.download('b', infoFor(utf8.encode('b')));
    gate.complete();
    await first;

    expect(File((await store.saved('a'))!.path).readAsStringSync(), 'a');
    expect(File((await store.saved('b'))!.path).readAsStringSync(), 'b');
  });

  test('deleting removes the file and its record', () async {
    await keepOld();

    await store.delete('a');

    expect(await store.saved('a'), isNull);
    expect(files(), isEmpty);
    expect(await db.readDocs('a', 'map_pack'), isEmpty);
  });

  test('the offline style uses only the saved file', () {
    final text = offlineMapStyle(
      packPath: '/data/x/map_packs/a-v1.pmtiles',
      glyphDir: '/data/x/map_packs/glyphs',
      colors: AppColors.light,
      lang: 'id',
    );
    final style = jsonDecode(text) as Map<String, dynamic>;
    final sources = style['sources'] as Map<String, dynamic>;

    expect(sources.keys, ['pack']);
    expect(sources['pack']['url'], 'pmtiles://file:///data/x/map_packs/a-v1.pmtiles');
    expect(style['glyphs'], 'file:///data/x/map_packs/glyphs/{fontstack}/{range}.pbf');
    expect(sources['pack']['attribution'], contains('© OpenStreetMap contributors'));
    final addresses = RegExp(r'https?://[^"\\ ]+').allMatches(text).map((m) => m[0]);
    expect(addresses, ['https://www.openstreetmap.org/copyright']);

    final layers = (style['layers'] as List).cast<Map<String, dynamic>>();
    expect(
      [for (final l in layers) l['id']],
      ['background', 'earth', 'landuse', 'water', 'waterways', 'roads', 'buildings', 'places'],
    );
    final byId = {for (final l in layers) l['id']: l};
    // the pack's water layer also holds river lines; filled, they become false blue shapes
    for (final id in ['earth', 'landuse', 'water', 'buildings']) {
      expect(jsonEncode(byId[id]!['filter']), contains('["==",["geometry-type"],"Polygon"]'), reason: id);
    }
    expect(byId['waterways']!['type'], 'line');
    expect(byId['waterways']!['source-layer'], 'water');
    expect(jsonEncode(byId['waterways']!['filter']), contains('LineString'));
    expect(layers.last['layout']['text-field'], [
      'coalesce',
      ['get', 'name:id'],
      ['get', 'name'],
    ]);
  });
}
