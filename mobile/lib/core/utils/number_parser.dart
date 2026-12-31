/// Result of parsing user-typed numeric text while enforcing Zero-vs-Missing integrity.
/// - Empty/whitespace -> [ParsedNumber.empty] (null value, never coerced to 0).
/// - Valid finite number (accepting `.` or `,` decimal separator) -> [ParsedNumber.valid].
/// - Malformed text (e.g. "abc", "1.2.3", "NaN") -> [ParsedNumber.invalid] so the form blocks submit.
class ParsedNumber {
  const ParsedNumber._({required this.value, required this.isInvalid});

  const ParsedNumber.empty() : this._(value: null, isInvalid: false);
  const ParsedNumber.valid(double v) : this._(value: v, isInvalid: false);
  const ParsedNumber.invalid() : this._(value: null, isInvalid: true);

  final double? value;
  final bool isInvalid;

  bool get isEmpty => !isInvalid && value == null;
  bool get isValid => !isInvalid && value != null;
}

/// Parses an optional decimal number accepting both `.` and `,` as decimal separator.
/// Handles thousands-style combinations conservatively:
/// - `"12,5"` -> `12.5`
/// - `"12.5"` -> `12.5`
/// - `""` / `"   "` -> empty (`value == null, isInvalid == false`)
/// - `"abc"` / `"12,3,4"` / `"Infinity"` -> invalid (`isInvalid == true`)
ParsedNumber parseDecimalInput(String? raw) {
  final trimmed = (raw ?? '').trim();
  if (trimmed.isEmpty) return const ParsedNumber.empty();
  final normalized = trimmed.replaceAll(',', '.');
  final parsed = double.tryParse(normalized);
  if (parsed == null || !parsed.isFinite) {
    return const ParsedNumber.invalid();
  }
  return ParsedNumber.valid(parsed);
}

/// Convenience helper for integer-only fields.
/// Returns `(value, isInvalid)` so callers can distinguish blank from bad input.
({int? value, bool isInvalid}) parseIntInput(String? raw) {
  final trimmed = (raw ?? '').trim();
  if (trimmed.isEmpty) return (value: null, isInvalid: false);
  final parsed = int.tryParse(trimmed);
  if (parsed == null) return (value: null, isInvalid: true);
  return (value: parsed, isInvalid: false);
}
