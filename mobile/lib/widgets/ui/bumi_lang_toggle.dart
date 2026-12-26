import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';

/// Compact institutional `EN | ID` segmented pill toggle (48dp tap target).
class BumiLangToggle extends StatelessWidget {
  const BumiLangToggle({
    super.key,
    required this.locale,
    required this.onToggle,
    this.dark = false,
  });

  final Locale locale;
  final VoidCallback onToggle;
  final bool dark;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final isEn = locale.languageCode.toLowerCase() == 'en';
    final borderColor = dark
        ? context.colors.onDark.withValues(alpha: 0.35)
        : context.colors.borderStrong;
    final bg = dark
        ? context.colors.side.withValues(alpha: 0.5)
        : context.colors.card;
    final activeBg = dark ? context.colors.onDark : context.colors.brand;
    final activeFg = dark ? context.colors.side : context.colors.onBrand;
    final inactiveFg = dark ? context.colors.onSide : context.colors.secondary;

    Widget seg(String code, bool active) => AnimatedContainer(
      duration: const Duration(milliseconds: 140),
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: active ? activeBg : AppColors.transparent,
        borderRadius: BorderRadius.circular(AppRadius.pill),
      ),
      child: Text(
        code,
        style: TextStyle(
          fontSize: 12,
          fontWeight: FontWeight.w700,
          color: active ? activeFg : inactiveFg,
          letterSpacing: 0.3,
        ),
      ),
    );

    return Semantics(
      button: true,
      label: l10n.languageToggleLabel,
      child: Material(
        color: AppColors.transparent,
        child: InkWell(
          onTap: onToggle,
          customBorder: const StadiumBorder(),
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 48, minWidth: 48),
            child: Center(
              widthFactor: 1,
              child: Container(
                padding: const EdgeInsets.all(3),
                decoration: BoxDecoration(
                  color: bg,
                  borderRadius: BorderRadius.circular(AppRadius.pill),
                  border: Border.all(color: borderColor, width: 1),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [seg('EN', isEn), seg('ID', !isEn)],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
