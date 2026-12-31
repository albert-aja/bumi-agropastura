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

  test('M8: consumption_intent retries automatically with same Idempotency-Key after dropped reply', () async {
    final db = await openMemDb();
    addTearDown(db.close);
    var now = DateTime.utc(2026, 4, 1, 7, 0);
    await db.enqueue(rec('stock-1', 'consumption_intent', now));

    var attempt = 0;
    final transport = _FakeTransport((r) {
      attempt++;
      if (attempt == 1) return const MutationOutcome.retryableError('receiveTimeout');
      return const MutationOutcome.success(serverId: 'srv-stock-1');
    });

    final engine = SyncEngine(
      db: db,
      tokenRefresher: _FakeRefresher(true),
      transport: transport,
      clock: () => now,
    );

    final first = await engine.flushQueue();
    expect(first.retried, 1);
    expect(first.conflicts, 0);
    final afterDrop = (await db.getRecord('stock-1'))!;
    expect(afterDrop.syncStatus, 'failed');
    expect(afterDrop.conflictStatus, 'none');
    expect(afterDrop.idempotencyKey, 'idem-stock-1');

    // Advance past 5s backoff and flush again: same Idempotency-Key is resent and succeeds.
    now = now.add(const Duration(seconds: 6));
    final second = await engine.flushQueue();
    expect(second.synced, 1);
    expect(transport.seenKeys, ['idem-stock-1', 'idem-stock-1']);
    expect((await db.getRecord('stock-1'))!.syncStatus, 'synced');
  });

  test('M8: consumption_intent stops without retrying on 409 conflict or 422 rejection', () async {
    final db = await openMemDb();
    addTearDown(db.close);
    var now = DateTime.utc(2026, 4, 1, 7, 0);
    await db.enqueue(rec('s409', 'consumption_intent', now));
    await db.enqueue(rec('s422', 'consumption_intent', now.add(const Duration(seconds: 1))));

    final transport = _FakeTransport((r) => r.localId == 's409'
        ? const MutationOutcome.conflict('RESERVATION_CONSUMER_MISMATCH')
        : const MutationOutcome.rejected('invalid quantity'));

    final engine = SyncEngine(
      db: db,
      tokenRefresher: _FakeRefresher(true),
      transport: transport,
      clock: () => now,
    );

    final first = await engine.flushQueue();
    expect(first.conflicts, 1);
    expect(first.rejected, 1);
    expect(transport.seenKeys, ['idem-s409', 'idem-s422']);

    // Subsequent flushes do not retry refused stock intents.
    now = now.add(const Duration(hours: 1));
    final second = await engine.flushQueue();
    expect(second.synced, 0);
    expect(second.retried, 0);
    expect(transport.seenKeys, ['idem-s409', 'idem-s422']);
  });

  group('hasSendableWork', () {
    final t0 = DateTime.utc(2026, 4, 1, 7);
    SyncRecord row(String id, String status, {String? group, bool? holds, String type = 'field_reading'}) => SyncRecord(
      localId: id,
      tenantId: 'o',
      farmId: 'f',
      recordType: type,
      payload: {'group': ?group, 'holdOnRefusal': ?holds},
      createdAt: t0,
      updatedAt: t0,
      syncStatus: status,
      idempotencyKey: id,
    );
    PendingAttachment photo(String subject, {String status = 'pending'}) => PendingAttachment(
      id: 'p',
      farmId: 'f',
      subjectType: 'field_report',
      subjectId: subject,
      filePath: '/tmp/p',
      mimeType: 'image/jpeg',
      byteSize: 1,
      sha256: 'x',
      createdAt: t0,
      status: status,
    );

    final cases = <String, (List<SyncRecord>, List<PendingAttachment>, bool)>{
      'empty queue': ([], [], false),
      'one pending': ([row('1', 'pending')], [], true),
      'one waiting for its retry': ([row('1', 'failed')], [], true),
      'one refused': ([row('1', 'conflict')], [], false),
      'behind a refused record of its group': (
        [row('1', 'conflict', group: 'g'), row('2', 'pending', group: 'g')], [], false),
      'refused record does not hold its group': (
        [row('1', 'conflict', group: 'g', holds: false), row('2', 'pending', group: 'g')], [], true),
      'another group goes on': (
        [row('1', 'conflict', group: 'g'), row('2', 'pending', group: 'h')], [], true),
      'photo alone': ([], [photo('r')], true),
      'refused photo': ([], [photo('r', status: 'rejected')], false),
      'photo of a refused report': (
        [row('1', 'conflict', group: 'r', type: 'field_report')], [photo('r')], false),
    };
    for (final MapEntry(key: name, value: (records, photos, expected)) in cases.entries) {
      test(name, () => expect(hasSendableWork(records, photos), expected));
    }
  });
}
