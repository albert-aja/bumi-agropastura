import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/status_chip.dart';

export '../../core/widgets/status_chip.dart' show Tone;

/// Crisp flat card with 1px hairline border and optional 3px left status accent.
class BumiCard extends StatelessWidget {
  const BumiCard({
    super.key,
    required this.child,
    this.tone = Tone.neutral,
    this.accentColor,
    this.onTap,
    this.padding,
    this.margin,
  });

  final Widget child;
  final Tone tone;
  final Color? accentColor;
  final VoidCallback? onTap;
  final EdgeInsets? padding;
  final EdgeInsets? margin;

  @override
  Widget build(BuildContext context) {
    final tinted = tone != Tone.neutral;
    final bg = tinted ? tone.tint(context) : context.colors.card;
    final borderColor = tinted
        ? tone.color(context).withValues(alpha: 0.25)
        : context.colors.border;
    final body = Padding(
      padding: padding ?? const EdgeInsets.all(16),
      child: child,
    );

    final content = accentColor == null
        ? body
        : IntrinsicHeight(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Container(width: 3.5, color: accentColor),
                Expanded(child: body),
              ],
            ),
          );

    return Container(
      margin: margin ?? const EdgeInsets.only(bottom: AppSpace.gap),
      decoration: BoxDecoration(
        color: bg,
        borderRadius: BorderRadius.circular(AppRadius.card),
        border: Border.all(color: borderColor, width: 1),
      ),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(AppRadius.card - 1),
        child: Material(
          color: AppColors.transparent,
          child: onTap == null
              ? content
              : InkWell(onTap: onTap, child: content),
        ),
      ),
    );
  }
}
