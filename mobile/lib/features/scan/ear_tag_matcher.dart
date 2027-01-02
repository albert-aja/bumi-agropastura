/// Normalizes and matches camera-scanned barcodes, RFID UIDs, or manually typed
/// ear-tag numbers against cached animal/group records on the active farm.
///
/// Always leaves `bumi://v1/{type}/{id}` QR/NFC parsing as the primary path.
String normalizeEarTag(String raw) =>
    raw.replaceAll(RegExp(r'[\s\-_:]+'), '').trim().toUpperCase();

class EarTagMatch {
  const EarTagMatch({
    required this.id,
    required this.tag,
    required this.label,
    required this.isGroup,
    required this.exact,
  });

  final String id;
  final String tag;
  final String label;
  final bool isGroup;
  final bool exact;
}

/// Searches cached animal groups/animals for a normalized tag or RFID UID match.
/// Exact matches sort ahead of trailing-digit partial matches (min 4 chars).
List<EarTagMatch> matchEarTags(
  String query,
  Iterable<Map<String, Object?>> groups, {
  Iterable<Map<String, Object?>> animals = const [],
}) {
  final needle = normalizeEarTag(query);
  if (needle.isEmpty) return const [];

  final exact = <EarTagMatch>[];
  final partial = <EarTagMatch>[];

  for (final group in groups) {
    final groupId = group['id'] as String?;
    final groupName = '${group['name'] ?? groupId ?? ''}';
    // the phone caches animals apart from their herds
    final members = [
      ...(group['animals'] as List? ?? const []),
      ...animals.where((a) => a['groupId'] == groupId),
    ];
    {
      for (final item in members) {
        if (item is! Map) continue;
        final animalId = item['id'] as String?;
        final tag = '${item['tag'] ?? item['earTag'] ?? item['rfidUid'] ?? ''}'.trim();
        if (animalId == null || tag.isEmpty) continue;
        final normTag = normalizeEarTag(tag);
        if (normTag == needle) {
          exact.add(EarTagMatch(
            id: animalId,
            tag: tag,
            label: '$tag · $groupName',
            isGroup: false,
            exact: true,
          ));
        } else if (needle.length >= 4 && normTag.endsWith(needle)) {
          partial.add(EarTagMatch(
            id: animalId,
            tag: tag,
            label: '$tag · $groupName',
            isGroup: false,
            exact: false,
          ));
        }
      }
    }
    final groupCode = '${group['code'] ?? ''}'.trim();
    if (groupId != null && groupCode.isNotEmpty) {
      final normCode = normalizeEarTag(groupCode);
      if (normCode == needle) {
        exact.add(EarTagMatch(
          id: groupId,
          tag: groupCode,
          label: '$groupCode · $groupName',
          isGroup: true,
          exact: true,
        ));
      }
    }
  }
  return [...exact, ...partial];
}
