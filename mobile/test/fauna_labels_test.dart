import 'package:bumi_mobile/features/alerts/alert_labels.dart';
import 'package:bumi_mobile/l10n/app_localizations_en.dart';
import 'package:bumi_mobile/l10n/app_localizations_id.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('fauna alert codes read as words in both languages', () {
    for (final code in [
      'FAUNA_HEAT_MILD',
      'FAUNA_HEAT_CRITICAL',
      'OVERCROWDING_WARN',
      'BATCH_SPLIT_DUE',
    ]) {
      for (final l10n in [AppLocalizationsEn(), AppLocalizationsId()]) {
        expect(alertCodeLabel(l10n, code), isNot(code), reason: code);
      }
    }
  });
}
