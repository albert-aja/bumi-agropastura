import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  const id = '11111111-2222-3333-4444-555555555555';

  group('ScanTarget passport support', () {
    test('parses all passport-supported bumi://v1 asset types', () {
      for (final type in const ['block', 'zone', 'animal', 'herd', 'water_unit', 'group']) {
        final target = ScanTarget.parse('bumi://v1/$type/$id');
        expect(target, isNotNull, reason: 'should parse $type');
        expect(target!.supportsPassport, isTrue);
        expect(
          target.passportType,
          type == 'group' ? 'herd' : type,
        );
      }
    });

    test('rejects non-bumi or invalid UUID payloads', () {
      expect(ScanTarget.parse('https://example.com/zone/$id'), isNull);
      expect(ScanTarget.parse('bumi://v1/zone/not-a-uuid'), isNull);
      expect(ScanTarget.parse('bumi://v1/unknown/$id'), isNull);
    });

    test('marks work_order and equipment as non-passport targets', () {
      expect(ScanTarget.parse('bumi://v1/work_order/$id')!.supportsPassport, isFalse);
      expect(ScanTarget.parse('bumi://v1/equipment/$id')!.supportsPassport, isFalse);
    });
  });
}

