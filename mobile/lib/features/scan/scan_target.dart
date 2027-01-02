/// Content of a Bumi QR label or NFC tag: `bumi://v1/{type}/{id}`.
class ScanTarget {
  const ScanTarget(this.type, this.id);

  /// work_order | equipment | group | pen | zone | manure_lot | block | animal | herd | water_unit | device
  final String type;
  final String id;

  static final _uuid = RegExp(
    r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
    caseSensitive: false,
  );

  /// Whether this scan target opens the Device Commissioning sheet (`bumi://v1/device/{id}`).
  bool get isDevice => type == 'device';

  /// Whether this scan target supports opening the read-only Asset Passport screen.
  bool get supportsPassport => const {
        'block',
        'zone',
        'animal',
        'herd',
        'group',
        'water_unit',
      }.contains(type);

  /// Maps legacy `group` QR codes to the passport `herd` asset type.
  String get passportType => type == 'group' ? 'herd' : type;

  /// Anything else (a web link, another app's code) is rejected, never opened.
  static ScanTarget? parse(String? raw) {
    final uri = Uri.tryParse(raw?.trim() ?? '');
    if (uri == null || uri.scheme != 'bumi' || uri.host != 'v1') return null;
    final parts = uri.pathSegments;
    if (parts.length != 2 ||
        !const {
          'work_order',
          'equipment',
          'group',
          'pen',
          'zone',
          'manure_lot',
          'block',
          'animal',
          'herd',
          'water_unit',
          'device',
        }.contains(parts[0]) ||
        !_uuid.hasMatch(parts[1])) {
      return null;
    }
    return ScanTarget(parts[0], parts[1].toLowerCase());
  }
}
