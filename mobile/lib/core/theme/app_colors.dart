import 'dart:ui';

/// The only place in the app that holds colour values. Same hex codes as the web app.
abstract final class AppColors {
  static const page = Color(0xFFF6F7F4);
  static const card = Color(0xFFFFFFFF);
  static const border = Color(0xFFE6E9E2);
  static const text = Color(0xFF17231A);
  static const muted = Color(0xFF69766B);
  static const brand = Color(0xFF1F6B3A);
  static const side = Color(0xFF122A1C);
  static const water = Color(0xFF2477B3);
  static const ok = Color(0xFF2E8B4F);
  static const warning = Color(0xFFC77D0A);
  static const critical = Color(0xFFC0392B);
  static const okTint = Color(0xFFE8F4EC);
  static const warningTint = Color(0xFFFDF1DD);
  static const criticalTint = Color(0xFFFBE9E7);
  static const infoTint = Color(0xFFE6F0F7);
  static const track = Color(0xFFECEEE9);
  static const sun = Color(0xFFF3D58B);

  /// `#RRGGBB`, for map styles.
  static String hex(Color c) =>
      '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase()}';
}
