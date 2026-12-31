import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  final now = DateTime.utc(2026, 6, 15, 3, 0);

  test('headEvent builds purchase request to /livestock/head-events', () {
    final req = buildRequest(
      OpsAction.headEvent,
      {
        'groupId': 'herd-1',
        'eventType': 'purchase',
        'heads': '4',
        'date': '2026-06-15',
        'reason': 'Bought from local breeder',
      },
      id: 'evt-1',
      now: now,
    );
    expect(req.recordType, 'livestock_head_event');
    expect(req.path, '/livestock/head-events');
    expect(req.group, 'herd-1');
    expect(req.body['eventType'], 'purchase');
    expect(req.body['heads'], 4);
    expect(req.body['eventDate'], '2026-06-15');
    expect(req.body['reason'], 'Bought from local breeder');
    expect(req.holdOnRefusal, isTrue);
  });

  test('birth builds request with dam, sire, and tagged offspring', () {
    final req = buildRequest(
      OpsAction.birth,
      {
        'groupId': 'herd-1',
        'damId': 'cow-1',
        'sireId': 'bull-1',
        'bornOn': '2026-06-15',
        'liveBorn': '1',
        'offspringTag': 'CALF-01',
        'offspringSex': 'female',
      },
      id: 'birth-1',
      now: now,
    );
    expect(req.recordType, 'livestock_birth');
    expect(req.path, '/livestock/births');
    expect(req.group, 'herd-1');
    expect(req.body['damId'], 'cow-1');
    expect(req.body['sireId'], 'bull-1');
    expect(req.body['liveBorn'], 1);
    expect(req.body['offspring'], [
      {'tag': 'CALF-01', 'sex': 'female'},
    ]);
  });

  test('cropTreatment includes linked spray stock metadata and omits unlisted sentinel', () {
    final linked = buildRequest(
      OpsAction.cropTreatment,
      {
        'zoneId': 'zone-1',
        'inventoryItemId': 'item-1',
        'productVersionId': 'ver-1',
        'uomCode': 'L',
        'productName': 'Mancozeb 80 WP',
        'phiDays': '14',
        'reiHours': '24',
        'quantityUsed': '2.5',
      },
      id: 'tr-1',
      now: now,
    );
    expect(linked.body['inventoryItemId'], 'item-1');
    expect(linked.body['productVersionId'], 'ver-1');
    expect(linked.body['uomCode'], 'L');
    expect(linked.body['phiDays'], 14);
    expect(linked.body['reiHours'], 24);
    expect(linked.body['quantityUsed'], 2.5);

    final manual = buildRequest(
      OpsAction.cropTreatment,
      {
        'zoneId': 'zone-1',
        'inventoryItemId': unlistedSpray,
        'productName': 'Manual Spray',
        'phiDays': '7',
      },
      id: 'tr-2',
      now: now,
    );
    expect(manual.body.containsKey('inventoryItemId'), isFalse);
    expect(manual.body.containsKey('productVersionId'), isFalse);
  });

  test('computeReentryAllowedAt returns null for blank/zero and adds hours otherwise', () {
    expect(computeReentryAllowedAt(now, null), isNull);
    expect(computeReentryAllowedAt(now, ''), isNull);
    expect(computeReentryAllowedAt(now, '0'), isNull);
    expect(
      computeReentryAllowedAt(now, '12'),
      DateTime.utc(2026, 6, 15, 15, 0),
    );
  });
}
