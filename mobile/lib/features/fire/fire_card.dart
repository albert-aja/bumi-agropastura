import 'package:material_ui/material_ui.dart';

import '../../core/network/fire_models.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';

String fireLevelLabel(AppLocalizations l10n, String level) => switch (level) {
  'normal' => l10n.fireLevelNormal,
  'watch' => l10n.fireLevelWatch,
  'high' => l10n.fireLevelHigh,
  _ => l10n.fireLevelUnknown,
};

Tone fireLevelTone(String level) => switch (level) {
  'normal' => Tone.ok,
  'watch' || 'high' => Tone.warning,
  _ => Tone.neutral,
};

/// Dry days, risk level, FWI line and hot spot count; opens the fire watch screen.
class FireCard extends StatelessWidget {
  const FireCard({super.key, required this.summary, this.onTap, this.now});

  final FireSummary? summary;
  final VoidCallback? onTap;
  final DateTime? now;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final dates = MaterialLocalizations.of(context);
    final text = Theme.of(context).textTheme;
    final s = summary;
    final fetched = s?.lastFetchedAt?.toLocal();
    final fw = s?.fireWeather;
    final fwDate = fw == null ? null : DateTime.tryParse(fw.date);
    final fwStale = fwDate != null && (now ?? DateTime.now()).difference(fwDate).inDays > 2;
    return AppCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (s == null)
            Text(l10n.fireNotSynced)
          else ...[
            Align(
              alignment: Alignment.centerLeft,
              child: StatusChip(label: fireLevelLabel(l10n, s.level), tone: fireLevelTone(s.level)),
            ),
            const SizedBox(height: 8),
            Text(
              s.level == 'unknown'
                  ? l10n.fireDryDaysUnknown
                  : s.atLeast
                  ? l10n.fireDryDaysAtLeast(s.dryDays)
                  : l10n.fireDryDays(s.dryDays),
              style: text.titleMedium,
            ),
            Text(
              !s.hotspotsConfigured
                  ? l10n.fireNoKey
                  : !s.hasCoordinates
                  ? l10n.fireNoLocation
                  : fetched == null
                  ? l10n.fireNotChecked
                  : l10n.fireHotspotCount(s.hotspots.length),
            ),
            Text(
              fw == null
                  ? l10n.fireFwiUnknown
                  : [
                      l10n.fireFwiLine(fw.fwi.toStringAsFixed(1), fw.date),
                      if (fw.settling) l10n.fireFwiSettling,
                      if (fwStale) l10n.fireFwiOld,
                    ].join(' · '),
              style: text.bodySmall,
            ),
            if (s.lastStatus == 'failed') Text(l10n.fireFailed),
            if (fetched != null)
              Text(
                l10n.fireFetched(
                  '${dates.formatShortDate(fetched)} ${dates.formatTimeOfDay(TimeOfDay.fromDateTime(fetched))}',
                ),
                style: text.bodySmall,
              ),
          ],
        ],
      ),
    );
  }
}
