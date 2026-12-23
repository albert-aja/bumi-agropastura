import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

class FieldOpsLauncherScreen extends ConsumerWidget {
  const FieldOpsLauncherScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;

    final showCrop = farm != null &&
        (farm.isModuleEnabled('crop_plantation') ||
            farm.isModuleEnabled('horticulture_hydroponics')) &&
        farm.hasScope('crop');
    final showLivestock = farm != null &&
        farm.isModuleEnabled('livestock') &&
        farm.hasScope('livestock');

    void notifyComingSoon() {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(l10n.actionComingSoon)),
      );
    }

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Text(
          l10n.fieldOpsTitle,
          style: Theme.of(context).textTheme.headlineSmall?.copyWith(
            fontWeight: FontWeight.w800,
          ),
        ),
        const SizedBox(height: 4),
        Text(l10n.fieldOpsSubtitle),
        if (showCrop) ...[
          const SizedBox(height: 20),
          Text(
            l10n.fieldOpsCropSection,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 8),
          _ActionTile(Icons.water_drop_outlined, l10n.actionDailyReading, notifyComingSoon),
          _ActionTile(Icons.opacity_outlined, l10n.actionActualIrrigation, notifyComingSoon),
          _ActionTile(Icons.eco_outlined, l10n.actionScouting, notifyComingSoon),
          _ActionTile(Icons.inventory_2_outlined, l10n.actionHarvest, notifyComingSoon),
        ],
        if (showLivestock) ...[
          const SizedBox(height: 20),
          Text(
            l10n.fieldOpsLivestockSection,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 8),
          _ActionTile(Icons.grass_outlined, l10n.actionFeedLog, notifyComingSoon),
          _ActionTile(Icons.monitor_weight_outlined, l10n.actionWeight, notifyComingSoon),
          _ActionTile(Icons.medical_services_outlined, l10n.actionHealth, notifyComingSoon),
          _ActionTile(Icons.local_drink_outlined, l10n.actionLivestockOutput, notifyComingSoon),
        ],
        const SizedBox(height: 20),
        Text(
          l10n.fieldOpsResourceSection,
          style: Theme.of(context).textTheme.titleMedium?.copyWith(
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 8),
        _ActionTile(Icons.warehouse_outlined, l10n.actionStockLookup, notifyComingSoon),
        _ActionTile(Icons.output_outlined, l10n.actionConsumption, notifyComingSoon),
        _ActionTile(Icons.fact_check_outlined, l10n.actionInspection,
            farm?.isModuleEnabled('field_ops') ?? false
                ? () => context.push('/report?kind=inspection')
                : notifyComingSoon),
        _ActionTile(Icons.report_problem_outlined, l10n.actionIssueReport,
            farm?.isModuleEnabled('field_ops') ?? false
                ? () => context.push('/report?kind=report')
                : notifyComingSoon),
      ],
    );
  }
}

class _ActionTile extends StatelessWidget {
  const _ActionTile(this.icon, this.label, this.onTap);

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Card(
    child: ListTile(
      minVerticalPadding: 14,
      leading: Icon(icon, color: const Color(0xFF14532D)),
      title: Text(label, style: const TextStyle(fontWeight: FontWeight.w600)),
      trailing: const Icon(Icons.chevron_right),
      onTap: onTap,
    ),
  );
}
