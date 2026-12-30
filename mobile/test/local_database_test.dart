import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  setUpAll(() {
    sqfliteFfiInit();
  });

  test('SQLite sync_records persists all sync metadata and counts', () async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);

    final now = DateTime.utc(2026, 4, 1, 8, 0);
    await db.enqueue(
      SyncRecord(
        localId: 'loc-1',
        tenantId: 'org-1',
        farmId: 'farm-1',
        recordType: 'field_reading',
        payload: {'rainfallMm': null, 'rainfallQuality': 'missing'},
        createdAt: now,
        updatedAt: now,
        syncStatus: 'pending',
        idempotencyKey: 'idem-1',
      ),
    );

    expect(await db.unsyncedCount(), 1);
    expect(await db.conflictCount(), 0);

    final loaded = await db.getRecord('loc-1');
    expect(loaded, isNotNull);
    expect(loaded!.payload['rainfallMm'], isNull);
    expect(loaded.payload['rainfallQuality'], 'missing');
    expect(loaded.idempotencyKey, 'idem-1');

    await db.markConflict(
      localId: 'loc-1',
      conflictStatus: 'needs_review',
      detail: 'insufficient stock',
      now: now.add(const Duration(minutes: 1)),
    );
    expect(await db.conflictCount(), 1);

    await db.clearAll();
    expect(await db.unsyncedCount(), 0);
  });

  test('LocalDatabase.open invokes backup exclusion hook with db path', () async {
    String? excludedPath;
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
      excludeFromBackup: (path) async {
        excludedPath = path;
      },
    );
    addTearDown(db.close);

    expect(excludedPath, inMemoryDatabasePath);
  });

  test('LocalDatabase.open default backup exclusion hook no-ops safely in tests', () async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);

    expect(await db.unsyncedCount(), 0);
  });
}
