import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/map/farm_geo.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/scan/scan_screen.dart';
import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:bumi_mobile/features/work/conflict_compare.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';

const _id = '00000000-0000-0000-0012-000000000101';

void main() {
  test('only well-formed Bumi labels are accepted', () {
    expect(ScanTarget.parse('bumi://v1/group/$_id')?.type, 'group');
    for (final bad in [
      null,
      'https://example.com/v1/group/$_id',
      'bumi://v2/group/$_id',
      'bumi://v1/user/$_id',
      'bumi://v1/group/../../x',
      'bumi://v1/group/$_id/extra',
    ]) {
      expect(ScanTarget.parse(bad), isNull, reason: '$bad');
    }
  });

  test('a label only offers actions for cached records within the user scope', () {
    const work = FieldWorkState(equipment: [
      {'id': _id, 'code': 'WH', 'name': 'Store', 'category': 'facility'},
    ]);
    const target = ScanTarget('equipment', _id);

    final found = actionsFor(target, work, (_) => true)!;
    expect(found.routes.map((r) => r.$1), [OpsAction.maintenance, OpsAction.equipmentFault]);
    expect(found.routes.first.$2, '/ops/maintenance?equipmentId=$_id');
    expect(actionsFor(target, work, (_) => false), isNull);
    expect(actionsFor(const ScanTarget('group', _id), work, (_) => true), isNull);
  });

  test('map bounds cover points and nested polygons', () {
    final bounds = geoBounds({
      'features': [
        {'geometry': {'type': 'Point', 'coordinates': [107.0, -6.5]}},
        {
          'geometry': {
            'type': 'Polygon',
            'coordinates': [
              [[107.2, -6.4], [107.1, -6.7], [107.2, -6.4]],
            ],
          },
        },
      ],
    })!;
    expect((bounds.south, bounds.west, bounds.north, bounds.east), (-6.7, 107.0, -6.4, 107.2));
    expect(geoBounds({'features': []}), isNull);
  });

  test('conflict view shows sent values and the herd as the server has it', () async {
    final l10n = await AppLocalizations.delegate.load(const Locale('en'));
    final at = DateTime.utc(2026, 4, 1);
    final record = SyncRecord(
      localId: 'r',
      tenantId: 'o',
      farmId: 'f',
      recordType: 'livestock_event',
      payload: {
        'group': _id,
        'body': {'id': 'r', 'type': 'output', 'product': 'milk', 'quantity': 12},
      },
      createdAt: at,
      updatedAt: at,
      syncStatus: 'conflict',
      idempotencyKey: 'r',
    );
    const work = FieldWorkState(groups: [
      {'id': _id, 'name': 'Herd A', 'headCount': 9, 'quarantined': true},
    ]);

    expect(sentRows(l10n, record, work).map((r) => r.$2), ['Milk / Egg / Live Output', 'Milk', '12']);
    expect(serverRows(l10n, record, work).map((r) => r.$2), ['Herd A', '9', 'Quarantine']);
  });
}
