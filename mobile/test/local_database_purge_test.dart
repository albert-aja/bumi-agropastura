import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  setUpAll(() {
    sqfliteFfiInit();
  });

  test('accepted records go after 30 days; unsent ones stay', () async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);
    final now = DateTime.utc(2026, 6, 1);
    final old = now.subtract(const Duration(days: 31));
    final recent = now.subtract(const Duration(days: 29));

    Future<void> record(String id, {DateTime? accepted}) async {
      await db.enqueue(
        SyncRecord(
          localId: id,
          tenantId: 'org-1',
          farmId: 'farm-1',
          recordType: 'field_reading',
          payload: const {},
          createdAt: old,
          updatedAt: old,
          syncStatus: 'pending',
          idempotencyKey: id,
        ),
      );
      if (accepted != null) await db.markSynced(localId: id, syncedAt: accepted);
    }

    Future<void> photo(String id, String status) async {
      await db.enqueueAttachment(
        PendingAttachment(
          id: id,
          farmId: 'farm-1',
          subjectType: 'field_report',
          subjectId: 'old',
          filePath: id,
          mimeType: 'image/jpeg',
          byteSize: 1,
          sha256: id,
          createdAt: old,
        ),
      );
      await db.markAttachment(id, status);
    }

    await record('old', accepted: old);
    await record('recent', accepted: recent);
    await record('unsent');
    await photo('sent-photo', 'uploaded');
    await photo('waiting-photo', 'pending');

    expect(await db.purgeAccepted(now), 2);
    expect(await db.getRecord('old'), isNull);
    expect(await db.getRecord('recent'), isNotNull);
    expect(await db.getRecord('unsent'), isNotNull);
    expect((await db.pendingAttachments()).map((a) => a.id), ['waiting-photo']);
  });
}
