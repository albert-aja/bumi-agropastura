import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../help/care_guide_screen.dart';
import 'sop_data.dart';

/// Compact 48dp+ chip/button that opens the just-in-time "Cara Benar" SOP drawer.
class FieldCoachChip extends StatelessWidget {
  const FieldCoachChip({
    super.key,
    required this.topic,
    this.species,
    this.purpose,
    this.label,
  });

  final FieldCoachTopic topic;
  final String? species;
  final String? purpose;
  final String? label;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return OutlinedButton.icon(
      style: OutlinedButton.styleFrom(
        minimumSize: const Size(48, 48),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        side: BorderSide(color: context.colors.sage),
        foregroundColor: context.colors.brand,
        backgroundColor: context.colors.brandSoft,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.button),
        ),
      ),
      onPressed: () => showCaraBenarSheet(
        context,
        topic: topic,
        species: species,
        purpose: purpose,
      ),
      icon: const Icon(Icons.menu_book_outlined, size: 18),
      label: Text(
        label ?? l10n.fcCaraBenarChip,
        style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
      ),
    );
  }
}

/// Opens the offline "Cara Benar" SOP bottom sheet for [topic].
Future<void> showCaraBenarSheet(
  BuildContext context, {
  required FieldCoachTopic topic,
  String? species,
  String? purpose,
}) => showBumiSheet<void>(
  context,
  builder: (_) => CaraBenarSheet(
    topic: topic,
    species: species,
    purpose: purpose,
  ),
);

/// Offline "Cara Benar" ("How to Do This Right") SOP bottom sheet.
class CaraBenarSheet extends StatelessWidget {
  const CaraBenarSheet({
    super.key,
    required this.topic,
    this.species,
    this.purpose,
  });

  final FieldCoachTopic topic;
  final String? species;
  final String? purpose;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final guide = getSopGuide(
      l10n,
      topic,
      species: species,
      purpose: purpose,
    );

    return BumiBottomSheet(
      title: guide.title,
      subtitle: l10n.fcAdvisoryNote,
      footer: TextButton.icon(
        style: TextButton.styleFrom(
          minimumSize: const Size(48, 48),
          foregroundColor: context.colors.brand,
        ),
        onPressed: () {
          Navigator.of(context).pop();
          Navigator.of(context).push(
            MaterialPageRoute<void>(builder: (_) => const CareGuideScreen()),
          );
        },
        icon: const Icon(Icons.library_books_outlined, size: 18),
        label: Text(l10n.fcCareGuideLink),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (guide.speciesNote case final note?)
            BumiCard(
              tone: Tone.brand,
              accentColor: context.colors.sage,
              margin: const EdgeInsets.only(bottom: 10),
              padding: const EdgeInsets.all(12),
              child: Text(
                note,
                style: TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                  color: context.colors.brand,
                ),
              ),
            ),
          for (final (idx, step) in guide.steps.indexed)
            BumiCard(
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.all(12),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    width: 26,
                    height: 26,
                    alignment: Alignment.center,
                    decoration: BoxDecoration(
                      color: context.colors.brandSoft,
                      shape: BoxShape.circle,
                    ),
                    child: Text(
                      '${idx + 1}',
                      style: TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w700,
                        color: context.colors.brand,
                        fontFeatures: BumiTheme.tabularFigures,
                      ),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      step,
                      style: TextStyle(fontSize: 14, color: context.colors.text),
                    ),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 4),
          BumiCard(
            tone: Tone.warning,
            accentColor: context.colors.warning,
            margin: EdgeInsets.zero,
            padding: const EdgeInsets.all(12),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(
                  Icons.warning_amber_rounded,
                  color: context.colors.warningDark,
                  size: 20,
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        l10n.fcSopWatchOut,
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                          color: context.colors.warningDark,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        guide.watchOut,
                        style: TextStyle(
                          fontSize: 13,
                          color: context.colors.text,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
