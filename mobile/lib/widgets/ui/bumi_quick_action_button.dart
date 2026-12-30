import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/list_row_card.dart';
import 'bumi_card.dart';

/// Thumb-friendly action tile with soft-tinted icon badge and crisp 1px border.
class BumiQuickActionButton extends StatelessWidget {
  const BumiQuickActionButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    this.tone = Tone.brand,
    this.badge,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final Tone tone;
  final int? badge;

  @override
  Widget build(BuildContext context) {
    final badgeCount = badge ?? 0;
    return BumiCard(
      onTap: onTap,
      padding: const EdgeInsets.all(14),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: 84, minWidth: 48),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: [
            Row(
              children: [
                IconBadge(icon, tone: tone, size: 44),
                const Spacer(),
                if (badgeCount > 0)
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 2,
                    ),
                    decoration: BoxDecoration(
                      color: context.colors.criticalTint,
                      borderRadius: BorderRadius.circular(AppRadius.pill),
                    ),
                    child: Text(
                      badgeCount > 99 ? '99+' : '$badgeCount',
                      style: TextStyle(
                        color: context.colors.criticalDark,
                        fontSize: 12,
                        fontFeatures: BumiTheme.tabularFigures,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
              ],
            ),
            const SizedBox(height: 10),
            Text(
              label,
              style: TextStyle(
                fontWeight: FontWeight.w700,
                fontSize: 13.5,
                height: 1.25,
                color: context.colors.text,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
