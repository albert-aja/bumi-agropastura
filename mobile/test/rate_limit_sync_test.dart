import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _AlwaysFresh implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Stop429Transport implements MutationTransport {
  int calls = 0;

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    calls++;
    return const MutationOutcome.retryableError('too many requests', stopQueue: true);
  }
}

class _FakeUploadTransport implements UploadTransport {
  _FakeUploadTransport(this.statuses);
  final List<int> statuses;
  int calls = 0;

  @override
  Future<UploadState> initUpload(PendingAttachment a) async {
    final status = statuses[calls++];
    if (status >= 400) {
      throw DioException(
        requestOptions: RequestOptions(path: '/init'),
        response: Response(requestOptions: RequestOptions(path: '/init'), statusCode: status),
        type: DioExceptionType.badResponse,
      );
    }
    return const UploadState(id: 'u1', receivedBytes: 0, complete: true, chunkSize: 1024);
  }

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async {}

  @override
  Future<void> completeUpload(String farmId, String uploadId) async {}
}

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  test('sync_429_keepsRecordQueuedAndStopsRound', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_rl_sync_');
    addTearDown(() => dir.deleteSync(recursive: true));
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: '${dir.path}/test.db');
    addTearDown(db.close);

    final now = DateTime.utc(2026, 12, 28);
    await db.enqueue(SyncRecord(
      localId: 'r1',
      tenantId: 'org-1',
      farmId: 'f1',
      recordType: 'field_reading',
      idempotencyKey: 'k1',
      payload: {'path': '/farms/f1/readings', 'body': {'id': 'r1'}, 'group': 'g1'},
      createdAt: now,
      updatedAt: now,
      syncStatus: 'pending',
    ));
    await db.enqueue(SyncRecord(
      localId: 'r2',
      tenantId: 'org-1',
      farmId: 'f1',
      recordType: 'field_reading',
      idempotencyKey: 'k2',
      payload: {'path': '/farms/f1/readings', 'body': {'id': 'r2'}, 'group': 'g2'},
      createdAt: now,
      updatedAt: now,
      syncStatus: 'pending',
    ));

    final transport = _Stop429Transport();
    final engine = SyncEngine(
      db: db,
      tokenRefresher: _AlwaysFresh(),
      transport: transport,
      clock: () => now,
    );
    final res = await engine.flushQueue();
    expect(transport.calls, 1);
    expect(res.retried, 1);
    expect(res.rejected, 0);
    expect((await db.unsyncedRecords()).length, 2);
  });

  test('rejectsPhotoOn400_retriesOn429', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_rl_photo_');
    addTearDown(() => dir.deleteSync(recursive: true));
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: '${dir.path}/test.db');
    addTearDown(db.close);

    final f1 = File('${dir.path}/p1.jpg')..writeAsBytesSync([1, 2, 3]);
    final f2 = File('${dir.path}/p2.jpg')..writeAsBytesSync([4, 5, 6]);
    await db.enqueueAttachment(PendingAttachment(
      id: 'a1',
      farmId: 'f1',
      subjectType: 'field_report',
      subjectId: 'rep-1',
      filePath: f1.path,
      mimeType: 'image/jpeg',
      byteSize: 3,
      sha256: 'abc',
      status: 'pending',
      createdAt: DateTime.utc(2026, 12, 28),
    ));
    await db.enqueueAttachment(PendingAttachment(
      id: 'a2',
      farmId: 'f1',
      subjectType: 'field_report',
      subjectId: 'rep-2',
      filePath: f2.path,
      mimeType: 'image/jpeg',
      byteSize: 3,
      sha256: 'def',
      status: 'pending',
      createdAt: DateTime.utc(2026, 12, 28),
    ));

    // First photo gets 429: stays pending and stops the round (second photo not called).
    final t429 = _FakeUploadTransport([429, 200]);
    await AttachmentUploader(db: db, transport: t429).flush();
    expect(t429.calls, 1);
    var rows = {for (final a in await db.pendingAttachments()) a.id: a};
    expect(rows['a1']!.status, 'pending');
    expect(rows['a2']!.status, 'pending');

    // Now first photo gets 400: marked rejected and round continues.
    final t400 = _FakeUploadTransport([400, 200]);
    await AttachmentUploader(db: db, transport: t400).flush();
    expect(t400.calls, 2);
    rows = {for (final a in await db.pendingAttachments()) a.id: a};
    expect(rows['a1']!.status, 'rejected');
  });

  test('a loss photo refused with 403 waits for its record to sync', () async {
    sqfliteFfiInit();
    final dir = await Directory.systemTemp.createTemp('loss-photo');
    addTearDown(() => dir.delete(recursive: true));
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: '${dir.path}/test.db');
    addTearDown(db.close);
    var n = 0;
    for (final type in ['livestock_event', 'aqua_event', 'harvest_write_off', 'cold_movement', 'field_report']) {
      final file = File('${dir.path}/$n.jpg')..writeAsBytesSync([1, 2, 3]);
      await db.enqueueAttachment(
        PendingAttachment(
          id: type,
          farmId: 'f1',
          subjectType: type,
          subjectId: 'record-$n',
          filePath: file.path,
          mimeType: 'image/jpeg',
          byteSize: 3,
          sha256: 'abc',
          createdAt: DateTime(2026, 1, 1, 0, n++),
        ),
      );
    }

    await AttachmentUploader(db: db, transport: _FakeUploadTransport([403, 403, 403, 403, 403])).flush();

    final rows = {for (final a in await db.pendingAttachments()) a.id: a.status};
    final errors = {for (final a in await db.pendingAttachments()) a.id: a.lastError};
    expect(rows, {
      'livestock_event': 'rejected',
      'aqua_event': 'rejected',
      'harvest_write_off': 'rejected',
      'cold_movement': 'rejected',
      'field_report': 'rejected',
    });
    expect(errors.values, everyElement('ACCESS_DENIED'));
  });
}
