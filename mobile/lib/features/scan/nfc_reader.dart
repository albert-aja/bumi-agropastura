import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nfc_manager/nfc_manager.dart';
import 'package:nfc_manager_ndef/nfc_manager_ndef.dart';

import 'scan_target.dart';

/// NFC Forum URI Record Type Definition prefix table (RTD_URI).
const List<String> _uriPrefixes = [
  '',
  'http://www.',
  'https://www.',
  'http://',
  'https://',
  'tel:',
  'mailto:',
  'ftp://anonymous:anonymous@',
  'ftp://ftp.',
  'ftps://',
  'sftp://',
  'smb://',
  'nfs://',
  'ftp://',
  'dav://',
  'news:',
  'telnet://',
  'imap:',
  'rtsp://',
  'urn:',
  'pop:',
  'sip:',
  'sips:',
  'tftp:',
  'btspp://',
  'btl2cap://',
  'btgoep://',
  'tcpobex://',
  'irdaobex://',
  'file://',
  'urn:epc:id:',
  'urn:epc:tag:',
  'urn:epc:pat:',
  'urn:epc:raw:',
  'urn:epc:',
  'urn:nfc:',
];

typedef RawNdefRecord = ({int tnf, List<int> type, List<int> payload});

/// Decodes a single NDEF record into text/URI, or null if unsupported or malformed.
///
/// Supports:
/// - TNF Well-Known (1) + RTD_URI (`U` / `0x55`)
/// - TNF Well-Known (1) + RTD_TEXT (`T` / `0x54`)
/// - TNF Absolute URI (3)
String? decodeNdefRecord({
  required int tnf,
  required List<int> type,
  required List<int> payload,
}) {
  if (payload.isEmpty) return null;
  try {
    // TNF 1 = Well-Known
    if (tnf == 1 && type.length == 1) {
      if (type[0] == 0x55) {
        final code = payload[0];
        final prefix = code < _uriPrefixes.length ? _uriPrefixes[code] : '';
        final rest = utf8.decode(payload.sublist(1), allowMalformed: false);
        final value = '$prefix$rest'.trim();
        return value.isEmpty ? null : value;
      }
      if (type[0] == 0x54) {
        final status = payload[0];
        final langLen = status & 0x3F;
        if (payload.length <= 1 + langLen) return null;
        final isUtf16 = (status & 0x80) != 0;
        if (isUtf16) return null;
        final value = utf8
            .decode(payload.sublist(1 + langLen), allowMalformed: false)
            .trim();
        return value.isEmpty ? null : value;
      }
      return null;
    }
    // TNF 3 = Absolute URI
    if (tnf == 3) {
      final value = utf8.decode(payload, allowMalformed: false).trim();
      return value.isEmpty ? null : value;
    }
  } on FormatException {
    return null;
  }
  return null;
}

/// Returns the first decodable NDEF record, preferring one that parses as a [ScanTarget].
String? decodeNdefRecords(Iterable<RawNdefRecord> records) {
  String? fallback;
  for (final r in records) {
    final decoded = decodeNdefRecord(
      tnf: r.tnf,
      type: r.type,
      payload: r.payload,
    );
    if (decoded == null) continue;
    if (ScanTarget.parse(decoded) != null) return decoded;
    fallback ??= decoded;
  }
  return fallback;
}

/// Abstraction over hardware NFC reading so widget tests can emit tags without a device.
abstract class NfcReader {
  Future<bool> isAvailable();
  Future<void> start(void Function(String raw) onTag);
  Future<void> stop();
}

class DeviceNfcReader implements NfcReader {
  bool _running = false;

  @override
  Future<bool> isAvailable() async {
    try {
      return await NfcManager.instance.checkAvailability() ==
          NfcAvailability.enabled;
    } catch (_) {
      return false;
    }
  }

  @override
  Future<void> start(void Function(String raw) onTag) async {
    if (_running) return;
    _running = true;
    try {
      await NfcManager.instance.startSession(
        pollingOptions: {NfcPollingOption.iso14443, NfcPollingOption.iso15693},
        invalidateAfterFirstReadIos: false,
        onDiscovered: (tag) async {
          try {
            final ndef = Ndef.from(tag);
            if (ndef == null) return;
            final message = ndef.cachedMessage ?? await ndef.read();
            if (message == null || message.records.isEmpty) return;
            final decoded = decodeNdefRecords(
              message.records.map(
                (r) => (
                  tnf: r.typeNameFormat.index,
                  type: r.type,
                  payload: r.payload,
                ),
              ),
            );
            if (decoded != null) onTag(decoded);
          } catch (_) {
            // Unreadable or non-NDEF tags should not crash the scan screen.
          }
        },
      );
    } catch (_) {
      _running = false;
    }
  }

  @override
  Future<void> stop() async {
    if (!_running) return;
    _running = false;
    try {
      await NfcManager.instance.stopSession();
    } catch (_) {
      // Safe to ignore if the OS already closed the NFC session.
    }
  }
}

final nfcReaderProvider = Provider<NfcReader>((ref) => DeviceNfcReader());
