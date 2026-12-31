import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import 'map_drawing.dart';

Widget buildFeatureRow(
  BuildContext context,
  AppLocalizations l10n,
  Map<String, Object?> feature,
  List<AlertItem> alerts, {
  required VoidCallback onTap,
}) {
  final props = Map<String, Object?>.from(
    (feature['properties'] as Map?) ?? const {},
  );
  final id = '${props['subjectId'] ?? props['id'] ?? feature['id'] ?? ''}';
  final name = '${props['name'] ?? props['code'] ?? '—'}';
  final code = props['code'] as String?;
  final type = '${props['subjectType'] ?? ''}';
  final area = props['areaM2'] as num?;
  final alertStatus = alertStatusFor(id.isEmpty ? null : id, alerts);
  final (tone, label) = switch (alertStatus) {
    'critical' => (Tone.critical, l10n.homeZoneCritical),
    'warning' => (Tone.warning, l10n.homeZoneAttention),
    _ => (Tone.ok, l10n.homeZoneHealthy),
  };

  return BumiCard(
    accentColor: tone.color(context),
    padding: const EdgeInsets.all(12),
    onTap: onTap,
    child: Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                name,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 2),
              Text(
                [
                  if (code != null && code.isNotEmpty) code,
                  formatEnumLabel(l10n, type),
                  if (area != null)
                    l10n.mapArea(formatNumber(l10n.localeName, area / 10000)),
                ].join(' · '),
                style: TextStyle(color: context.colors.muted, fontSize: 12),
              ),
            ],
          ),
        ),
        const SizedBox(width: 8),
        BumiStatusBadge(label: label, tone: tone, showDot: true),
      ],
    ),
  );
}

Widget buildFeatureDetail(
  BuildContext context,
  AppLocalizations l10n,
  Map<String, Object?> feature,
  List<AlertItem> alerts, {
  required bool canCrop,
  required VoidCallback onBack,
}) {
  final props = Map<String, Object?>.from(
    (feature['properties'] as Map?) ?? const {},
  );
  final id = '${props['subjectId'] ?? props['id'] ?? feature['id'] ?? ''}';
  final name = '${props['name'] ?? props['code'] ?? '—'}';
  final code = props['code'] as String?;
  final type = '${props['subjectType'] ?? ''}';
  final area = props['areaM2'] as num?;
  final zAlerts = id.isEmpty
      ? const <AlertItem>[]
      : alerts.where((a) => a.zoneId == id).toList();
  final hasCritical = zAlerts.any((a) => a.severity == 'CRITICAL');
  final hasWarning = zAlerts.any((a) => a.severity == 'WARNING');
  final (tone, statusLabel) = hasCritical
      ? (Tone.critical, l10n.homeZoneCritical)
      : hasWarning
      ? (Tone.warning, l10n.homeZoneAttention)
      : (Tone.ok, l10n.homeZoneHealthy);
  final isZone = type == 'zone' && id.isNotEmpty;

  return Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Align(
        alignment: AlignmentDirectional.centerStart,
        child: TextButton.icon(
          onPressed: onBack,
          icon: const Icon(Icons.arrow_back, size: 18),
          label: Text(l10n.mapBackToList),
        ),
      ),
      BumiCard(
        accentColor: tone.color(context),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    name,
                    style: Theme.of(context).textTheme.headlineSmall,
                  ),
                ),
                BumiStatusBadge(
                  label: statusLabel,
                  tone: tone,
                  showDot: true,
                ),
              ],
            ),
            if (code != null && code.isNotEmpty) ...[
              const SizedBox(height: 2),
              Text(
                code,
                style: TextStyle(color: context.colors.muted, fontSize: 13),
              ),
            ],
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: _DetailMetric(
                    label: l10n.mapDetailArea,
                    value: area != null
                        ? l10n.mapArea(formatNumber(l10n.localeName, area / 10000))
                        : '—',
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: _DetailMetric(
                    label: l10n.mapDetailAlerts,
                    value: '${zAlerts.length}',
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: _DetailMetric(
                    label: l10n.mapDetailType,
                    value: formatEnumLabel(l10n, type),
                  ),
                ),
              ],
            ),
            if (isZone && canCrop) ...[
              const SizedBox(height: 14),
              PrimaryButton(
                label: l10n.actionDailyReading,
                icon: Icons.water_drop_outlined,
                onPressed: () => context.push('/ops/reading?zoneId=$id'),
              ),
              const SizedBox(height: 8),
              SecondaryButton(
                label: l10n.actionActualIrrigation,
                icon: Icons.opacity_outlined,
                onPressed: () => context.push('/ops/irrigation?zoneId=$id'),
              ),
            ],
            const SizedBox(height: 8),
            SecondaryButton(
              label: l10n.mapViewTasks,
              icon: Icons.checklist_outlined,
              onPressed: () => context.push('/tasks'),
            ),
          ],
        ),
      ),
    ],
  );
}

class _DetailMetric extends StatelessWidget {
  const _DetailMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(10),
    decoration: BoxDecoration(
      color: context.colors.subtle,
      borderRadius: BorderRadius.circular(10),
      border: Border.all(color: context.colors.border),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(color: context.colors.muted, fontSize: 12),
        ),
        const SizedBox(height: 2),
        Text(
          value,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            color: context.colors.text,
            fontSize: 14,
            fontWeight: FontWeight.w700,
          ),
        ),
      ],
    ),
  );
}
