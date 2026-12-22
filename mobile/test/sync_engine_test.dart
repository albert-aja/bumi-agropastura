import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _FakeRefresher implements TokenRefresher {
  _FakeRefresher(this.allow);
  bool allow;
  int calls = 0;

  @override
  Future<bool> ensureFreshToken() async {
    calls++;
    return allow;
  }
}

class _FakeTransport implements MutationTransport {
  _FakeTransport(this.handler);
  final MutationOutcome Function(SyncRecord record) handler;
  final List<String> seenKeys = [];

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    seenKeys.add(record.idempotencyKey);
    return handler(record);
  }
}

void main() {
  setUpAll(sqfliteFfiInit);

  Future<LocalDatabase> openMemDb() => LocalDatabase.open(
    factory: databaseFactoryFfi,
    pathOverride: inMemoryDatabasePath,
  );

  SyncRecord rec(String id, String type, DateTime at) => SyncRecord(
    localId: id,
    tenantId: 'org-1',
    farmId: 'farm-1',
    recordType: type,
    payload: {'x': 1},
    createdAt: at,
    updatedAt: at,
    syncStatus: 'pending',
    idempotencyKey: 'idem-$id',
  );

  test('pauses flush when JWT refresh fails and keeps queued records intact', () async {
    final db = await openMemDb();
    addTearDown(db.close);
    final t0 = DateTime.utc(2026, 4, 1, 7, 0);
    await db.enqueue(rec('1', 'field_reading', t0));

    final refresher = _FakeRefresher(false);
    final transport = _FakeTransport((_) => const MutationOutcome.success(serverId: 's1'));
    final engine = SyncEngine(
      db: db,
      tokenRefresher: refresher,
      transport: transport,
      clock: () => t0,
    );

    final res = await engine.flushQueue();
    expect(res.authRequired, isTrue);
    expect(transport.seenKeys, isEmpty);
    expect(await db.unsyncedCount(), 1);
    expect((await db.getRecord('1'))!.syncStatus, 'pending');
  });

  test('flushes FIFO, handles 409 conflict without LWW, and applies backoff', () async {
    final db = await openMemDb();
    addTearDown(db.close);
    final t0 = DateTime.utc(2026, 4, 1, 7, 0);
    await db.enqueue(rec('1', 'field_reading', t0));
    await db.enqueue(rec('2', 'consumption_intent', t0.add(const Duration(seconds: 1))));
    await db.enqueue(rec('3', 'task_completion', t0.add(const Duration(seconds: 2))));

    final engine = SyncEngine(
      db: db,
      tokenRefresher: _FakeRefresher(true),
      transport: _FakeTransport((r) {
        if (r.localId == '1') return const MutationOutcome.success(serverId: 'srv-1');
        if (r.localId == '2') return const MutationOutcome.conflict('INSUFFICIENT_STOCK');
        return const MutationOutcome.retryableError('timeout');
      }),
      clock: () => t0,
    );

    final res = await engine.flushQueue();
    expect(res.synced, 1);
    expect(res.conflicts, 1);
    expect(res.retried, 1);

    final r1 = await db.getRecord('1');
    final r2 = await db.getRecord('2');
    final r3 = await db.getRecord('3');

    expect(r1!.syncStatus, 'synced');
    expect(r1.serverId, 'srv-1');

    expect(r2!.syncStatus, 'conflict');
    expect(r2.conflictStatus, 'needs_review');
    expect(r2.conflictDetail, contains('stockLedger'));
    expect(r2.conflictDetail, contains('INSUFFICIENT_STOCK'));

    expect(r3!.syncStatus, 'failed');
    expect(r3.retryCount, 1);
    expect(r3.nextRetryAt, t0.add(const Duration(seconds: 5)));
  });
}
