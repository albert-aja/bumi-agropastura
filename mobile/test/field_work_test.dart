import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _Fresh implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Transport implements MutationTransport {
  _Transport(this.outcomes);
  final Map<String, MutationOutcome> outcomes;
  final sent = <String>[];

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    sent.add(record.localId);
    return outcomes[record.localId] ?? const MutationOutcome.success();
  }
}

class _Uploads implements UploadTransport {
  _Uploads(this.received);
  int received;
  final offsets = <int>[];
  var completed = false;

  @override
  Future<UploadState> initUpload(PendingAttachment a) async => UploadState(
    id: 'u1',
    receivedBytes: received,
    complete: false,
    chunkSize: 4,
  );

  @override
  Future<void> uploadChunk(
    String farmId,
    String uploadId,
    int offset,
    List<int> bytes,
  ) async {
    offsets.add(offset);
  }

  @override
  Future<void> completeUpload(String farmId, String uploadId) async =>
      completed = true;
}

final _t0 = DateTime.utc(2026, 4, 1, 7);

SyncRecord _record(
  String id,
  String group,
  int minute, {
  String type = 'work_order_start',
  Map<String, Object?> body = const {},
}) => SyncRecord(
  localId: id,
  tenantId: 'o',
  farmId: 'f',
  recordType: type,
  payload: {'group': group, 'path': '/x', 'body': body},
  createdAt: _t0.add(Duration(minutes: minute)),
  updatedAt: _t0,
  syncStatus: 'pending',
  idempotencyKey: id,
);

