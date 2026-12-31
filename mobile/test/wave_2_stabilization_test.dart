import 'package:bumi_mobile/core/utils/farm_date.dart';
import 'package:bumi_mobile/core/utils/number_parser.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  group('D15 parseDecimalInput / parseIntInput', () {
    test('accepts dot and comma decimals cleanly', () {
      expect(parseDecimalInput('12,5').value, 12.5);
      expect(parseDecimalInput('12.5').value, 12.5);
      expect(parseDecimalInput('  0,25 ').value, 0.25);
      expect(parseDecimalInput('0').value, 0.0);
    });

    test('preserves blank as empty (null) — never coerced to 0', () {
      final empty = parseDecimalInput('');
      expect(empty.isEmpty, isTrue);
      expect(empty.isInvalid, isFalse);
      expect(empty.value, isNull);

      final blank = parseDecimalInput('   ');
      expect(blank.isEmpty, isTrue);
      expect(blank.value, isNull);
    });

    test('flags malformed text as invalid so form blocks submit', () {
      for (final bad in ['abc', '12.3.4', 'NaN', 'Infinity', '12kg']) {
        final res = parseDecimalInput(bad);
        expect(res.isInvalid, isTrue, reason: 'expected invalid for "$bad"');
        expect(res.value, isNull);
      }
      final badInt = parseIntInput('12,5');
      expect(badInt.isInvalid, isTrue);
      expect(badInt.value, isNull);
    });
  });

  group('D12 mobile farmTodayIso', () {
    test('uses farm IANA timezone day instead of UTC day', () {
      // 2026-12-30T23:30:00Z is already 2026-12-31 in Asia/Jakarta (+7), Asia/Makassar (+8), Asia/Jayapura (+9)
      final instant = DateTime.utc(2026, 12, 30, 23, 30);
      expect(farmTodayIso('UTC', now: instant), '2026-12-30');
      expect(farmTodayIso('Asia/Jakarta', now: instant), '2026-12-31');
      expect(farmTodayIso('Asia/Makassar', now: instant), '2026-12-31');
      expect(farmTodayIso('Asia/Jayapura', now: instant), '2026-12-31');
    });
  });
}
