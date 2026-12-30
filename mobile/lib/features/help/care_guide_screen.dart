import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../field_coach/cara_benar_sheet.dart';
import '../field_coach/drills/field_drills_screen.dart';
import '../field_coach/post_harvest_guides.dart';
import '../field_coach/sop_data.dart';
import 'care_guide_data.dart';

/// Offline read-only species & crop care guide. Advisory only — not a diagnosis.
class CareGuideScreen extends StatefulWidget {
  const CareGuideScreen({super.key});

  @override
  State<CareGuideScreen> createState() => _CareGuideScreenState();
}

class _CareGuideScreenState extends State<CareGuideScreen> {
  String _query = '';
  String _domain = 'all';

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colors = context.colors;
    final isId = Localizations.localeOf(context).languageCode == 'id';
    final items = filterCareGuide(_query, _domain);

    return Scaffold(
      appBar: AppBar(title: Text(l10n.careGuideTitle)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: colors.warningTint,
              borderRadius: BorderRadius.circular(10),
              border: Border.all(color: colors.warning),
            ),
            child: Text(
              l10n.careGuideDisclaimer,
              style: TextStyle(color: colors.warningDark, fontSize: 13),
            ),
          ),
          const SizedBox(height: 12),
          OutlinedButton.icon(
            style: OutlinedButton.styleFrom(
              minimumSize: const Size(48, 48),
              side: BorderSide(color: colors.sage),
              foregroundColor: colors.brand,
              backgroundColor: colors.brandSoft,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(AppRadius.button),
              ),
            ),
            onPressed: () {
              if (GoRouter.maybeOf(context) != null) {
                context.push('/field-drills');
              } else {
                Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => const FieldDrillsScreen(),
                  ),
                );
              }
            },
            icon: const Icon(Icons.bolt_outlined, size: 18),
            label: Text(
              l10n.fdCareGuideCta,
              style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
            ),
          ),
          const SizedBox(height: 12),
          TextField(
            decoration: InputDecoration(
              prefixIcon: const Icon(Icons.search),
              hintText: l10n.careGuideSearch,
              border: const OutlineInputBorder(),
            ),
            onChanged: (v) => setState(() => _query = v),
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 8,
            children: [
              for (final d in ['all', 'crop', 'livestock', 'aquaculture'])
                ChoiceChip(
                  label: Text(switch (d) {
                    'crop' => l10n.careGuideCrop,
                    'livestock' => l10n.careGuideLivestock,
                    'aquaculture' => l10n.careGuideAquaculture,
                    _ => l10n.careGuideAll,
                  }),
                  selected: _domain == d,
                  onSelected: (_) => setState(() => _domain = d),
                ),
            ],
          ),
          const SizedBox(height: 16),
          if (_domain == 'all') ...[
            Text(
              l10n.fcPostHarvestSectionTitle,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            Text(
              l10n.fcPostHarvestSopsLabel,
              style: TextStyle(
                color: colors.secondary,
                fontSize: 12,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 6),
            for (final topic in const [
              FieldCoachTopic.cocoaFermentation,
              FieldCoachTopic.coffeeFermentation,
              FieldCoachTopic.paddyDrying,
              FieldCoachTopic.carcassChilling,
              FieldCoachTopic.compostTurning,
            ])
              BumiCard(
                margin: const EdgeInsets.only(bottom: 8),
                onTap: () => showCaraBenarSheet(context, topic: topic),
                child: Row(
                  children: [
                    Icon(Icons.menu_book_outlined, color: colors.brand),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        getSopGuide(l10n, topic).title,
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                    ),
                    Icon(Icons.chevron_right, color: colors.muted),
                  ],
                ),
              ),
            const SizedBox(height: 8),
            Text(
              l10n.fcPostHarvestVisualLabel,
              style: TextStyle(
                color: colors.secondary,
                fontSize: 12,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 6),
            for (final guide in PostHarvestGuide.values)
              BumiCard(
                margin: const EdgeInsets.only(bottom: 8),
                onTap: () => showPostHarvestGuideSheet(context, guide),
                child: Row(
                  children: [
                    Icon(Icons.visibility_outlined, color: colors.brand),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        getPostHarvestGuide(l10n, guide).title,
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                    ),
                    Icon(Icons.chevron_right, color: colors.muted),
                  ],
                ),
              ),
            const SizedBox(height: 12),
          ],
          for (final item in items) ...[
            BumiCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    item.title(isId),
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  Text(
                    item.code,
                    style: TextStyle(color: colors.muted, fontSize: 12),
                  ),
                  if (item.halalNote(isId) != null) ...[
                    const SizedBox(height: 6),
                    Text(
                      item.halalNote(isId)!,
                      style: TextStyle(
                        color: colors.warningDark,
                        fontWeight: FontWeight.w600,
                        fontSize: 12,
                      ),
                    ),
                  ],
                  const SizedBox(height: 8),
                  Text(item.summary(isId)),
                  const SizedBox(height: 6),
                  Text(
                    '${l10n.careGuideWarning}: ${item.warning(isId)}',
                    style: TextStyle(color: colors.secondary, fontSize: 13),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 10),
          ],
        ],
      ),
    );
  }
}
