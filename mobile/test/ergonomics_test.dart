import 'package:bumi_mobile/core/theme/theme_mode_provider.dart';
import 'package:bumi_mobile/features/scan/nfc_reader.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  group('encodeNdefUriRecord', () {
    test('round-trips bumi://v1 URIs verbatim', () {
      const uri = 'bumi://v1/zone/00000000-0000-0000-0012-000000000401';
      final record = encodeNdefUriRecord(uri);
      expect(record.tnf, 1);
      expect(record.type, [0x55]);
      expect(record.payload.first, 0);
      final decoded = decodeNdefRecord(
        tnf: record.tnf,
        type: record.type,
        payload: record.payload,
      );
      expect(decoded, uri);
    });

    test('compresses https:// prefix and round-trips', () {
      const uri = 'https://bumi.example/zone/1';
      final record = encodeNdefUriRecord(uri);
      expect(record.payload.first, 4); // https:// prefix code
      final decoded = decodeNdefRecord(
        tnf: record.tnf,
        type: record.type,
        payload: record.payload,
      );
      expect(decoded, uri);
    });

    test('rejects empty URIs', () {
      expect(() => encodeNdefUriRecord('   '), throwsArgumentError);
    });
  });

  group('GloveModeController', () {
    test('persists enabled state across toggle calls', () async {
      String? stored;
      final ctrl = GloveModeController(
        () async => stored,
        (value) async => stored = value,
      );
      await Future<void>.delayed(Duration.zero);
      expect(ctrl.state, isFalse);

      await ctrl.set(true);
      expect(ctrl.state, isTrue);
      expect(stored, 'true');

      await ctrl.set(false);
      expect(ctrl.state, isFalse);
      expect(stored, 'false');
    });
  });
}
