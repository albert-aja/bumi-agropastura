import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

class _Uploads implements UploadTransport {
  final offsets = <int>[];

  @override
  Future<UploadState> initUpload(PendingAttachment a) async =>
      const UploadState(id: 'u1', receivedBytes: 0, complete: false, chunkSize: 1024);

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async =>
      offsets.add(offset);

  @override
  Future<void> completeUpload(String farmId, String uploadId) async {}
}

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    return db;
  }

  /// A controller whose sync does nothing, so the queue can be inspected.
  FieldWorkController controller(LocalDatabase db) {
    final container = ProviderContainer(overrides: [
      localDatabaseProvider.overrideWith((ref) async => db),
      sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
      fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
    ]);
    addTearDown(container.dispose);
    return container.read(fieldWorkProvider.notifier);
  }

  Future<List<SyncRecord>> fireRecords(LocalDatabase db) async =>
      (await db.unsyncedRecords()).where((r) => r.recordType.startsWith('fire_')).toList();

  test('a double tap starts one patrol', () async {
    final db = await openDb();
    final work = controller(db);
    await Future.wait([work.startPatrol(), work.startPatrol()]);
    expect((await fireRecords(db)).map((r) => r.recordType), ['fire_patrol']);
  });

  test('an open patrol survives a new controller', () async {
    final db = await openDb();
    await controller(db).startPatrol();
    final again = controller(db);
    await again.load();
    expect(again.state.activePatrol, isNotNull);
    expect(again.state.activePatrol!['id'], (await fireRecords(db)).single.localId);
  });

  test('stop and finish are queued after the start, on the same patrol', () async {
    final db = await openDb();
    final work = controller(db);
    await work.startPatrol();
    await work.addPatrolStop(answers: {'dry_fuel': true});
    await work.finishPatrol();
    final records = await fireRecords(db);
    expect(records.map((r) => r.recordType), ['fire_patrol', 'fire_stop', 'fire_finish']);
    expect(records.map((r) => r.payload['group']).toSet(), hasLength(1));
    await work.load();
    expect(work.state.activePatrol, isNull);
  });

  test('a stop without GPS is saved without a location', () async {
    final db = await openDb();
    final work = controller(db);
    await work.startPatrol();
    await work.addPatrolStop(answers: {'dry_fuel': false}, gps: null);
    final body = (await fireRecords(db)).last.payload['body']! as Map;
    expect(body.containsKey('lat'), isFalse);
    expect(body.containsKey('lon'), isFalse);
    expect(body['answers'], {'dry_fuel': false});
  });

  test('a stop photo waits until its stop has synced', () async {
    final db = await openDb();
    final work = controller(db);
    final dir = await Directory.systemTemp.createTemp('fire_test');
    addTearDown(() => dir.delete(recursive: true));
    final file = File('${dir.path}/smoke.jpg')..writeAsBytesSync(List.filled(10, 7));
    await work.startPatrol();
    await work.addPatrolStop(
      answers: {'smoke_or_fire': true},
      photos: [CapturedPhoto(file.path, 'image/jpeg')],
    );
    final stop = (await fireRecords(db)).firstWhere((r) => r.recordType == 'fire_stop');
    final uploads = _Uploads();
    final uploader = AttachmentUploader(db: db, transport: uploads);

    await uploader.flush();
    expect(uploads.offsets, isEmpty);

    await db.markSynced(localId: stop.localId, syncedAt: DateTime.now().toUtc());
    await uploader.flush();
    expect(uploads.offsets, [0]);
  });
}
