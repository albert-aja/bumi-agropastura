import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  final now = DateTime.utc(2026, 12, 28, 10, 0);

  test('manure, digesterFeed and gasLog are neither livestock nor equipment events', () {
    expect(OpsAction.manure.isLivestock, isFalse);
    expect(OpsAction.manure.isEquipment, isFalse);
    expect(OpsAction.digesterFeed.isLivestock, isFalse);
    expect(OpsAction.digesterFeed.isEquipment, isFalse);
    expect(OpsAction.gasLog.isLivestock, isFalse);
    expect(OpsAction.gasLog.isEquipment, isFalse);

    expect(OpsAction.feed.isLivestock, isTrue);
    expect(OpsAction.movement.isLivestock, isTrue);
    expect(OpsAction.engineHours.isEquipment, isTrue);
  });

  test('buildRequest builds exact path and body for manure collection', () {
    final req = buildRequest(
      OpsAction.manure,
      {
        'penId': 'pen-1',
        'date': '2026-12-28',
        'form': 'solid',
        'quantity': '120.5',
        'basis': 'measured',
        'note': '  morning scrape  ',
      },
      id: 'id-manure-1',
      now: now,
    );

    expect(req.recordType, 'manure_lot');
    expect(req.group, 'pen-1');
    expect(req.path, '/manure/lots');
    expect(req.body, {
      'id': 'id-manure-1',
      'penId': 'pen-1',
      'collectedOn': '2026-12-28',
      'form': 'solid',
      'quantity': 120.5,
      'basis': 'measured',
      'note': 'morning scrape',
    });
  });

  test('buildRequest builds exact path and body for digester feed', () {
    final req = buildRequest(
      OpsAction.digesterFeed,
      {
        'digesterId': 'dig-1',
        'lotId': 'lot-1',
        'quantity': '80',
        'date': '2026-12-28',
      },
      id: 'id-feed-1',
      now: now,
    );

    expect(req.recordType, 'digester_feed');
    expect(req.group, 'dig-1');
    expect(req.path, '/biogas/digesters/dig-1/feeds');
    expect(req.body, {
      'id': 'id-feed-1',
      'lotId': 'lot-1',
      'quantity': 80,
      'fedOn': '2026-12-28',
    });
  });

  test('buildRequest leaves blank kWh absent (not 0) for gas log', () {
    final req = buildRequest(
      OpsAction.gasLog,
      {
        'digesterId': 'dig-1',
        'date': '2026-12-28',
        'gasM3': '10.25',
        'electricityKwh': '',
        'gasUse': 'cooking',
      },
      id: 'id-gas-1',
      now: now,
    );

    expect(req.recordType, 'gas_log');
    expect(req.group, 'dig-1');
    expect(req.path, '/biogas/digesters/dig-1/logs');
    expect(req.body.containsKey('electricityKwh'), isFalse);
    expect(req.body, {
      'id': 'id-gas-1',
      'loggedOn': '2026-12-28',
      'gasM3': 10.25,
      'gasUse': 'cooking',
    });
  });

  test('gasLog requires gasM3 or electricityKwh; 0 is a valid value', () {
    final emptyBad = invalidFields(OpsAction.gasLog, {
      'digesterId': 'dig-1',
      'date': '2026-12-28',
    });
    expect(emptyBad, containsAll(['gasM3', 'electricityKwh']));

    final zeroGasOk = invalidFields(OpsAction.gasLog, {
      'digesterId': 'dig-1',
      'date': '2026-12-28',
      'gasM3': '0',
    });
    expect(zeroGasOk, isEmpty);

    final zeroKwhOk = invalidFields(OpsAction.gasLog, {
      'digesterId': 'dig-1',
      'date': '2026-12-28',
      'electricityKwh': '0',
    });
    expect(zeroKwhOk, isEmpty);
  });

  test('manure and digesterFeed reject zero or negative quantities', () {
    expect(
      invalidFields(OpsAction.manure, {
        'penId': 'pen-1',
        'date': '2026-12-28',
        'form': 'solid',
        'quantity': '0',
        'basis': 'measured',
      }),
      contains('quantity'),
    );
    expect(
      invalidFields(OpsAction.digesterFeed, {
        'digesterId': 'dig-1',
        'lotId': 'lot-1',
        'quantity': '-5',
        'date': '2026-12-28',
      }),
      contains('quantity'),
    );
  });
}
