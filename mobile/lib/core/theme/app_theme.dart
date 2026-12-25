import 'package:flutter/material.dart';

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
  static TextStyle editorialHeadline(BuildContext context) => const TextStyle(
    fontFamily: 'Georgia',
    fontFamilyFallback: ['Noto Serif', 'Times New Roman', 'serif'],
    fontSize: 30,
    fontWeight: FontWeight.w600,
    height: 1.15,
    letterSpacing: -0.4,
    color: AppColors.card,
  );

  static ThemeData light() {
    const scheme = ColorScheme.light(
      primary: AppColors.brand,
      onPrimary: AppColors.card,
      primaryContainer: AppColors.brandSoft,
      onPrimaryContainer: AppColors.brand,
      secondary: AppColors.sage,
      onSecondary: AppColors.card,
      secondaryContainer: AppColors.brandSoft,
      onSecondaryContainer: AppColors.brand,
      surface: AppColors.card,
      onSurface: AppColors.text,
      onSurfaceVariant: AppColors.secondary,
      surfaceContainerHighest: AppColors.subtle,
      outline: AppColors.borderStrong,
      outlineVariant: AppColors.border,
      error: AppColors.critical,
      onError: AppColors.card,
      errorContainer: AppColors.criticalTint,
      onErrorContainer: AppColors.criticalDark,
    );

    final base = ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      fontFamily: 'Inter',
    );

    TextStyle? tabular(TextStyle? s, {FontWeight? weight, Color? color}) =>
        s?.copyWith(
          fontWeight: weight,
          color: color,
          fontFeatures: tabularFigures,
        );

    final baseText = base.textTheme.apply(
      bodyColor: AppColors.text,
      displayColor: AppColors.text,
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
      bodySmall: tabular(baseText.bodySmall, color: AppColors.secondary),
      labelLarge: tabular(baseText.labelLarge, weight: FontWeight.w600),
      labelMedium: tabular(baseText.labelMedium, weight: FontWeight.w600),
      labelSmall: tabular(baseText.labelSmall, color: AppColors.muted),
    );

    const buttonSize = Size(64, 52);
    const buttonText = TextStyle(
      fontFamily: 'Inter',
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
      scaffoldBackgroundColor: AppColors.page,
      actionIconTheme: ActionIconThemeData(
        backButtonIconBuilder: (_) => const SizedBox(
          width: 40,
          height: 40,
          child: DecoratedBox(
            decoration: BoxDecoration(
              color: AppColors.card,
              shape: BoxShape.circle,
              border: Border.fromBorderSide(
                BorderSide(color: AppColors.border),
              ),
            ),
            child: Icon(Icons.chevron_left, color: AppColors.text),
          ),
        ),
      ),
      appBarTheme: AppBarTheme(
        backgroundColor: AppColors.page,
        foregroundColor: AppColors.text,
        surfaceTintColor: AppColors.page,
        elevation: 0,
        scrolledUnderElevation: 0,
        titleTextStyle: text.titleMedium,
      ),
      cardTheme: CardThemeData(
        color: AppColors.card,
        surfaceTintColor: AppColors.card,
        elevation: 0,
        margin: const EdgeInsets.only(bottom: AppSpace.gap),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.card),
          side: const BorderSide(color: AppColors.border, width: 1),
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
            if (states.contains(WidgetState.disabled)) return AppColors.border;
            if (states.contains(WidgetState.pressed)) return AppColors.brandDark;
            return AppColors.brand;
          }),
          foregroundColor: WidgetStateProperty.resolveWith((states) {
            if (states.contains(WidgetState.disabled)) return AppColors.muted;
            return AppColors.card;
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
          side: const BorderSide(color: AppColors.borderStrong),
          backgroundColor: AppColors.card,
          foregroundColor: AppColors.text,
          textStyle: buttonText,
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          minimumSize: const Size(48, 48),
          foregroundColor: AppColors.brand,
          textStyle: buttonText,
        ),
      ),
      iconButtonTheme: IconButtonThemeData(
        style: IconButton.styleFrom(minimumSize: const Size(48, 48)),
      ),
      checkboxTheme: CheckboxThemeData(
        fillColor: WidgetStateProperty.resolveWith(
          (states) =>
              states.contains(WidgetState.selected) ? AppColors.brand : null,
        ),
        side: const BorderSide(color: AppColors.borderStrong, width: 1.5),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
      ),
      inputDecorationTheme: InputDecorationThemeData(
        filled: true,
        fillColor: AppColors.card,
        constraints: const BoxConstraints(minHeight: 52),
        contentPadding: const EdgeInsets.symmetric(
          horizontal: 14,
          vertical: 14,
        ),
        helperMaxLines: 3,
        errorMaxLines: 3,
        labelStyle: const TextStyle(color: AppColors.secondary),
        hintStyle: const TextStyle(color: AppColors.muted),
        border: field(AppColors.borderStrong),
        enabledBorder: field(AppColors.borderStrong),
        focusedBorder: field(AppColors.brand, 2),
        errorBorder: field(AppColors.critical),
        focusedErrorBorder: field(AppColors.critical, 2),
      ),
      chipTheme: base.chipTheme.copyWith(
        shape: const StadiumBorder(),
        side: const BorderSide(color: AppColors.border),
        backgroundColor: AppColors.card,
        selectedColor: AppColors.brandSoft,
        checkmarkColor: AppColors.brand,
        labelStyle: text.labelMedium?.copyWith(color: AppColors.text),
      ),
      dialogTheme: DialogThemeData(
        backgroundColor: AppColors.card,
        surfaceTintColor: AppColors.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(20),
          side: const BorderSide(color: AppColors.border),
        ),
      ),
      bottomSheetTheme: const BottomSheetThemeData(
        backgroundColor: AppColors.page,
        surfaceTintColor: AppColors.page,
        showDragHandle: true,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(
            top: Radius.circular(AppRadius.sheet),
          ),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        backgroundColor: AppColors.brand,
        contentTextStyle: const TextStyle(color: AppColors.card),
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.input),
        ),
      ),
      dividerTheme: const DividerThemeData(
        color: AppColors.border,
        thickness: 1,
        space: 1,
      ),
    );
  }
}

ThemeData buildAppTheme() => BumiTheme.light();
