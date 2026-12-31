/// Computes today's YYYY-MM-DD calendar day for a farm's IANA timezone.
/// Supports common Indonesian and standard UTC offsets without adding extra deps;
/// falls back safely to device local date when timezone is blank/unknown.
String farmTodayIso(String? timezone, {DateTime? now}) {
  final utc = (now ?? DateTime.now()).toUtc();
  final tz = timezone?.trim() ?? '';
  final offsetHours = _knownOffsetHours(tz);
  if (offsetHours == null) {
    final local = (now ?? DateTime.now()).toLocal();
    return _fmt(local);
  }
  return _fmt(utc.add(Duration(hours: offsetHours)));
}

int? _knownOffsetHours(String tz) => switch (tz) {
      'UTC' || 'Etc/UTC' || 'GMT' => 0,
      'Asia/Jakarta' || 'Asia/Pontianak' || 'Asia/Bangkok' || 'Asia/Ho_Chi_Minh' => 7,
      'Asia/Makassar' || 'Asia/Singapore' || 'Asia/Kuala_Lumpur' || 'Asia/Manila' || 'Asia/Hong_Kong' => 8,
      'Asia/Jayapura' || 'Asia/Tokyo' || 'Asia/Seoul' => 9,
      _ => null,
    };

String _fmt(DateTime d) =>
    '${d.year.toString().padLeft(4, '0')}-'
    '${d.month.toString().padLeft(2, '0')}-'
    '${d.day.toString().padLeft(2, '0')}';
