import 'package:material_ui/material_ui.dart';
import 'package:go_router/go_router.dart';

import '../../core/format.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';

String _zoneName(Map<String, Object?> z) => '${z['name'] ?? z['code'] ?? ''}';

/// Advisory only: moisture, recommended depth and run time per zone, with the
/// two ways to record what was actually done. Nothing here switches a pump.
class WaterAdviceSection extends StatelessWidget {
  const WaterAdviceSection({super.key, required this.zones, required this.advice});

  final List<Map<String, Object?>> zones;
  final List<Map<String, Object?>> advice;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final byZone = {for (final a in advice) a['id']: a};
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(l10n.waterAdviceTitle),
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              for (final z in zones)
                Padding(
                  padding: const EdgeInsets.only(right: AppSpace.gap),
                  child: SizedBox(
                    width: 272,
                    child: _card(context, l10n, z, byZone[z['id']]),
                  ),
                ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _card(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> zone,
    Map<String, Object?>? a,
  ) {
    final locale = Localizations.localeOf(context).toString();
    String mm(Object? v) => v is num ? '${formatNumber(locale, v)} mm' : '—';
    final runs = [
      for (final r in a?['runs'] as List? ?? const [])
        if ((r as Map)['durationMin'] case final num minutes)
          '${r['lineCode'] ?? ''} ${l10n.waterAdviceMinutes(formatNumber(locale, minutes, digits: 0))}',
    ];
    final quality = a?['moistureQuality'] as String? ?? 'missing';
    final (badge, tone) = switch (quality) {
      'measured' => (l10n.waterSourceMeasured, Tone.ok),
      'imported' => (l10n.waterSourceImported, Tone.info),
      'estimated' => (l10n.waterSourceEstimated, Tone.warning),
      'carried_forward' => (l10n.waterSourceCarried, Tone.warning),
      _ => (l10n.waterSourceMissing, Tone.neutral),
    };
    const figures = TextStyle(
      fontWeight: FontWeight.w700,
      fontFeatures: BumiTheme.tabularFigures,
    );
    Widget row(String label, String value) => Padding(
      padding: const EdgeInsets.only(top: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Text(label, style: TextStyle(color: context.colors.secondary, fontSize: 13)),
          ),
          const SizedBox(width: 8),
          Flexible(child: Text(value, textAlign: TextAlign.end, style: figures)),
        ],
      ),
    );
    void open(String action) => context.push('/ops/$action?zoneId=${zone['id']}');
    final date = a?['snapshotDate'] as String?;
    final moistureDate = a?['moistureDate'] as String?;
    final recommended = a?['recommendedMm'];
    return BumiCard(
      margin: EdgeInsets.zero,
      padding: const EdgeInsets.all(12),
      onTap: () => open(recommended is num && recommended > 0 ? 'irrigation' : 'reading'),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            _zoneName(zone),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 4),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: StatusChip(label: badge, tone: tone),
          ),
          row(l10n.waterAdviceMoisture, mm(a?['moistureMm'])),
          row(l10n.waterAdviceRecommended, mm(recommended)),
          row(l10n.waterAdviceRunTime, runs.isEmpty ? '—' : runs.join('\n')),
          const SizedBox(height: 4),
          Text(
            [
              if (moistureDate != null) l10n.waterAdviceMoistureDate(moistureDate),
              date == null ? l10n.waterAdviceNotCalculated : l10n.waterAdviceCalculated(date),
            ].join(' · '),
            style: TextStyle(color: context.colors.muted, fontSize: 12),
          ),
          const SizedBox(height: 8),
          PrimaryButton(
            label: l10n.actionActualIrrigation,
            onPressed: () => open('irrigation'),
          ),
          const SizedBox(height: 8),
          SecondaryButton(
            label: l10n.actionDailyReading,
            onPressed: () => open('reading'),
          ),
        ],
      ),
    );
  }
}

/// Zones without a reading and herds without a feeding today.
class StillMissingSection extends StatelessWidget {
  const StillMissingSection({super.key, required this.zones, required this.herds});

  final List<Map<String, Object?>> zones;
  final List<Map<String, Object?>> herds;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    Widget item(String title, String subtitle, IconData icon, String location) => ListTile(
      contentPadding: EdgeInsets.zero,
      minTileHeight: 48,
      leading: Icon(icon, color: context.colors.warningDark),
      title: Text(title),
      subtitle: Text(subtitle),
      trailing: const Icon(Icons.chevron_right),
      onTap: () => context.push(location),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(l10n.stillMissingTitle),
        AppCard(
          child: zones.isEmpty && herds.isEmpty
              ? Text(l10n.stillMissingNone)
              : Column(
                  children: [
                    for (final z in zones)
                      item(
                        _zoneName(z),
                        l10n.stillMissingReading,
                        Icons.water_drop_outlined,
                        '/ops/reading?zoneId=${z['id']}',
                      ),
                    for (final g in herds)
                      item(
                        '${g['name'] ?? ''}',
                        l10n.stillMissingFeeding,
                        Icons.grass_outlined,
                        '/ops/feed?groupId=${g['id']}',
                      ),
                  ],
                ),
        ),
      ],
    );
  }
}
