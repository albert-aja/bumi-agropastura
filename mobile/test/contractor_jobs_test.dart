import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/features/ops/contractor_jobs_forms.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  group('buildContractorProgress', () {
    test('omits blank completedQuantity instead of coercing to 0', () {
      final body = buildContractorProgress(
        id: 'p-1',
        progressDate: '2026-12-05',
        progressPctText: '60',
        completedQuantityText: '   ',
        note: 'Canal halfway dredged',
      );
      expect(body, isNotNull);
      expect(body!['progressPct'], 60);
      expect(body.containsKey('completedQuantity'), isFalse);
    });

    test('rejects invalid percentage, negative quantity, or blank note', () {
      expect(
        buildContractorProgress(
          id: 'p-1',
          progressDate: '2026-12-05',
          progressPctText: '120',
          note: 'Too high',
        ),
        isNull,
      );
      expect(
        buildContractorProgress(
          id: 'p-1',
          progressDate: '2026-12-05',
          progressPctText: '50',
          completedQuantityText: '-1',
          note: 'Negative qty',
        ),
        isNull,
      );
      expect(
        buildContractorProgress(
          id: 'p-1',
          progressDate: '2026-12-05',
          progressPctText: '50',
          note: '   ',
        ),
        isNull,
      );
    });
  });

  test('contractor_progress is append-only and holds back queued photos until synced', () {
    expect(policyForRecordType('contractor_progress'), ConflictPolicy.appendOnly);

    final rec = SyncRecord(
      localId: 'prog-1',
      tenantId: 'org-1',
      farmId: 'farm-1',
      recordType: 'contractor_progress',
      payload: const {
        'group': 'contractor_job:job-1',
        'path': '/crews/contractor-jobs/job-1/progress',
        'body': {},
      },
      createdAt: DateTime.utc(2026, 12, 5),
      updatedAt: DateTime.utc(2026, 12, 5),
      syncStatus: 'pending',
      idempotencyKey: 'k-1',
    );
    expect(unsentPhotoSubjects([rec]), contains('prog-1'));
  });
}
