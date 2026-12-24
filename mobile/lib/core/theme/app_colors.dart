import 'dart:ui';

/// The only place in the app that holds colour values. Matches the web institutional AgTech palette.
abstract final class AppColors {
  static const transparent = Color(0x00000000);
  static const page = Color(0xFFF7F7F2);
  static const card = Color(0xFFFFFFFF);
  static const subtle = Color(0xFFF3F4EE);
  static const border = Color(0xFFE5E7EB);
  static const borderStrong = Color(0xFFD1D5DB);
  static const text = Color(0xFF111827);
  static const secondary = Color(0xFF4B5563);
  static const muted = Color(0xFF6B7280);
  static const brand = Color(0xFF1B3B2B);
  static const brandDark = Color(0xFF142D20);
  static const sage = Color(0xFF4E6E58);
  static const brandSoft = Color(0xFFEDF3EF);
  static const side = Color(0xFF1B3B2B);
  static const onSide = Color(0xFFDBE7DE);
  static const water = Color(0xFF0284C7);
  static const infoDark = Color(0xFF0369A1);
  static const infoTint = Color(0xFFE0F2FE);
  static const ok = Color(0xFF16A34A);
  static const okDark = Color(0xFF15803D);
  static const okTint = Color(0xFFDCFCE7);
  static const warning = Color(0xFFD97706);
  static const warningDark = Color(0xFFB45309);
  static const warningTint = Color(0xFFFEF3C7);
  static const critical = Color(0xFFDC2626);
  static const criticalDark = Color(0xFFB91C1C);
  static const criticalTint = Color(0xFFFEE2E2);
  static const track = Color(0xFFF3F4EE);
  static const sun = Color(0xFFF3D58B);
  static const mapBackground = Color(0xFFEEF3EA);
  static const mapZoneFill = Color(0xFF16A34A);
  static const mapBlockStroke = Color(0xFFD97706);
  static const mapFarmStroke = Color(0xFF4E6E58);

  /// `#RRGGBB`, for map styles.
  static String hex(Color c) =>
      '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase()}';
}
