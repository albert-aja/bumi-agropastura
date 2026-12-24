import 'package:flutter/material.dart';

import 'app_colors.dart';

abstract final class AppRadius {
  static const card = 20.0;
  static const input = 16.0;
  static const sheet = 28.0;
}

abstract final class AppSpace {
  static const screen = 18.0;
  static const gap = 12.0;
}

ThemeData buildAppTheme() {
  const scheme = ColorScheme.light(
    primary: AppColors.brand,
    onPrimary: AppColors.card,
    primaryContainer: AppColors.okTint,
    onPrimaryContainer: AppColors.brand,
    secondary: AppColors.brand,
    onSecondary: AppColors.card,
    secondaryContainer: AppColors.okTint,
    onSecondaryContainer: AppColors.side,
    surface: AppColors.card,
    onSurface: AppColors.text,
    onSurfaceVariant: AppColors.muted,
    surfaceContainerHighest: AppColors.track,
    outline: AppColors.border,
    outlineVariant: AppColors.border,
    error: AppColors.critical,
    onError: AppColors.card,
  );

  const figures = [FontFeature.tabularFigures()];
  final base = ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    fontFamily: 'Inter',
  );
  final text = base.textTheme
      .apply(bodyColor: AppColors.text, displayColor: AppColors.text)
      .copyWith(
        headlineSmall: base.textTheme.headlineSmall?.copyWith(
          fontWeight: FontWeight.w700,
          color: AppColors.text,
          fontFeatures: figures,
        ),
        titleMedium: base.textTheme.titleMedium?.copyWith(
          fontWeight: FontWeight.w700,
          color: AppColors.text,
        ),
      );

  const buttonSize = Size(64, 52);
  const buttonText = TextStyle(
    fontFamily: 'Inter',
    fontSize: 15,
    fontWeight: FontWeight.w600,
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
      backButtonIconBuilder: (_) => const DecoratedBox(
        decoration: BoxDecoration(
          color: AppColors.card,
          shape: BoxShape.circle,
        ),
        child: Padding(
          padding: EdgeInsets.all(8),
          child: Icon(Icons.chevron_left),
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
      elevation: 3,
      shadowColor: AppColors.text.withValues(alpha: 0.12),
      margin: const EdgeInsets.only(bottom: AppSpace.gap),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(AppRadius.card),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        minimumSize: buttonSize,
        padding: const EdgeInsets.symmetric(horizontal: 12),
        shape: const StadiumBorder(),
        textStyle: buttonText,
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        minimumSize: buttonSize,
        padding: const EdgeInsets.symmetric(horizontal: 12),
        shape: const StadiumBorder(),
        side: const BorderSide(color: AppColors.border),
        backgroundColor: AppColors.card,
        foregroundColor: AppColors.text,
        textStyle: buttonText,
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        minimumSize: const Size(48, 48),
        textStyle: buttonText,
      ),
    ),
    inputDecorationTheme: InputDecorationThemeData(
      filled: true,
      helperMaxLines: 3,
      errorMaxLines: 3,
      fillColor: AppColors.card,
      border: field(AppColors.border),
      enabledBorder: field(AppColors.border),
      focusedBorder: field(AppColors.brand, 2),
      errorBorder: field(AppColors.critical),
    ),
    chipTheme: base.chipTheme.copyWith(
      shape: const StadiumBorder(),
      side: const BorderSide(color: AppColors.border),
      backgroundColor: AppColors.card,
      selectedColor: AppColors.okTint,
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: AppColors.page,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
    ),
    bottomSheetTheme: const BottomSheetThemeData(
      backgroundColor: AppColors.page,
      showDragHandle: true,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(AppRadius.sheet),
        ),
      ),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: AppColors.side,
      behavior: SnackBarBehavior.floating,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(AppRadius.input),
      ),
    ),
    dividerTheme: const DividerThemeData(color: AppColors.border),
  );
}
