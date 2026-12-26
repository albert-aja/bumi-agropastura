import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('palmHarvest accepts observed 0 and omits blank optional fields', () {
    final values = <String, Object?>{
      'blockId': 'b-1',
      'date': '2026-04-10',
      'bunchCount': '0',
      'totalWeightKg': const TriStateReadingValue.missing(),
      'uncollectedBunches': '0',
      'looseFruitLossKg': const TriStateReadingValue.missing(),
      'harvesterName': '  ',
    };

    expect(invalidFields(OpsAction.palmHarvest, values), isEmpty);

    final req = buildRequest(
      OpsAction.palmHarvest,
      values,
      id: 'p-1',
      now: DateTime.utc(2026, 4, 10, 8),
    );

    expect(req.recordType, 'palm_harvest');
    expect(req.group, 'b-1');
    expect(req.path, '/palm-harvest/entries');
    expect(policyForRecordType(req.recordType), ConflictPolicy.appendOnly);
    expect(req.body['bunchCount'], 0);
    expect(req.body['uncollectedBunches'], 0);
    expect(req.body.containsKey('totalWeightKg'), isFalse);
    expect(req.body.containsKey('unharvestedBunches'), isFalse);
    expect(req.body.containsKey('looseFruitLossKg'), isFalse);
    expect(req.body.containsKey('harvesterName'), isFalse);
  });

  test('palmHarvest sends measured weight, losses, and rejects blank bunches', () {
    expect(
      invalidFields(OpsAction.palmHarvest, {
        'blockId': 'b-1',
        'date': '2026-04-10',
        'bunchCount': '',
      }),
      ['bunchCount'],
    );

    final req = buildRequest(
      OpsAction.palmHarvest,
      {
        'blockId': 'b-1',
        'date': '2026-04-10',
        'bunchCount': '40',
        'totalWeightKg': const TriStateReadingValue.recorded(760.5),
        'unharvestedBunches': '2',
        'uncollectedBunches': '1',
        'looseFruitLossKg': const TriStateReadingValue.recorded(4.25),
        'harvesterName': 'Budi',
      },
      id: 'p-2',
      now: DateTime.utc(2026, 4, 10, 9),
    );

    expect(req.body['bunchCount'], 40);
    expect(req.body['totalWeightKg'], 760.5);
    expect(req.body['unharvestedBunches'], 2);
    expect(req.body['uncollectedBunches'], 1);
    expect(req.body['looseFruitLossKg'], 4.25);
    expect(req.body['harvesterName'], 'Budi');
    expect(req.body['harvestDate'], '2026-04-10');
  });

  test('palmHarvest sends zoneId when given and flags multi-zone blocks missing a zone', () {
    final blocks = <Map<String, Object?>>[
      {
        'id': 'b-1',
        'zones': [
          {'id': 'z-1', 'code': 'Z1', 'name': 'One'},
        ],
      },
      {
        'id': 'b-2',
        'zones': [
          {'id': 'z-2', 'code': 'Z2', 'name': 'Two'},
          {'id': 'z-3', 'code': 'Z3', 'name': 'Three'},
        ],
      },
    ];

    expect(palmZoneMissing(blocks, {'blockId': 'b-1'}), isFalse);
    expect(palmZoneMissing(blocks, {'blockId': 'b-2'}), isTrue);
    expect(palmZoneMissing(blocks, {'blockId': 'b-2', 'zoneId': 'z-3'}), isFalse);

    final req = buildRequest(
      OpsAction.palmHarvest,
      {
        'blockId': 'b-2',
        'zoneId': 'z-3',
        'date': '2026-04-10',
        'bunchCount': '25',
      },
      id: 'p-3',
      now: DateTime.utc(2026, 4, 10, 9),
    );
    expect(req.body['zoneId'], 'z-3');
  });
}
