import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';

/// Offline, non-diagnostic post-harvest visual guides.
enum PostHarvestGuide {
  cocoaCutTest,
  paddyDryness,
  carcassCondition,
  compostSqueeze,
}

/// One visual cue row pairing observable state with the recommended action.
class PostHarvestGuideRow {
  const PostHarvestGuideRow({
    required this.whatYouSee,
    required this.whatToDo,
    required this.tone,
    required this.icon,
  });

  final String whatYouSee;
  final String whatToDo;
  final Tone tone;
  final IconData icon;
}

/// Localized content for a [PostHarvestGuide] sheet.
class PostHarvestGuideContent {
  const PostHarvestGuideContent({
    required this.title,
    required this.subtitle,
    required this.rows,
  });

  final String title;
  final String subtitle;
  final List<PostHarvestGuideRow> rows;
}

/// Returns the localized rows for [guide]. Contains no numeric limits.
PostHarvestGuideContent getPostHarvestGuide(
  AppLocalizations l10n,
  PostHarvestGuide guide,
) => switch (guide) {
  PostHarvestGuide.cocoaCutTest => PostHarvestGuideContent(
    title: l10n.fcGuideCocoaTitle,
    subtitle: l10n.fcGuideCocoaSubtitle,
    rows: [
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCocoaR1See,
        whatToDo: l10n.fcGuideCocoaR1Do,
        tone: Tone.warning,
        icon: Icons.hourglass_top_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCocoaR2See,
        whatToDo: l10n.fcGuideCocoaR2Do,
        tone: Tone.info,
        icon: Icons.visibility_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCocoaR3See,
        whatToDo: l10n.fcGuideCocoaR3Do,
        tone: Tone.ok,
        icon: Icons.check_circle_outline,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCocoaR4See,
        whatToDo: l10n.fcGuideCocoaR4Do,
        tone: Tone.critical,
        icon: Icons.warning_amber_rounded,
      ),
    ],
  ),
  PostHarvestGuide.paddyDryness => PostHarvestGuideContent(
    title: l10n.fcGuidePaddyTitle,
    subtitle: l10n.fcGuidePaddySubtitle,
    rows: [
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuidePaddyR1See,
        whatToDo: l10n.fcGuidePaddyR1Do,
        tone: Tone.neutral,
        icon: Icons.do_not_disturb_on_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuidePaddyR2See,
        whatToDo: l10n.fcGuidePaddyR2Do,
        tone: Tone.warning,
        icon: Icons.water_drop_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuidePaddyR3See,
        whatToDo: l10n.fcGuidePaddyR3Do,
        tone: Tone.ok,
        icon: Icons.speed_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuidePaddyR4See,
        whatToDo: l10n.fcGuidePaddyR4Do,
        tone: Tone.critical,
        icon: Icons.warning_amber_rounded,
      ),
    ],
  ),
  PostHarvestGuide.carcassCondition => PostHarvestGuideContent(
    title: l10n.fcGuideCarcassTitle,
    subtitle: l10n.fcGuideCarcassSubtitle,
    rows: [
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCarcassR1See,
        whatToDo: l10n.fcGuideCarcassR1Do,
        tone: Tone.ok,
        icon: Icons.check_circle_outline,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCarcassR2See,
        whatToDo: l10n.fcGuideCarcassR2Do,
        tone: Tone.info,
        icon: Icons.air_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCarcassR3See,
        whatToDo: l10n.fcGuideCarcassR3Do,
        tone: Tone.warning,
        icon: Icons.pan_tool_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCarcassR4See,
        whatToDo: l10n.fcGuideCarcassR4Do,
        tone: Tone.critical,
        icon: Icons.report_gmailerrorred_outlined,
      ),
    ],
  ),
  PostHarvestGuide.compostSqueeze => PostHarvestGuideContent(
    title: l10n.fcGuideCompostTitle,
    subtitle: l10n.fcGuideCompostSubtitle,
    rows: [
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCompostR1See,
        whatToDo: l10n.fcGuideCompostR1Do,
        tone: Tone.warning,
        icon: Icons.grain_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCompostR2See,
        whatToDo: l10n.fcGuideCompostR2Do,
        tone: Tone.ok,
        icon: Icons.check_circle_outline,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCompostR3See,
        whatToDo: l10n.fcGuideCompostR3Do,
        tone: Tone.info,
        icon: Icons.water_drop_outlined,
      ),
      PostHarvestGuideRow(
        whatYouSee: l10n.fcGuideCompostR4See,
        whatToDo: l10n.fcGuideCompostR4Do,
        tone: Tone.critical,
        icon: Icons.warning_amber_rounded,
      ),
    ],
  ),
};

/// Opens the offline visual sheet for [guide].
Future<void> showPostHarvestGuideSheet(
  BuildContext context,
  PostHarvestGuide guide,
) => showBumiSheet<void>(
  context,
  builder: (_) => PostHarvestGuideSheet(guide: guide),
);

/// Data-driven offline visual guide sheet for post-harvest checks.
class PostHarvestGuideSheet extends StatelessWidget {
  const PostHarvestGuideSheet({super.key, required this.guide});

  final PostHarvestGuide guide;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final content = getPostHarvestGuide(l10n, guide);

    return BumiBottomSheet(
      title: content.title,
      subtitle: content.subtitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final row in content.rows)
            BumiCard(
              tone: row.tone,
              accentColor: row.tone.textColor(context),
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.all(12),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Icon(
                    row.icon,
                    size: 20,
                    color: row.tone.textColor(context),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          row.whatYouSee,
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w700,
                            color: context.colors.text,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          row.whatToDo,
                          style: TextStyle(
                            fontSize: 13,
                            color: context.colors.secondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 4),
          Text(
            l10n.fcAdvisoryNote,
            style: TextStyle(fontSize: 12, color: context.colors.muted),
          ),
        ],
      ),
    );
  }
}
