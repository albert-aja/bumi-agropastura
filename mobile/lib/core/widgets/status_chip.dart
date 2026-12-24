import 'package:flutter/material.dart';

import '../theme/app_colors.dart';

/// Status colour families. A status is always shown with its word.
enum Tone {
  neutral(AppColors.muted, AppColors.track),
  ok(AppColors.ok, AppColors.okTint),
  warning(AppColors.warning, AppColors.warningTint),
  critical(AppColors.critical, AppColors.criticalTint),
  info(AppColors.water, AppColors.infoTint);

  const Tone(this.color, this.tint);

  final Color color;
  final Color tint;
}

class StatusChip extends StatelessWidget {
  const StatusChip({
    super.key,
    required this.label,
    required this.tone,
    this.icon,
  });

  final String label;
  final Tone tone;
  final IconData? icon;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
    decoration: BoxDecoration(
      color: tone.tint,
      borderRadius: BorderRadius.circular(14),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (icon != null) ...[
          Icon(icon, size: 15, color: tone.color),
          const SizedBox(width: 5),
        ],
        Flexible(
          child: Text(
            label,
            style: TextStyle(
              color: tone.color,
              fontSize: 12,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
      ],
    ),
  );
}