void main() {
  setUpAll(sqfliteFfiInit);

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);
    return db;
  }

  test(
    'a failed action holds back later actions on the same work order only',
    () async {
      final db = await openDb();
      await db.enqueue(_record('start', 'wo1', 0));
      await db.enqueue(
        _record('complete', 'wo1', 1, type: 'work_order_complete'),
      );
      await db.enqueue(_record('other', 'wo2', 2));
      final transport = _Transport({
        'start': const MutationOutcome.retryableError('offline'),
      });
      var now = _t0.add(const Duration(hours: 1));
      final engine = SyncEngine(
        db: db,
        tokenRefresher: _Fresh(),
        transport: transport,
        clock: () => now,
      );

      await engine.flushQueue();
      expect(transport.sent, ['start', 'other']);

      // still backing off: nothing of wo1 may overtake
      transport.sent.clear();
      await engine.flushQueue();
      expect(transport.sent, isEmpty);

      transport.outcomes.clear();
      now = now.add(const Duration(minutes: 1));
      await engine.flushQueue();
      expect(transport.sent, ['start', 'complete']);
    },
  );

  test('refused action stays blocking until the user discards it', () async {
    final db = await openDb();
    await db.enqueue(_record('start', 'wo1', 0));
    await db.enqueue(_record('complete', 'wo1', 1));
    final transport = _Transport({
      'start': const MutationOutcome.conflict('cancelled'),
    });
    final engine = SyncEngine(
      db: db,
      tokenRefresher: _Fresh(),
      transport: transport,
    );

    await engine.flushQueue();
    await engine.flushQueue();
    expect(transport.sent, ['start']);

    await db.discardRecord('start');
    await engine.flushQueue();
    expect(transport.sent, ['start', 'complete']);
  });

  test(
    'photo waits for its report, then resumes from the server offset',
    () async {
      final db = await openDb();
      final dir = await Directory.systemTemp.createTemp('bumi');
      addTearDown(() => dir.delete(recursive: true));
      final file = await File('${dir.path}/p').writeAsBytes(List.filled(10, 1));
      await db.enqueueAttachment(
        PendingAttachment(
          id: 'a1',
          farmId: 'f',
          subjectType: 'field_report',
          subjectId: 'r1',
          filePath: file.path,
          mimeType: 'image/jpeg',
          byteSize: 10,
          sha256: 'x',
          createdAt: _t0,
        ),
      );
      await db.enqueue(_record('report', 'r1', 0, type: 'field_report'));
      expect(await db.unsyncedCount(), 2);
      final uploads = _Uploads(4);
      final uploader = AttachmentUploader(db: db, transport: uploads);

      await uploader.flush();
      expect(uploads.offsets, isEmpty);

      await db.markSynced(localId: 'report', syncedAt: _t0);
      await uploader.flush();
      expect(uploads.offsets, [4, 8]);
      expect(uploads.completed, isTrue);
      expect(file.existsSync(), isFalse);
      expect(await db.unsyncedCount(), 0);
    },
  );

  test(
    'queued actions show on top of the cached order; refused ones do not',
    () {
      const order = WorkOrder(
        id: 'wo1',
        title: 't',
        status: 'assigned',
        checklist: [
          ChecklistItem(id: 'i1', label: 'a', required: true, done: false),
        ],
      );
      final start = _record('s', 'wo1', 0);
      final tick = SyncRecord(
        localId: 'c',
        tenantId: 'o',
        farmId: 'f',
        recordType: 'work_order_checklist',
        payload: {
          'group': 'wo1',
          'itemId': 'i1',
          'body': {'done': true},
        },
        createdAt: _t0,
        updatedAt: _t0,
        syncStatus: 'pending',
        idempotencyKey: 'c',
      );

      final shown = applyPending([order], [start, tick]).single;
      expect(shown.status, 'in_progress');
      expect(shown.requiredDone, isTrue);

      final refused = SyncRecord.fromRow({
        ...start.toRow(),
        'sync_status': 'conflict',
      });
      expect(applyPending([order], [refused]).single.status, 'assigned');
    },
  );

  test(
    'my work: mine or unassigned, open only, overdue then high priority',
    () {
      final now = DateTime(2026, 4, 10);
      WorkOrder o(
        String id, {
        String status = 'assigned',
        String? to,
        String p = 'normal',
        int due = 12,
      }) => WorkOrder(
        id: id,
        title: id,
        status: status,
        assignedTo: to,
        priority: p,
        dueDate: DateTime(2026, 4, due),
      );

      final ids = myWork(
        [
          o('later'),
          o('high', p: 'high'),
          o('late', due: 9),
          o('theirs', to: 'x'),
          o('done', status: 'completed'),
        ],
        'me',
        now,
      ).map((e) => e.id);

      expect(ids, ['late', 'high', 'later']);
    },
  );

  test(
    'equipment service reminders use meter or date cadence and ignore retired units',
    () {
      final now = DateTime.utc(2026, 4, 10, 12);
      final due = dueEquipmentServices([
        {
          'id': 'hours-due',
          'status': 'operational',
          'serviceIntervalHours': 100,
          'serviceBaselineHours': 1200,
          'engineHours': 1300,
        },
        {
          'id': 'days-due',
          'status': 'operational',
          'serviceIntervalDays': 30,
          'serviceBaselineAt': '2026-03-11T12:00:00Z',
        },
        {
          'id': 'hours-not-due',
          'status': 'operational',
          'serviceIntervalHours': 100,
          'serviceBaselineHours': 1200,
          'engineHours': 1299,
        },
        {
          'id': 'retired',
          'status': 'retired',
          'serviceIntervalDays': 1,
          'serviceBaselineAt': '2026-04-01T00:00:00Z',
        },
      ], now);

      expect(due.map((e) => e['id']), ['hours-due', 'days-due']);
    },
  );

  test('an accepted action stays visible without a server refresh', () async {
    final db = await openDb();
    await db.cacheDocs('f', 'work_order', [
      {'id': 'wo1', 'title': 't', 'status': 'assigned'},
    ]);
    await db.enqueue(_record('start', 'wo1', 0));
    final queued = await db.unsyncedRecords();
    await SyncEngine(
      db: db,
      tokenRefresher: _Fresh(),
      transport: _Transport({}),
    ).flushQueue();

    await keepSent(db, queued);

    expect(
      (await db.readDocs('f', 'work_order')).single['status'],
      'in_progress',
    );
  });

  test('upgrading a Phase 1 database keeps queued records', () async {
    final dir = await Directory.systemTemp.createTemp('bumi');
    addTearDown(() => dir.delete(recursive: true));
    final path = '${dir.path}/v1.db';
    final v1 = await databaseFactoryFfi.openDatabase(
      path,
      options: OpenDatabaseOptions(
        version: 1,
        onCreate: (db, _) => db.execute(
          'CREATE TABLE attachment_queue (local_attachment_id TEXT PRIMARY KEY)',
        ),
      ),
    );
    await v1.close();

    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: path,
    );
    await db.cacheDocs('f', 'work_order', [
      {'id': '1'},
    ]);
    expect(await db.readDocs('f', 'work_order'), hasLength(1));
    await db.close();
  });

  test('checklist item keeps watchOut through json and copyWith', () {
    final item = ChecklistItem.fromJson(const {
      'id': 'i1',
      'label': 'A',
      'required': true,
      'done': false,
      'watchOut': 'Do not guess',
    });
    expect(item.watchOut, 'Do not guess');
    expect(item.copyWith(done: true).watchOut, 'Do not guess');
    expect(ChecklistItem.fromJson(item.toJson()).watchOut, 'Do not guess');

    final old = ChecklistItem.fromJson(const {'id': 'i2', 'label': 'B'});
    expect(old.watchOut, isNull);
  });
}
