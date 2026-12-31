import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  setUpAll(sqfliteFfiInit);

  test('clearAll removes the trip photos kept next to the database', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_wipe');
    addTearDown(() => dir.delete(recursive: true));
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: p.join(dir.path, 'test.db'),
    );
    addTearDown(db.close);
    final photo = File(p.join(dir.path, 'trip_photos', 'a1'));
    await photo.create(recursive: true);

    await db.clearAll();

    expect(await photo.exists(), isFalse);
  });

  test('clearCaches removes attachment_cache and the old trip_photos folder', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_wipe');
    addTearDown(() => dir.delete(recursive: true));
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: p.join(dir.path, 'test.db'),
    );
    addTearDown(db.close);
    final cached = File(p.join(dir.path, 'attachment_cache', 'a1'));
    final old = File(p.join(dir.path, 'trip_photos', 'a2'));
    await cached.create(recursive: true);
    await old.create(recursive: true);

    await db.clearCaches();

    expect(await cached.exists(), isFalse);
    expect(await old.exists(), isFalse);
  });

  test('clearCaches removes map_packs', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_wipe');
    addTearDown(() => dir.delete(recursive: true));
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: p.join(dir.path, 'test.db'),
    );
    addTearDown(db.close);
    final pack = File(p.join(dir.path, 'map_packs', 'a-v1.pmtiles'));
    await pack.create(recursive: true);

    await db.clearCaches();

    expect(await pack.exists(), isFalse);
  });
}
