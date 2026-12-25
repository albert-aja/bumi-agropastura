import 'package:flutter/material.dart';

import '../theme/app_colors.dart';

/// Status colour families. A status is always shown with its word.
enum Tone {
  neutral(AppColors.muted, AppColors.secondary, AppColors.subtle),
  ok(AppColors.ok, AppColors.okDark, AppColors.okTint),
  warning(AppColors.warning, AppColors.warningDark, AppColors.warningTint),
  critical(AppColors.critical, AppColors.criticalDark, AppColors.criticalTint),
  info(AppColors.water, AppColors.infoDark, AppColors.infoTint),
  brand(AppColors.brand, AppColors.brand, AppColors.brandSoft);

  const Tone(this.color, this.textColor, this.tint);

  /// Accent / dot / border colour.
  final Color color;

  /// High-contrast outdoor text/icon colour on [tint].
  final Color textColor;

  /// Soft pill / card tint background.
  final Color tint;
}

class StatusChip extends StatelessWidget {
  const StatusChip({
    super.key,
    required this.label,
    required this.tone,
    this.icon,
    this.showDot = false,
  });

  final String label;
  final Tone tone;
  final IconData? icon;
  final bool showDot;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
    decoration: BoxDecoration(
      color: tone.tint,
      borderRadius: BorderRadius.circular(999),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (showDot && icon == null) ...[
          Container(
            width: 7,
            height: 7,
            decoration: BoxDecoration(color: tone.color, shape: BoxShape.circle),
          ),
          const SizedBox(width: 6),
        ],
        if (icon != null) ...[
          Icon(icon, size: 14, color: tone.textColor),
          const SizedBox(width: 5),
        ],
        Flexible(
          child: Text(
            label,
            style: TextStyle(
              color: tone.textColor,
              fontSize: 12,
              fontWeight: FontWeight.w700,
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ),
      ],
    ),
  );
}
