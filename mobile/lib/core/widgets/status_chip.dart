import 'package:material_ui/material_ui.dart';

import '../theme/app_colors.dart';

/// Status colour families. A status is always shown with its word.
enum Tone {
  neutral,
  ok,
  warning,
  critical,
  info,
  brand;

  /// Accent / dot / border colour.
  Color color(BuildContext context) => switch (this) {
    Tone.neutral => context.colors.muted,
    Tone.ok => context.colors.ok,
    Tone.warning => context.colors.warning,
    Tone.critical => context.colors.critical,
    Tone.info => context.colors.water,
    Tone.brand => context.colors.brand,
  };

  /// High-contrast outdoor text/icon colour on [tint].
  Color textColor(BuildContext context) => switch (this) {
    Tone.neutral => context.colors.secondary,
    Tone.ok => context.colors.okDark,
    Tone.warning => context.colors.warningDark,
    Tone.critical => context.colors.criticalDark,
    Tone.info => context.colors.infoDark,
    Tone.brand => context.colors.brand,
  };

  /// Soft pill / card tint background.
  Color tint(BuildContext context) => switch (this) {
    Tone.neutral => context.colors.subtle,
    Tone.ok => context.colors.okTint,
    Tone.warning => context.colors.warningTint,
    Tone.critical => context.colors.criticalTint,
    Tone.info => context.colors.infoTint,
    Tone.brand => context.colors.brandSoft,
  };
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
      color: tone.tint(context),
      borderRadius: BorderRadius.circular(999),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (showDot && icon == null) ...[
          Container(
            width: 7,
            height: 7,
            decoration: BoxDecoration(
              color: tone.color(context),
              shape: BoxShape.circle,
            ),
          ),
          const SizedBox(width: 6),
        ],
        if (icon != null) ...[
          Icon(icon, size: 14, color: tone.textColor(context)),
          const SizedBox(width: 5),
        ],
        Flexible(
          child: Text(
            label,
            style: TextStyle(
              color: tone.textColor(context),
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
