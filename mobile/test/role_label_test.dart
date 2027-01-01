import 'dart:ui';

import 'package:bumi_mobile/features/farm_context/role_label.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('every farm role has its own name in both languages', () {
    final en = lookupAppLocalizations(const Locale('en'));
    final id = lookupAppLocalizations(const Locale('id'));

    expect(roleLabel(en, 'owner'), 'Owner');
    expect(roleLabel(en, 'manager'), 'Manager');
    expect(roleLabel(en, 'supervisor'), 'Supervisor');
    expect(roleLabel(en, 'field_operator'), 'Field Operator');
    expect(roleLabel(en, 'vet'), 'Veterinarian');
    expect(roleLabel(en, 'agronomist'), 'Agronomist');
    expect(roleLabel(id, 'vet'), 'Dokter Hewan');
    expect(roleLabel(id, 'agronomist'), 'Agronomis');
    expect(roleLabel(id, 'field_operator'), 'Operator Lapangan');
  });
}
