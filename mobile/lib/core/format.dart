import 'package:intl/intl.dart';

/// 1234.5 is "1,234.5" in English and "1.234,5" in Indonesian.
String formatNumber(String locale, num value, {int digits = 2}) {
  final format = NumberFormat.decimalPattern(locale)
    ..maximumFractionDigits = digits;
  return format.format(value);
}

/// An ISO date or time as "Dec 25, 2026" / "25 Des 2026". Text that is not a
/// date is returned unchanged. The calendar day is kept as written.
String formatDay(String locale, String iso) {
  final day = DateTime.tryParse(iso.split('T').first);
  return day == null ? iso : DateFormat.yMMMd(locale).format(day);
}
