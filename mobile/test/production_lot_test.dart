import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/l10n/app_localizations_en.dart';
import 'package:bumi_mobile/l10n/app_localizations_id.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('deterministicLotCode matches backend format for harvests', () {
    final palm = deterministicLotCode(OpsAction.palmHarvest, {
      'id': 'aabbccdd-1111-2222-3333-444455556666',
      'harvestDate': '2026-12-20',
    });
    expect(palm, 'PALM-20261220-AABBCCDD');

    final harv = deterministicLotCode(OpsAction.harvest, {
      'id': '00112233-4444-5555-6666-777788889999',
      'observedAt': '2026-12-21T08:30:00Z',
    });
    expect(harv, 'HARV-20261221-00112233');

    final scouting = deterministicLotCode(OpsAction.scouting, {
      'id': 'aabbccdd-1111-2222-3333-444455556666',
      'observedAt': '2026-12-21T08:30:00Z',
    });
    expect(scouting, isNull);
  });

  test('EN and ID lot confirmation strings format code', () {
    expect(AppLocalizationsEn().opsSavedWithLot('PALM-20261220-AABBCCDD'),
        'Saved (lot PALM-20261220-AABBCCDD). It will sync.');
    expect(AppLocalizationsId().opsSavedWithLot('PALM-20261220-AABBCCDD'),
        'Tersimpan (lot PALM-20261220-AABBCCDD). Akan disinkronkan.');
  });
}
