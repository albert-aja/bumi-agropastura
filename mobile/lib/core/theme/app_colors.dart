import 'package:material_ui/material_ui.dart';

/// The only place in the app that holds colour values. Matches the web palette,
/// light and dark. Widgets read it with `context.colors`.
@immutable
class AppColors extends ThemeExtension<AppColors> {
  const AppColors._({
    required this.page,
    required this.card,
    required this.subtle,
    required this.border,
    required this.borderStrong,
    required this.text,
    required this.secondary,
    required this.muted,
    required this.brand,
    required this.brandDark,
    required this.sage,
    required this.brandSoft,
    required this.side,
    required this.onSide,
    required this.water,
    required this.infoDark,
    required this.infoTint,
    required this.ok,
    required this.okDark,
    required this.okTint,
    required this.warning,
    required this.warningDark,
    required this.warningTint,
    required this.critical,
    required this.criticalDark,
    required this.criticalTint,
    required this.track,
    required this.sun,
    required this.mapBackground,
    required this.mapZoneFill,
    required this.mapBlockStroke,
    required this.mapFarmStroke,
    required this.onBrand,
    required this.onDark,
  });

  final Color page;
  final Color card;
  final Color subtle;
  final Color border;
  final Color borderStrong;
  final Color text;
  final Color secondary;
  final Color muted;
  final Color brand;
  final Color brandDark;
  final Color sage;
  final Color brandSoft;
  final Color side;
  final Color onSide;
  final Color water;
  final Color infoDark;
  final Color infoTint;
  final Color ok;
  final Color okDark;
  final Color okTint;
  final Color warning;
  final Color warningDark;
  final Color warningTint;
  final Color critical;
  final Color criticalDark;
  final Color criticalTint;
  final Color track;
  final Color sun;
  final Color mapBackground;
  final Color mapZoneFill;
  final Color mapBlockStroke;
  final Color mapFarmStroke;
  final Color onBrand;
  /// Behind a full-screen photo, in both themes.
  static const photoBackdrop = Color(0xFF000000);

  final Color onDark;

  static const transparent = Color(0x00000000);

  static const light = AppColors._(
    page: Color(0xFFF7F7F2),
    card: Color(0xFFFFFFFF),
    subtle: Color(0xFFF3F4EE),
    border: Color(0xFFE5E7EB),
    borderStrong: Color(0xFF737B87),
    text: Color(0xFF111827),
    secondary: Color(0xFF4B5563),
    muted: Color(0xFF5F6673),
    brand: Color(0xFF1B3B2B),
    brandDark: Color(0xFF142D20),
    sage: Color(0xFF4E6E58),
    brandSoft: Color(0xFFEDF3EF),
    side: Color(0xFF1B3B2B),
    onSide: Color(0xFFDBE7DE),
    water: Color(0xFF0284C7),
    infoDark: Color(0xFF0369A1),
    infoTint: Color(0xFFE0F2FE),
    ok: Color(0xFF15923F),
    okDark: Color(0xFF15803D),
    okTint: Color(0xFFDCFCE7),
    warning: Color(0xFFC26A05),
    warningDark: Color(0xFFB45309),
    warningTint: Color(0xFFFEF3C7),
    critical: Color(0xFFDC2626),
    criticalDark: Color(0xFFB91C1C),
    criticalTint: Color(0xFFFEE2E2),
    track: Color(0xFFF3F4EE),
    sun: Color(0xFFF3D58B),
    mapBackground: Color(0xFFEEF3EA),
    mapZoneFill: Color(0xFF16A34A),
    mapBlockStroke: Color(0xFFD97706),
    mapFarmStroke: Color(0xFF4E6E58),
    onBrand: Color(0xFFFFFFFF),
    onDark: Color(0xFFFFFFFF),
  );

  static const dark = AppColors._(
    page: Color(0xFF0E1411),
    card: Color(0xFF161E19),
    subtle: Color(0xFF1E2822),
    border: Color(0xFF2B3730),
    borderStrong: Color(0xFF6B7B72),
    text: Color(0xFFE8EFE9),
    secondary: Color(0xFFBCC8C0),
    muted: Color(0xFF9AA8A0),
    brand: Color(0xFF8ECFA5),
    brandDark: Color(0xFF6FB588),
    sage: Color(0xFF5F8A6E),
    brandSoft: Color(0xFF21372A),
    side: Color(0xFF0A100D),
    onSide: Color(0xFFC4D3C9),
    water: Color(0xFF38BDF8),
    infoDark: Color(0xFF7DD3FC),
    infoTint: Color(0xFF0C3247),
    ok: Color(0xFF22C55E),
    okDark: Color(0xFF6EE79A),
    okTint: Color(0xFF123524),
    warning: Color(0xFFF59E0B),
    warningDark: Color(0xFFFBBF59),
    warningTint: Color(0xFF3B2A0C),
    critical: Color(0xFFF87171),
    criticalDark: Color(0xFFFCA5A5),
    criticalTint: Color(0xFF43191B),
    track: Color(0xFF1E2822),
    sun: Color(0xFFC9A94F),
    mapBackground: Color(0xFF121A15),
    mapZoneFill: Color(0xFF16A34A),
    mapBlockStroke: Color(0xFFD97706),
    mapFarmStroke: Color(0xFF4E6E58),
    onBrand: Color(0xFF08120C),
    onDark: Color(0xFFFFFFFF),
  );

  /// High-contrast outdoor sunlight palette for one-hand glove mode.
  static const highContrast = AppColors._(
    page: Color(0xFFFFFFFF),
    card: Color(0xFFFFFFFF),
    subtle: Color(0xFFF0F0E8),
    border: Color(0xFF1F2937),
    borderStrong: Color(0xFF000000),
    text: Color(0xFF000000),
    secondary: Color(0xFF111827),
    muted: Color(0xFF1F2937),
    brand: Color(0xFF0B2E1A),
    brandDark: Color(0xFF061C0F),
    sage: Color(0xFF1E4D32),
    brandSoft: Color(0xFFD5E8DC),
    side: Color(0xFF0B2E1A),
    onSide: Color(0xFFFFFFFF),
    water: Color(0xFF004E89),
    infoDark: Color(0xFF00335C),
    infoTint: Color(0xFFCDE7FA),
    ok: Color(0xFF0E6B2E),
    okDark: Color(0xFF0A4E21),
    okTint: Color(0xFFC8F5D8),
    warning: Color(0xFF92400E),
    warningDark: Color(0xFF6B2F08),
    warningTint: Color(0xFFFDE68A),
    critical: Color(0xFF991B1B),
    criticalDark: Color(0xFF7F1D1D),
    criticalTint: Color(0xFFFECACA),
    track: Color(0xFFE5E7EB),
    sun: Color(0xFFF59E0B),
    mapBackground: Color(0xFFFFFFFF),
    mapZoneFill: Color(0xFF0E6B2E),
    mapBlockStroke: Color(0xFF92400E),
    mapFarmStroke: Color(0xFF000000),
    onBrand: Color(0xFFFFFFFF),
    onDark: Color(0xFFFFFFFF),
  );

  /// `#RRGGBB`, for map styles.
  static String hex(Color c) =>
      '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase()}';

  @override
  AppColors copyWith() => this;

  @override
  AppColors lerp(AppColors? other, double t) =>
      other == null || t < 0.5 ? this : other;
}

extension AppColorsContext on BuildContext {
  AppColors get colors =>
      Theme.of(this).extension<AppColors>() ?? AppColors.light;
}
