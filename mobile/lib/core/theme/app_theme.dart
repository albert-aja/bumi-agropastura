import 'package:material_ui/material_ui.dart';

import 'app_colors.dart';

abstract final class AppRadius {
  static const card = 16.0;
  static const input = 12.0;
  static const button = 12.0;
  static const sheet = 24.0;
  static const pill = 999.0;
}

abstract final class AppSpace {
  static const screen = 16.0;
  static const gap = 12.0;
  static const section = 20.0;
}

/// Unified outdoor-legible AgTech theme aligned with the web design system.
abstract final class BumiTheme {
  static const tabularFigures = [FontFeature.tabularFigures()];

  /// Editorial serif headline reserved strictly for Login / Splash hero copy.
  static TextStyle editorialHeadline(BuildContext context) => TextStyle(
    fontFamily: 'Fraunces',
    fontFamilyFallback: ['Georgia', 'Noto Serif', 'Times New Roman', 'serif'],
    fontSize: 30,
    fontWeight: FontWeight.w600,
    height: 1.15,
    letterSpacing: -0.4,
    color: context.colors.onDark,
  );

  static ThemeData light() => _build(AppColors.light, Brightness.light);

  static ThemeData dark() => _build(AppColors.dark, Brightness.dark);

  static ThemeData highContrast() {
    final base = _build(AppColors.highContrast, Brightness.light);
    final c = AppColors.highContrast;
    return base.copyWith(
      filledButtonTheme: FilledButtonThemeData(
        style: (base.filledButtonTheme.style ?? const ButtonStyle()).copyWith(
          minimumSize: const WidgetStatePropertyAll(Size(64, 56)),
          textStyle: const WidgetStatePropertyAll(
            TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
          ),
        ),
      ),
      outlinedButtonTheme: OutlinedButtonThemeData(
        style: (base.outlinedButtonTheme.style ?? const ButtonStyle()).copyWith(
          minimumSize: const WidgetStatePropertyAll(Size(64, 56)),
          side: WidgetStatePropertyAll(BorderSide(color: c.borderStrong, width: 2)),
          textStyle: const WidgetStatePropertyAll(
            TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
          ),
        ),
      ),
      cardTheme: base.cardTheme.copyWith(
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.card),
          side: BorderSide(color: c.borderStrong, width: 2),
        ),
      ),
    );
  }

  static ThemeData _build(AppColors c, Brightness brightness) {
    final scheme = ColorScheme(
      brightness: brightness,
      primary: c.brand,
      onPrimary: c.onBrand,
      primaryContainer: c.brandSoft,
      onPrimaryContainer: c.brand,
      secondary: c.sage,
      onSecondary: c.onBrand,
      secondaryContainer: c.brandSoft,
      onSecondaryContainer: c.brand,
      surface: c.card,
      onSurface: c.text,
      onSurfaceVariant: c.secondary,
      surfaceContainerHighest: c.subtle,
      outline: c.borderStrong,
      outlineVariant: c.border,
      error: c.critical,
      onError: c.onBrand,
      errorContainer: c.criticalTint,
      onErrorContainer: c.criticalDark,
    );

    final base = ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      extensions: [c],
      fontFamily: 'PlusJakartaSans',
    );

    TextStyle? tabular(TextStyle? s, {FontWeight? weight, Color? color}) =>
        s?.copyWith(
          fontWeight: weight,
          color: color,
          fontFeatures: tabularFigures,
        );

    final baseText = base.textTheme.apply(
      bodyColor: c.text,
      displayColor: c.text,
    );

    final text = baseText.copyWith(
      displayLarge: tabular(baseText.displayLarge),
      displayMedium: tabular(baseText.displayMedium),
      displaySmall: tabular(baseText.displaySmall),
      headlineLarge: tabular(baseText.headlineLarge, weight: FontWeight.w700),
      headlineMedium: tabular(baseText.headlineMedium, weight: FontWeight.w700),
      headlineSmall: tabular(baseText.headlineSmall, weight: FontWeight.w700),
      titleLarge: tabular(baseText.titleLarge, weight: FontWeight.w700),
      titleMedium: tabular(baseText.titleMedium, weight: FontWeight.w700),
      titleSmall: tabular(baseText.titleSmall, weight: FontWeight.w600),
      bodyLarge: tabular(baseText.bodyLarge),
      bodyMedium: tabular(baseText.bodyMedium),
      bodySmall: tabular(
        baseText.bodySmall,
        color: c.secondary,
      )?.copyWith(fontSize: 12),
      labelLarge: tabular(baseText.labelLarge, weight: FontWeight.w600),
      labelMedium: tabular(
        baseText.labelMedium,
        weight: FontWeight.w600,
      )?.copyWith(fontSize: 12),
      labelSmall: tabular(
        baseText.labelSmall,
        color: c.muted,
      )?.copyWith(fontSize: 12),
    );

    const buttonSize = Size(64, 52);
    const buttonText = TextStyle(
      fontFamily: 'PlusJakartaSans',
      fontSize: 15,
      fontWeight: FontWeight.w600,
      fontFeatures: tabularFigures,
    );

    OutlineInputBorder field(Color color, [double width = 1]) =>
        OutlineInputBorder(
          borderRadius: BorderRadius.circular(AppRadius.input),
          borderSide: BorderSide(color: color, width: width),
        );

    return base.copyWith(
      textTheme: text,
      scaffoldBackgroundColor: c.page,
      actionIconTheme: ActionIconThemeData(
        backButtonIconBuilder: (_) => SizedBox(
          width: 40,
          height: 40,
          child: DecoratedBox(
            decoration: BoxDecoration(
              color: c.card,
              shape: BoxShape.circle,
              border: Border.fromBorderSide(BorderSide(color: c.border)),
            ),
            child: Icon(Icons.chevron_left, color: c.text),
          ),
        ),
      ),
      appBarTheme: AppBarTheme(
        backgroundColor: c.page,
        foregroundColor: c.text,
        surfaceTintColor: c.page,
        elevation: 0,
        scrolledUnderElevation: 0,
        titleTextStyle: text.titleMedium,
      ),
      cardTheme: CardThemeData(
        color: c.card,
        surfaceTintColor: c.card,
        elevation: 0,
        margin: const EdgeInsets.only(bottom: AppSpace.gap),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.card),
          side: BorderSide(color: c.border, width: 1),
        ),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: ButtonStyle(
          minimumSize: const WidgetStatePropertyAll(buttonSize),
          padding: const WidgetStatePropertyAll(
            EdgeInsets.symmetric(horizontal: 14, vertical: 10),
          ),
          shape: WidgetStatePropertyAll(
            RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(AppRadius.button),
            ),
          ),
          textStyle: const WidgetStatePropertyAll(buttonText),
          backgroundColor: WidgetStateProperty.resolveWith((states) {
            if (states.contains(WidgetState.disabled)) return c.border;
            if (states.contains(WidgetState.pressed)) return c.brandDark;
            return c.brand;
          }),
          foregroundColor: WidgetStateProperty.resolveWith((states) {
            if (states.contains(WidgetState.disabled)) return c.muted;
            return c.onBrand;
          }),
        ),
      ),
      outlinedButtonTheme: OutlinedButtonThemeData(
        style: OutlinedButton.styleFrom(
          minimumSize: buttonSize,
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(AppRadius.button),
          ),
          side: BorderSide(color: c.borderStrong),
          backgroundColor: c.card,
          foregroundColor: c.text,
          textStyle: buttonText,
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          minimumSize: const Size(48, 48),
          foregroundColor: c.brand,
          textStyle: buttonText,
        ),
      ),
      iconButtonTheme: IconButtonThemeData(
        style: IconButton.styleFrom(minimumSize: const Size(48, 48)),
      ),
      checkboxTheme: CheckboxThemeData(
        fillColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected) ? c.brand : null,
        ),
        side: BorderSide(color: c.borderStrong, width: 1.5),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
      ),
      inputDecorationTheme: InputDecorationThemeData(
        filled: true,
        fillColor: c.card,
        constraints: const BoxConstraints(minHeight: 52),
        contentPadding: const EdgeInsets.symmetric(
          horizontal: 14,
          vertical: 14,
        ),
        helperMaxLines: 3,
        errorMaxLines: 3,
        labelStyle: TextStyle(color: c.secondary),
        hintStyle: TextStyle(color: c.muted),
        errorStyle: TextStyle(color: c.criticalDark),
        border: field(c.borderStrong),
        enabledBorder: field(c.borderStrong),
        focusedBorder: field(c.brand, 2),
        errorBorder: field(c.critical),
        focusedErrorBorder: field(c.critical, 2),
      ),
      chipTheme: base.chipTheme.copyWith(
        shape: const StadiumBorder(),
        side: BorderSide(color: c.border),
        backgroundColor: c.card,
        selectedColor: c.brandSoft,
        checkmarkColor: c.brand,
        labelStyle: text.labelMedium?.copyWith(color: c.text),
      ),
      dialogTheme: DialogThemeData(
        backgroundColor: c.card,
        surfaceTintColor: c.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(20),
          side: BorderSide(color: c.border),
        ),
      ),
      bottomSheetTheme: BottomSheetThemeData(
        backgroundColor: c.page,
        surfaceTintColor: c.page,
        showDragHandle: true,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(
            top: Radius.circular(AppRadius.sheet),
          ),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        backgroundColor: c.brand,
        contentTextStyle: TextStyle(color: c.onBrand),
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.input),
        ),
      ),
      dividerTheme: DividerThemeData(color: c.border, thickness: 1, space: 1),
    );
  }
}

ThemeData buildAppTheme([Brightness brightness = Brightness.light]) =>
    brightness == Brightness.dark ? BumiTheme.dark() : BumiTheme.light();
