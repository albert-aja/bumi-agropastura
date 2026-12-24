import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/action_tile.dart';
import '../../core/widgets/headings.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

typedef _Action = (IconData icon, String label, VoidCallback onTap);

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
    final fieldOps = farm?.isModuleEnabled('field_ops') ?? false;

    void notifyComingSoon() {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(l10n.actionComingSoon)),
      );
    }

    _Action open(IconData icon, String label, String route) => (icon, label, () => context.push(route));

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        PageTitle(l10n.fieldOpsTitle, subtitle: l10n.fieldOpsSubtitle),
        _grid(context, [
          open(Icons.map_outlined, l10n.actionFarmMap, '/map'),
          open(Icons.qr_code_scanner, l10n.actionScan, '/scan'),
        ]),
        if (showCrop) ...[
          SectionHeader(l10n.fieldOpsCropSection),
          _grid(context, [
            open(Icons.water_drop_outlined, l10n.actionDailyReading, '/ops/reading'),
            open(Icons.opacity_outlined, l10n.actionActualIrrigation, '/ops/irrigation'),
            if (farm.isSupervisorOrAbove)
              open(Icons.schedule_outlined, l10n.actionIrrigationPlan, '/ops/irrigationPlan'),
            open(Icons.eco_outlined, l10n.actionScouting, '/ops/scouting'),
            open(Icons.inventory_2_outlined, l10n.actionHarvest, '/ops/harvest'),
          ]),
        ],
        if (showLivestock) ...[
          SectionHeader(l10n.fieldOpsLivestockSection),
          _grid(context, [
            open(Icons.grass_outlined, l10n.actionFeedLog, '/ops/feed'),
            open(Icons.monitor_weight_outlined, l10n.actionWeight, '/ops/weight'),
            open(Icons.medical_services_outlined, l10n.actionHealth, '/ops/health'),
            open(Icons.local_drink_outlined, l10n.actionLivestockOutput, '/ops/output'),
            open(Icons.exposure_outlined, l10n.actionBirthDeath, '/ops/birthDeath'),
            open(Icons.swap_horiz, l10n.actionMovement, '/ops/movement'),
          ]),
        ],
        SectionHeader(l10n.fieldOpsResourceSection),
        _grid(context, [
          if (fieldOps && farm!.hasScope('equipment'))
            open(Icons.agriculture_outlined, l10n.actionEquipment, '/equipment'),
          if (farm?.isModuleEnabled('inventory') ?? false) ...[
            open(Icons.warehouse_outlined, l10n.actionStockLookup, '/stock'),
            if (farm!.hasScope('inventory'))
              open(Icons.output_outlined, l10n.actionConsumption, '/stock/use'),
          ],
          (
            Icons.fact_check_outlined,
            l10n.actionInspection,
            fieldOps ? () => context.push('/report?kind=inspection') : notifyComingSoon,
          ),
          (
            Icons.report_problem_outlined,
            l10n.actionIssueReport,
            fieldOps ? () => context.push('/report?kind=report') : notifyComingSoon,
          ),
        ]),
      ],
    );
  }

  /// Two tiles to a row, one with large text. Rows take the height of their content.
  Widget _grid(BuildContext context, List<_Action> actions) {
    final perRow = MediaQuery.textScalerOf(context).scale(1) > 1.4 ? 1 : 2;
    Widget tile(_Action a) => ActionTile(icon: a.$1, label: a.$2, onTap: a.$3);
    return Column(
      children: [
        for (var i = 0; i < actions.length; i += perRow)
          IntrinsicHeight(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (var j = i; j < i + perRow; j++) ...[
                  if (j > i) const SizedBox(width: AppSpace.gap),
                  Expanded(child: j < actions.length ? tile(actions[j]) : const SizedBox()),
                ],
              ],
            ),
          ),
      ],
    );
  }
}
