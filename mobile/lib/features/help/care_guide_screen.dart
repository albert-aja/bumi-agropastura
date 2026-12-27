import 'package:flutter/material.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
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
              color: AppColors.warnSoft,
              borderRadius: BorderRadius.circular(10),
              border: Border.all(color: AppColors.warn),
            ),
            child: Text(
              l10n.careGuideDisclaimer,
              style: const TextStyle(color: AppColors.warn, fontSize: 13),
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
                    style: const TextStyle(color: AppColors.muted, fontSize: 12),
                  ),
                  if (item.halalNote(isId) != null) ...[
                    const SizedBox(height: 6),
                    Text(
                      item.halalNote(isId)!,
                      style: const TextStyle(
                        color: AppColors.warn,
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
                    style: const TextStyle(color: AppColors.secondary, fontSize: 13),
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
