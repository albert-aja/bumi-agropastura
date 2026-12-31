import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/harvest/harvest_forms.dart';
import 'package:bumi_mobile/features/harvest/mill_ticket_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

class _FakeDb implements LocalDatabase {
  _FakeDb(this._attachments, this._records);
  final List<PendingAttachment> _attachments;
  final List<SyncRecord> _records;
  final List<String> marked = [];

  @override
  Future<List<PendingAttachment>> pendingAttachments({String? userId}) async => _attachments;
  @override
  Future<List<SyncRecord>> unsyncedRecords({String? userId}) async => _records;
  @override
  Future<void> markAttachment(String id, String status, {String? error}) async {
    marked.add('$id:$status');
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakeUploadTransport implements UploadTransport {
  int calls = 0;
  @override
  Future<UploadState> initUpload(PendingAttachment a) async {
    calls++;
    return const UploadState(id: 'u1', receivedBytes: 0, complete: true, chunkSize: 256 * 1024);
  }

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async {}
  @override
  Future<void> completeUpload(String farmId, String uploadId) async {}
}

void main() {
  test('sinceHarvest gives hours below 48, then days; a date is always days', () {
    final now = DateTime(2027, 1, 2, 12);
    expect(sinceHarvest({'harvestedAt': now.subtract(const Duration(hours: 47)).toIso8601String()}, now), (value: 47, days: false));
    expect(sinceHarvest({'harvestedAt': now.subtract(const Duration(hours: 48)).toIso8601String()}, now), (value: 2, days: true));
    expect(sinceHarvest({'harvestedOn': '2027-01-01'}, now), (value: 1, days: true));
    expect(sinceHarvest(const {}, now), isNull);
  });

  test('queued harvests count, and a queued load ends the ones before it', () {
    final now = DateTime.utc(2027, 1, 1, 12);
    SyncRecord queued(String type, Map<String, Object?> body) => SyncRecord(
      localId: '$type-${body.values.first}',
      tenantId: 't',
      farmId: 'f',
      recordType: type,
      payload: {'body': body},
      createdAt: now,
      updatedAt: now,
      syncStatus: 'pending',
      idempotencyKey: '$type-${body.values.first}',
    );
    final records = [
      queued('palm_harvest', {'observedAt': '2027-01-01T06:00:00Z', 'blockId': 'b1'}),
      queued('palm_harvest', {'observedAt': '2027-01-01T09:00:00Z', 'blockId': 'b1'}),
    ];
    DateTime? oldest() => oldestUnloadedHarvest(blockId: 'b1', zoneIds: {'z1'}, cues: const [], records: records, now: now)?.harvestedAt;

    expect(oldest(), DateTime.utc(2027, 1, 1, 6));
    records.add(queued('truck_load', {
      'loadedAt': '2027-01-01T10:00:00Z',
      'lines': [
        {'zoneId': 'z1', 'bunches': 5},
      ],
    }));
    expect(oldest(), isNull);
  });

  test('buildTruckLoad validates lines and sends integer bunches', () {
    final now = DateTime.utc(2026, 4, 10, 8);
    expect(buildTruckLoad(id: 'l1', plate: 'BK 1', driver: 'Budi', lines: {}, loadedAt: now), isNull);
    expect(buildTruckLoad(id: 'l1', plate: 'BK 1', driver: 'Budi', lines: {'z1': '0'}, loadedAt: now), isNull);
    expect(buildTruckLoad(id: 'l1', plate: 'BK 1', driver: 'Budi', lines: {'z1': '1.5'}, loadedAt: now), isNull);

    final ok = buildTruckLoad(id: 'l1', plate: ' BK 1 ', driver: ' Budi ', lines: {'z1': '410', 'z2': ''}, loadedAt: now);
    expect(ok, isNotNull);
    expect(ok!['plate'], 'BK 1');
    expect((ok['lines']! as List).single, {'zoneId': 'z1', 'bunches': 410});
  });

  test('buildMillTicket validates weights, cut, and optional grading with no price field', () {
    final now = DateTime.utc(2026, 4, 10, 10);
    // swapped weights
    expect(
      buildMillTicket(id: 't1', loadId: 'l1', millId: 'm1', ticketNo: 'T-1', gross: '3000', tare: '8000', deduction: '', weighedAt: now),
      isNull,
    );
    // blank tare
    expect(
      buildMillTicket(id: 't1', loadId: 'l1', millId: 'm1', ticketNo: 'T-1', gross: '8000', tare: '', deduction: '', weighedAt: now),
      isNull,
    );
    // blank deduction omits key and grading
    final plain = buildMillTicket(id: 't1', loadId: 'l1', millId: 'm1', ticketNo: 'T-1', gross: '8000', tare: '3000', deduction: '', weighedAt: now);
    expect(plain, isNotNull);
    expect(plain!.containsKey('deductionKg'), isFalse);
    expect(plain.containsKey('grading'), isFalse);
    expect(plain.containsKey('pricePerKg'), isFalse);

    // grading mismatch -> null
    expect(
      buildMillTicket(
        id: 't2', loadId: 'l1', millId: 'm1', ticketNo: 'T-2', gross: '8000', tare: '3000', deduction: '150', weighedAt: now,
        grading: {'unripe': (kg: '100', percent: '2')},
      ),
      isNull,
    );
    // grading matches; blank percent omitted
    final graded = buildMillTicket(
      id: 't2', loadId: 'l1', millId: 'm1', ticketNo: 'T-2', gross: '8000', tare: '3000', deduction: '150', weighedAt: now,
      grading: {'unripe': (kg: '100', percent: '2'), 'dirt': (kg: '50', percent: '')},
    );
    expect(graded, isNotNull);
    final rows = graded!['grading']! as List<Map<String, Object?>>;
    expect(rows.length, 2);
    expect(rows[0]['percent'], 2.0);
    expect(rows[1].containsKey('percent'), isFalse);
  });

  test('openLoads includes queued load and hides load with queued ticket', () {
    final cached = [
      {'id': 'l-cached', 'rootId': 'l-cached', 'plate': 'BK 1', 'driverName': 'A', 'loadedAt': '2026-04-10T08:00:00Z'},
      {'id': 'l-done', 'rootId': 'l-done', 'plate': 'BK 2', 'driverName': 'B', 'loadedAt': '2026-04-10T08:00:00Z'},
    ];
    final queued = [
      SyncRecord(
        localId: 'l-new',
        tenantId: 't1',
        farmId: 'f1',
        recordType: 'truck_load',
        payload: {'body': {'id': 'l-new', 'plate': 'BK 3', 'driverName': 'C', 'loadedAt': '2026-04-10T09:00:00Z'}},
        idempotencyKey: 'k1',
        createdAt: DateTime.utc(2026, 4, 10),
        updatedAt: DateTime.utc(2026, 4, 10),
        syncStatus: 'pending',
        retryCount: 0,
      ),
      SyncRecord(
        localId: 't-1',
        tenantId: 't1',
        farmId: 'f1',
        recordType: 'mill_ticket',
        payload: {'body': {'id': 't-1', 'loadId': 'l-done'}},
        idempotencyKey: 'k2',
        createdAt: DateTime.utc(2026, 4, 10),
        updatedAt: DateTime.utc(2026, 4, 10),
        syncStatus: 'pending',
        retryCount: 0,
      ),
    ];

    final ids = openLoads(cached, queued).map((l) => l.rootId).toSet();
    expect(ids, {'l-cached', 'l-new'});
  });

  test('sync policies mark truck_load and mill_ticket as appendOnly', () {
    expect(policyForRecordType('truck_load'), ConflictPolicy.appendOnly);
    expect(policyForRecordType('mill_ticket'), ConflictPolicy.appendOnly);
  });

  test('ticketPhoto_waitsForItsTicket', () async {
    final tmp = await Directory.systemTemp.createTemp('bumi_ticket_test');
    final photo = File('${tmp.path}/t.jpg')..writeAsBytesSync([1, 2, 3]);
    try {
      final att = PendingAttachment(
        id: 'a1',
        farmId: 'f1',
        subjectType: 'mill_ticket',
        subjectId: 'ticket-local-1',
        filePath: photo.path,
        mimeType: 'image/jpeg',
        byteSize: 3,
        sha256: 'abc',
        createdAt: DateTime.utc(2026, 4, 10),
        status: 'pending',
      );
      final unsentTicket = SyncRecord(
        localId: 'ticket-local-1',
        tenantId: 't1',
        farmId: 'f1',
        recordType: 'mill_ticket',
        payload: {'group': 'load:l1', 'body': {'id': 'ticket-local-1'}},
        idempotencyKey: 'k1',
        createdAt: DateTime.utc(2026, 4, 10),
        updatedAt: DateTime.utc(2026, 4, 10),
        syncStatus: 'pending',
        retryCount: 0,
      );
      final transport = _FakeUploadTransport();
      final uploader = AttachmentUploader(db: _FakeDb([att], [unsentTicket]), transport: transport);
      await uploader.flush();
      expect(transport.calls, 0);

      // Once ticket is synced (no longer in unsyncedRecords), photo uploads
      final db2 = _FakeDb([att], []);
      final uploader2 = AttachmentUploader(db: db2, transport: transport);
      await uploader2.flush();
      expect(transport.calls, 1);
      expect(db2.marked, ['a1:uploaded']);
    } finally {
      if (tmp.existsSync()) tmp.deleteSync(recursive: true);
    }
  });

  testWidgets('MillTicketScreen shows swapped weights message in EN and ID and disables Save', (tester) async {
    for (final (locale, expected) in const [
      (Locale('en'), 'Gross weight must be more than empty weight.'),
      (Locale('id'), 'Berat bruto harus lebih besar dari berat tarra.'),
    ]) {
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            fieldWorkProvider.overrideWith((ref) => _StaticWorkController(ref)),
          ],
          child: MaterialApp(
            locale: locale,
            supportedLocales: AppLocalizations.supportedLocales,
            localizationsDelegates: bumiLocalizationsDelegates,
            home: const MillTicketScreen(),
          ),
        ),
      );
      await tester.pumpAndSettle();

      final grossField = find.byType(TextField).at(1);
      final tareField = find.byType(TextField).at(2);
      await tester.enterText(grossField, '3000');
      await tester.enterText(tareField, '8000');
      await tester.pump();

      expect(find.text(expected), findsOneWidget);
      final saveButton = tester.widget<FilledButton>(find.byType(FilledButton));
      expect(saveButton.onPressed, isNull);
    }
  });
}

class _StaticWorkController extends FieldWorkController {
  _StaticWorkController(super.ref) {
    state = const FieldWorkState(
      mills: [
        {'id': 'm1', 'name': 'PKS A'},
      ],
      openLoads: [
        {'id': 'l1', 'rootId': 'l1', 'plate': 'BK 1', 'driverName': 'Budi', 'loadedAt': '2026-04-10T08:00:00Z'},
      ],
    );
  }
  @override
  Future<void> load() async {}
}
