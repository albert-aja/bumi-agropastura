import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../gate/gate_pass.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/action_tile.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../aquaculture/aqua_models.dart';
import '../farm_context/farm_context_provider.dart';

typedef _Action = (IconData icon, String label, VoidCallback onTap);

class FieldOpsLauncherScreen extends ConsumerWidget {
  const FieldOpsLauncherScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;

    final showCrop =
        farm != null &&
        (farm.isModuleEnabled('crop_plantation') ||
            farm.isModuleEnabled('horticulture_hydroponics')) &&
        farm.hasScope('crop');
    final showLivestock =
        farm != null &&
        farm.isModuleEnabled('livestock') &&
        farm.hasScope('livestock');
    final showAquaculture =
        farm != null &&
        canShowAquacultureMenu(
          enabledModules: farm.enabledModules,
          scopes: farm.scopes,
        );
    final fieldOps = farm?.isModuleEnabled('field_ops') ?? false;

    void notifyComingSoon() {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l10n.actionComingSoon)));
    }

    _Action open(IconData icon, String label, String route) =>
        (icon, label, () => context.push(route));

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        PageTitle(l10n.fieldOpsTitle, subtitle: l10n.fieldOpsSubtitle),
        _grid(context, [
          (Icons.map_outlined, l10n.actionFarmMap, () => context.go('/map')), // a shell tab: pushing it breaks
          open(Icons.qr_code_scanner, l10n.actionScan, '/scan'),
          if (canUseGate(farm)) open(Icons.door_front_door_outlined, l10n.gateTitle, '/gate'),
        ]),
        if (showCrop) ...[
          _section(
            context,
            l10n.fieldOpsCropSection,
            farm.isModuleEnabled('crop_plantation')
                ? Photos.seedlings
                : Photos.vegetables,
          ),
          _grid(context, [
            open(
              Icons.water_drop_outlined,
              l10n.actionDailyReading,
              '/ops/reading',
            ),
            open(
              Icons.opacity_outlined,
              l10n.actionActualIrrigation,
              '/ops/irrigation',
            ),
            if (farm.isSupervisorOrAbove)
              open(
                Icons.schedule_outlined,
                l10n.actionIrrigationPlan,
                '/ops/irrigationPlan',
              ),
            open(
              Icons.calendar_month_outlined,
              l10n.irrigationUpcoming,
              '/irrigation-plans',
            ),
            open(Icons.eco_outlined, l10n.actionScouting, '/ops/scouting'),
            open(
              Icons.inventory_2_outlined,
              l10n.actionHarvest,
              '/ops/harvest',
            ),
            if (farm.isModuleEnabled('crop_plantation'))
              open(
                Icons.eco,
                l10n.actionPalmHarvest,
                '/ops/palmHarvest',
              ),
            if (farm.isModuleEnabled('crop_plantation'))
              open(Icons.sanitizer_outlined, l10n.actionCropTreatment, '/ops/cropTreatment'),
            if (farm.isModuleEnabled('crop_plantation'))
              open(Icons.local_shipping_outlined, l10n.harvestTruckLoad, '/harvest/load'),
            if (farm.isModuleEnabled('crop_plantation'))
              open(Icons.receipt_long_outlined, l10n.harvestMillTicket, '/harvest/ticket'),
          ]),
        ],
        if (showLivestock) ...[
          _section(context, l10n.fieldOpsLivestockSection, Photos.holstein),
          _grid(context, [
            open(Icons.grass_outlined, l10n.actionFeedLog, '/ops/feed'),
            open(
              Icons.monitor_weight_outlined,
              l10n.actionWeight,
              '/ops/weight',
            ),
            open(
              Icons.medical_services_outlined,
              l10n.actionHealth,
              '/ops/health',
            ),
            open(
              Icons.vaccines_outlined,
              l10n.alertTitleVaccinationDue,
              '/vaccination-due',
            ),
            open(
              Icons.local_shipping_outlined,
              l10n.tripsTitle,
              '/trips',
            ),
            open(
              Icons.local_drink_outlined,
              l10n.actionLivestockOutput,
              '/ops/output',
            ),
            open(
              Icons.exposure_outlined,
              l10n.actionBirthDeath,
              '/ops/birthDeath',
            ),
            open(Icons.swap_horiz, l10n.actionMovement, '/ops/movement'),
            open(Icons.compost_outlined, l10n.actionManure, '/ops/manure'),
            open(Icons.propane_tank_outlined, l10n.actionDigesterFeed, '/ops/digesterFeed'),
            open(Icons.local_fire_department_outlined, l10n.actionGasLog, '/ops/gasLog'),
          ], tone: Tone.warning),
        ],
        if (showAquaculture) ...[
          _section(context, l10n.aquaTitle, Photos.fishPonds),
          _grid(context, [
            open(Icons.waves_outlined, l10n.aquaTitle, '/aquaculture'),
          ], tone: Tone.info),
        ],
        _section(context, l10n.fieldOpsResourceSection, Photos.fields),
        _grid(context, [
          if (fieldOps && farm!.hasScope('field_ops'))
            open(
              Icons.engineering_outlined,
              l10n.contractorJobsTitle,
              '/ops/contractor-jobs',
            ),
          if ((farm?.isModuleEnabled('commerce_b2b') ?? false) && farm!.hasScope('commerce'))
            open(Icons.handshake_outlined, l10n.handoverTitle, '/ops/handover'),
          if (fieldOps && farm!.hasScope('equipment')) ...[
            open(
              Icons.agriculture_outlined,
              l10n.actionEquipment,
              '/equipment',
            ),
            open(
              Icons.bolt_outlined,
              l10n.backupPowerTitle,
              '/backup-power',
            ),
          ],
          if (farm?.isModuleEnabled('inventory') ?? false) ...[
            open(Icons.warehouse_outlined, l10n.actionStockLookup, '/stock'),
            if (farm!.hasScope('inventory'))
              open(Icons.output_outlined, l10n.actionConsumption, '/stock/use'),
          ],
          (
            Icons.fact_check_outlined,
            l10n.actionInspection,
            fieldOps
                ? () => context.push('/report?kind=inspection')
                : notifyComingSoon,
          ),
          (
            Icons.report_problem_outlined,
            l10n.actionIssueReport,
            fieldOps
                ? () => context.push('/report?kind=report')
                : notifyComingSoon,
          ),
          if (fieldOps)
            open(Icons.history_outlined, l10n.reportsTitle, '/reports'),
        ], tone: Tone.info),
        if (farm != null && farm.isSupervisorOrAbove) ...[
          _section(context, l10n.supervisorToolsTitle, Photos.tractor),
          _grid(context, [
            if (fieldOps && farm.hasScope('field_ops'))
              open(
                Icons.add_task_outlined,
                l10n.supervisorToolsCreateWorkOrder,
                '/work-order/new',
              ),
            if (farm.isModuleEnabled('crop_plantation') &&
                farm.hasScope('crop'))
              open(
                Icons.science_outlined,
                l10n.supervisorToolsSoilTest,
                '/ops/soil-test',
              ),
            if (farm.isManagerOrAbove && farm.hasScope('water'))
              open(
                Icons.water_outlined,
                l10n.supervisorToolsLineAttributes,
                '/ops/line-attributes',
              ),
            if (farm.isManagerOrAbove && farm.hasScope('water'))
              open(
                Icons.bolt_outlined,
                l10n.supervisorToolsPowerLimits,
                '/ops/power-limits',
              ),
            if (farm.isModuleEnabled('inventory') &&
                farm.hasScope('inventory'))
              open(
                Icons.bookmark_add_outlined,
                l10n.supervisorToolsMaterialRequest,
                '/stock/request',
              ),
            if ([
              'inventory',
              'crop',
              'livestock',
              'post_production',
              'fertilizer',
            ].any(farm.hasScope))
              open(
                Icons.swap_horiz,
                l10n.supervisorToolsInternalTransfer,
                '/ops/internal-transfer',
              ),
          ], tone: Tone.brand),
        ],
      ],
    );
  }

  Widget _section(BuildContext context, String title, String photo) => Padding(
    padding: const EdgeInsets.only(top: 10, bottom: AppSpace.gap),
    child: Container(
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(AppRadius.card),
        border: Border.all(color: context.colors.border),
      ),
      child: PhotoBanner(
        photo: photo,
        radius: BorderRadius.circular(AppRadius.card - 1),
        top: .25,
        bottom: .85,
        child: Container(
          constraints: const BoxConstraints(
            minHeight: 84,
            minWidth: double.infinity,
          ),
          alignment: AlignmentDirectional.bottomStart,
          padding: const EdgeInsets.all(14),
          child: Text(
            title,
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(color: context.colors.onDark),
          ),
        ),
      ),
    ),
  );

  /// Two tiles to a row, one with large text. Rows take the height of their content.
  Widget _grid(
    BuildContext context,
    List<_Action> actions, {
    Tone tone = Tone.ok,
  }) {
    final perRow = MediaQuery.textScalerOf(context).scale(1) > 1.4 ? 1 : 2;
    Widget tile(_Action a) =>
        ActionTile(icon: a.$1, label: a.$2, onTap: a.$3, tone: tone);
    return Column(
      children: [
        for (var i = 0; i < actions.length; i += perRow)
          IntrinsicHeight(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (var j = i; j < i + perRow; j++) ...[
                  if (j > i) const SizedBox(width: AppSpace.gap),
                  Expanded(
                    child: j < actions.length
                        ? tile(actions[j])
                        : const SizedBox(),
                  ),
                ],
              ],
            ),
          ),
      ],
    );
  }
}
