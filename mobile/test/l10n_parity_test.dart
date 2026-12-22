import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

void main() {
  test('app_en.arb and app_id.arb have 100% key parity and non-empty values', () {
    final en = jsonDecode(File('lib/l10n/app_en.arb').readAsStringSync())
        as Map<String, dynamic>;
    final id = jsonDecode(File('lib/l10n/app_id.arb').readAsStringSync())
        as Map<String, dynamic>;

    final enKeys = en.keys.where((k) => !k.startsWith('@')).toSet();
    final idKeys = id.keys.where((k) => !k.startsWith('@')).toSet();

    expect(idKeys.difference(enKeys), isEmpty, reason: 'extra keys in id');
    expect(enKeys.difference(idKeys), isEmpty, reason: 'missing keys in id');

    for (final k in enKeys) {
      expect((en[k] as String).trim(), isNotEmpty, reason: 'empty en: $k');
      expect((id[k] as String).trim(), isNotEmpty, reason: 'empty id: $k');
    }
  });
}
