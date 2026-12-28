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
}
