import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/handover_screen.dart';
import 'package:bumi_mobile/features/ops/signature_pad.dart';
import 'package:bumi_mobile/features/work/field_capture.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

Map<String, Object?>? receipt({
  String? signatureClientId = 'sig',
  String? photoClientId = 'pic',
  String noPhotoReason = '',
  String receiver = 'Rudi',
  List<Map<String, String>>? lines,
}) => buildHandoverReceipt(
  id: 'r',
  deliveryNoteId: 'n',
  receivedAt: '2027-01-02T03:00:00Z',
  receiverName: receiver,
  receivedWeight: '',
  signatureClientId: signatureClientId,
  photoClientId: photoClientId,
  noPhotoReason: noPhotoReason,
  lines: lines ?? [
    {'sheetLineId': 'l1', 'accepted': '90'},
  ],
);

void main() {
  test('a blank rejected count or weight is sent as unknown, not zero', () {
    final body = receipt()!;
    final line = (body['lines']! as List).single as Map;
    expect(line['acceptedQty'], 90);
    expect(line['rejectedQty'], isNull);
    expect(body['receivedWeightKg'], isNull);
    expect(body['noPhotoReason'], isNull);
  });

  test('a receipt needs a receiver, a signature, a photo or a reason, and every line', () {
    expect(receipt(receiver: ' '), isNull);
    expect(receipt(signatureClientId: null), isNull);
    expect(receipt(photoClientId: null), isNull);
    expect(receipt(photoClientId: null, noPhotoReason: 'camera broke')?['noPhotoReason'], 'camera broke');
    expect(receipt(lines: [{'sheetLineId': 'l1'}]), isNull);
    expect(receipt(lines: [{'sheetLineId': 'l1', 'accepted': '90', 'rejected': '2'}]), isNull);
    expect(receipt(lines: [{'sheetLineId': 'l1', 'accepted': '90', 'rejected': '2', 'reason': 'damaged'}]), isNotNull);
  });

  test('the files are queued under the ids the receipt promised', () {
    const signature = CapturedPhoto('s.png', 'image/png');
    const photo = CapturedPhoto('p.jpg', 'image/jpeg');
    final body = receipt()!;
    expect(handoverUploads(body, signature, photo).map((u) => u.$1), ['sig', 'pic']);
    expect(handoverUploads(receipt(photoClientId: null, noPhotoReason: 'x')!, signature, null).map((u) => u.$1), ['sig']);
  });

  test('a tap is not a signature', () {
    expect(isSignature([]), isFalse);
    expect(isSignature([[const Offset(10, 10)]]), isFalse);
    expect(isSignature([[const Offset(10, 10), const Offset(12, 10)]]), isFalse);
    expect(isSignature([[const Offset(10, 10), const Offset(80, 30)]]), isTrue);
  });

  test('a receipt is queued only when its files could be copied', () async {
    TestWidgetsFlutterBinding.ensureInitialized();
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
    final dir = await Directory.systemTemp.createTemp('handover');
    await databaseFactory.setDatabasesPath(dir.path);
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    final container = ProviderContainer(overrides: [
      localDatabaseProvider.overrideWith((ref) async => db),
      sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
    ]);
    addTearDown(() async {
      container.dispose();
      await db.close();
    });
    final work = container.read(fieldWorkProvider.notifier);
    final file = File('${dir.path}/sig.png')..writeAsBytesSync([1, 2, 3]);
    final body = receipt()!;

    await expectLater(
      work.submitHandoverReceipt(body, CapturedPhoto(file.path, 'image/png'),
          CapturedPhoto('${dir.path}/gone.jpg', 'image/jpeg')),
      throwsA(isA<FileSystemException>()),
    );
    expect(await db.unsyncedRecords(), isEmpty);
    expect(await db.pendingAttachments(), isEmpty);

    await work.submitHandoverReceipt(body, CapturedPhoto(file.path, 'image/png'),
        CapturedPhoto(file.path, 'image/jpeg'));
    expect((await db.unsyncedRecords()).single.recordType, 'handover_receipt');
    expect((await db.pendingAttachments()).map((a) => a.id).toSet(), {'sig', 'pic'});
  });
}
