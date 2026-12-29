/// Content of a Bumi QR label or NFC tag: `bumi://v1/{type}/{id}`.
class ScanTarget {
  const ScanTarget(this.type, this.id);

  /// work_order | equipment | group | pen | zone | manure_lot
  final String type;
  final String id;

  static final _uuid = RegExp(
    r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
    caseSensitive: false,
  );

  /// Anything else (a web link, another app's code) is rejected, never opened.
  static ScanTarget? parse(String? raw) {
    final uri = Uri.tryParse(raw?.trim() ?? '');
    if (uri == null || uri.scheme != 'bumi' || uri.host != 'v1') return null;
    final parts = uri.pathSegments;
    if (parts.length != 2 ||
        !const {'work_order', 'equipment', 'group', 'pen', 'zone', 'manure_lot'}
            .contains(parts[0]) ||
        !_uuid.hasMatch(parts[1])) {
      return null;
    }
    return ScanTarget(parts[0], parts[1].toLowerCase());
  }
}
