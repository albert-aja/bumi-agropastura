import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/fire_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/data_as_of.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/kpi_card.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_quick_action_button.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../alerts/alert_summary_card.dart';
import '../care/care_cue.dart';
import '../care/care_cue_banner.dart';
import '../farm_context/farm_context_provider.dart';
import '../farm_context/role_label.dart';
import '../fire/fire_card.dart';
import '../fire/fire_screen.dart';
import '../livestock/parasite_today_section.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';
import '../work/work_models.dart';
import 'morning_briefing_formatter.dart';
import 'today_logic.dart';
import 'today_sections.dart';
import 'weather_strip.dart';

class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  void _openZoneActions(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> zone, {
    required bool canCrop,
    required int alertCount,
  }) {
    final id = zone['id'] as String?;
    final name = '${zone['name'] ?? zone['code'] ?? ''}';
    final code = zone['code'] as String?;
    final crop = zone['cropCode'] as String?;
    showBumiSheet<void>(
      context,
      builder: (sheet) => BumiBottomSheet(
        title: name,
        subtitle: [
          ?code,
          if (crop != null) formatEnumLabel(l10n, crop),
          l10n.homeZoneOpenAlerts(alertCount),
        ].join(' · '),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (canCrop && id != null) ...[
              PrimaryButton(
                label: l10n.actionDailyReading,
                icon: Icons.water_drop_outlined,
                onPressed: () {
                  Navigator.of(sheet).pop();
                  context.push('/ops/reading?zoneId=$id');
                },
              ),
              const SizedBox(height: 8),
              SecondaryButton(
                label: l10n.actionActualIrrigation,
                icon: Icons.opacity_outlined,
                onPressed: () {
                  Navigator.of(sheet).pop();
                  context.push('/ops/irrigation?zoneId=$id');
                },
              ),
              const SizedBox(height: 8),
            ],
            SecondaryButton(
              label: l10n.homeViewOnMap,
              icon: Icons.map_outlined,
              onPressed: () {
                Navigator.of(sheet).pop();
                context.go('/map');
              },
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final farm = state.activeFarm;

    if (farm == null) {
      return EmptyState(icon: Icons.lock_outline, message: l10n.farmNoAccess);
    }

    final showCrop =
        (farm.isModuleEnabled('crop_plantation') ||
            farm.isModuleEnabled('horticulture_hydroponics')) &&
        farm.hasScope('crop');
    final fieldOps = farm.isModuleEnabled('field_ops');
    final mine = myWork(work.orders, state.userId, DateTime.now());
    final serviceDue = farm.hasScope('equipment') && fieldOps
        ? dueEquipmentServices(work.equipment, DateTime.now())
        : const <Map<String, Object?>>[];
    const side = EdgeInsets.symmetric(horizontal: AppSpace.screen);

    final today = farmLocalDate(DateTime.now(), farm.timezone);
    final waterZones = showCrop && farm.hasScope('water')
        ? assignedZones(work.zones, work.orders, state.userId)
        : const <Map<String, Object?>>[];
    final herds = farm.isModuleEnabled('livestock') && farm.hasScope('livestock')
        ? work.groups
        : const <Map<String, Object?>>[];
    final entries = [...work.records, ...work.sent];

    final quickActions =
        <({IconData icon, String label, Tone tone, VoidCallback onTap})>[
          if (showCrop) ...[
            (
              icon: Icons.water_drop_outlined,
              label: l10n.actionDailyReading,
              tone: Tone.ok,
              onTap: () => context.push('/ops/reading'),
            ),
            (
              icon: Icons.opacity_outlined,
              label: l10n.actionActualIrrigation,
              tone: Tone.info,
              onTap: () => context.push('/ops/irrigation'),
            ),
          ],
          if (fieldOps)
            (
              icon: Icons.report_problem_outlined,
              label: l10n.actionIssueReport,
              tone: Tone.warning,
              onTap: () => context.push('/report?kind=report'),
            ),
          (
            icon: Icons.sensors,
            label: l10n.actionSensors,
            tone: Tone.info,
            onTap: () => context.push('/sensors'),
          ),
          (
            icon: Icons.qr_code_scanner,
            label: l10n.actionScan,
            tone: Tone.brand,
            onTap: () => context.push('/scan'),
          ),
          (
            icon: Icons.apps_rounded,
            label: l10n.homeAllTools,
            tone: Tone.neutral,
            onTap: () => context.push('/field-ops'),
          ),
        ];

    Future<void> copyBriefing() async {
      final text = formatMorningBriefing(
        l10n,
        briefingInput(farm: farm, session: state, work: work, now: DateTime.now()),
      );
      final messenger = ScaffoldMessenger.of(context);
      var message = l10n.briefingCopied;
      try {
        await Clipboard.setData(ClipboardData(text: text));
      } on PlatformException {
        message = l10n.briefingCopyFailed;
      }
      messenger.showSnackBar(SnackBar(content: Text(message)));
    }

    final quickPerRow = MediaQuery.textScalerOf(context).scale(1) > 1.35
        ? 1
        : 2;

    return ListView(
      padding: const EdgeInsets.only(bottom: AppSpace.section),
      physics: const ClampingScrollPhysics(),
      children: [
        Stack(
          children: [
            Positioned(
              top: 0,
              left: 0,
              right: 0,
              bottom: 58,
              child: PhotoBanner(
                photo: Photos.paddy,
                alignment: Alignment.bottomCenter,
                top: .65,
                bottom: .82,
                radius: const BorderRadius.vertical(
                  bottom: Radius.circular(28),
                ),
                child: const SizedBox.expand(),
              ),
            ),
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SizedBox(height: MediaQuery.paddingOf(context).top + 12),
                if (state.authRefreshRequired)
                  Padding(
                    padding: side,
                    child: ErrorBanner(
                      message: l10n.homeAuthPauseBanner,
                      tone: Tone.warning,
                      icon: Icons.lock_clock,
                    ),
                  ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(
                    AppSpace.screen,
                    8,
                    AppSpace.screen,
                    18,
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        MaterialLocalizations.of(
                          context,
                        ).formatFullDate(DateTime.now()),
                        style: TextStyle(
                          color: context.colors.onSide,
                          fontSize: 13,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Text(
                        l10n.homeGreeting,
                        style: Theme.of(context).textTheme.headlineMedium
                            ?.copyWith(
                              color: context.colors.onDark,
                              fontWeight: FontWeight.w700,
                            ),
                      ),
                      const SizedBox(height: 10),
                      Wrap(
                        spacing: 8,
                        runSpacing: 6,
                        children: [
                          StatusChip(
                            label: roleLabel(l10n, farm.role),
                            tone: Tone.ok,
                            icon: Icons.verified_user_outlined,
                          ),
                          StatusChip(
                            label: l10n.homeWeatherNotRecorded,
                            tone: Tone.neutral,
                            icon: Icons.wb_cloudy_outlined,
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: side,
                  child: KpiCard(
                    items: [
                      (
                        label: l10n.homePendingQueue,
                        value: state.queuedCount,
                        tone: state.queuedCount > 0 ? Tone.warning : Tone.ok,
                        icon: Icons.cloud_upload_outlined,
                      ),
                      (
                        label: l10n.homeConflicts,
                        value: state.conflictCount,
                        tone: state.conflictCount > 0 ? Tone.critical : Tone.ok,
                        icon: Icons.sync_problem,
                      ),
                      (
                        label: l10n.homeOpenAlerts,
                        value: state.alerts.length,
                        tone: state.alerts.isNotEmpty ? Tone.warning : Tone.ok,
                        icon: Icons.notifications_none,
                      ),
                      (
                        label: l10n.homeZonesCount,
                        value: state.zonesCount,
                        tone: Tone.info,
                        icon: Icons.grid_view,
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ],
        ),
        Padding(
          padding: side,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              DataAsOf(state.dataAsOf),
              if (state.weather case final weather?
                  when weather.farmId == farm.id) ...[
                SectionHeader(l10n.weatherTitle),
                WeatherStrip(cache: weather, timezone: farm.timezone),
              ],
              if (farm.isModuleEnabled('field_ops')) ...[
                SectionHeader(l10n.fireTitle),
                FireCard(
                  summary: ref.watch(fieldWorkProvider.select((s) => s.fire)),
                  onTap: () => Navigator.of(context).push(
                    MaterialPageRoute<void>(builder: (_) => const FireScreen()),
                  ),
                ),
              ],
              SectionHeader(
                l10n.myWorkTitle,
                actionLabel: l10n.seeAll,
                onAction: () => context.push('/tasks'),
              ),
              if (mine.isEmpty && serviceDue.isEmpty)
                AppCard(child: Text(l10n.myWorkEmpty)),
              ...mine.map(WorkOrderTile.new),
              ...serviceDue.map(
                (unit) => EquipmentServiceReminderTile(
                  unit: unit,
                  onTap: () => context.push('/equipment'),
                ),
              ),
              if (herds.isNotEmpty && work.careCases.isNotEmpty)
                NeedsCareTodaySection(careCases: work.careCases),
              if (herds.isNotEmpty && work.parasiteCues.isNotEmpty)
                ParasiteTodaySection(farmId: farm.id, cues: work.parasiteCues, records: work.records),
              CareTodaySection(
                cues: activeCues(
                  work.careCues,
                  DateTime.now(),
                  serverAsOf: work.careCuesAt,
                  fetchedAt: work.careCuesFetchedAt,
                ),
                asOf: work.careCuesAt,
                spray: work.sprayInfo,
              ),
              if (waterZones.isNotEmpty)
                WaterAdviceSection(zones: waterZones, advice: work.waterAdvice),
              if (waterZones.isNotEmpty || herds.isNotEmpty)
                StillMissingSection(
                  zones: zonesMissingReading(
                    zones: waterZones,
                    advice: work.waterAdvice,
                    records: entries,
                    today: today,
                  ),
                  herds: herdsMissingFeeding(
                    groups: herds,
                    fed: work.herdFed,
                    records: entries,
                    today: today,
                    timezone: farm.timezone,
                  ),
                ),
              SectionHeader(l10n.homeQuickCapture),
              for (var i = 0; i < quickActions.length; i += quickPerRow)
                IntrinsicHeight(
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      for (var j = i; j < i + quickPerRow; j++) ...[
                        if (j > i) const SizedBox(width: AppSpace.gap),
                        Expanded(
                          child: j < quickActions.length
                              ? BumiQuickActionButton(
                                  icon: quickActions[j].icon,
                                  label: quickActions[j].label,
                                  tone: quickActions[j].tone,
                                  onTap: quickActions[j].onTap,
                                )
                              : const SizedBox.shrink(),
                        ),
                      ],
                    ],
                  ),
                ),
              const SizedBox(height: AppSpace.gap),
              SecondaryButton(
                label: l10n.briefingCopy,
                icon: Icons.copy_outlined,
                onPressed: copyBriefing,
              ),
              if (work.zones.isNotEmpty) ...[
                SectionHeader(
                  l10n.homeAssignedZones,
                  actionLabel: l10n.homeViewOnMap,
                  onAction: () => context.go('/map'),
                ),
                SizedBox(
                  height: 132,
                  child: ListView.separated(
                    scrollDirection: Axis.horizontal,
                    itemCount: work.zones.length,
                    separatorBuilder: (_, _) => const SizedBox(width: 10),
                    itemBuilder: (_, idx) {
                      final z = work.zones[idx];
                      final zid = z['id'] as String?;
                      final zAlerts = state.alerts
                          .where((a) => a.zoneId == zid)
                          .toList();
                      final hasCritical = zAlerts.any(
                        (a) => a.severity == 'CRITICAL',
                      );
                      final hasWarning = zAlerts.any(
                        (a) => a.severity == 'WARNING',
                      );
                      final (statusTone, statusLabel) = hasCritical
                          ? (Tone.critical, l10n.homeZoneCritical)
                          : hasWarning
                          ? (Tone.warning, l10n.homeZoneAttention)
                          : (Tone.ok, l10n.homeZoneHealthy);
                      return SizedBox(
                        width: 196,
                        child: BumiCard(
                          margin: EdgeInsets.zero,
                          accentColor: statusTone.color(context),
                          padding: const EdgeInsets.all(12),
                          onTap: () => _openZoneActions(
                            context,
                            l10n,
                            z,
                            canCrop: showCrop,
                            alertCount: zAlerts.length,
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisAlignment: MainAxisAlignment.spaceBetween,
                            children: [
                              Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  BumiStatusBadge(
                                    label: statusLabel,
                                    tone: statusTone,
                                    showDot: true,
                                  ),
                                  const SizedBox(height: 8),
                                  Text(
                                    '${z['name'] ?? z['code'] ?? ''}',
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: Theme.of(
                                      context,
                                    ).textTheme.titleSmall,
                                  ),
                                  if (z['code'] != null)
                                    Text(
                                      '${z['code']}',
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: TextStyle(
                                        color: context.colors.muted,
                                        fontSize: 12,
                                      ),
                                    ),
                                ],
                              ),
                              Text(
                                l10n.homeZoneOpenAlerts(zAlerts.length),
                                style: TextStyle(
                                  color: context.colors.secondary,
                                  fontSize: 12,
                                ),
                              ),
                            ],
                          ),
                        ),
                      );
                    },
                  ),
                ),
                const SizedBox(height: 4),
              ],
              SectionHeader(
                l10n.homeRecentAlerts,
                actionLabel: l10n.seeAll,
                onAction: () => context.go('/alerts'),
              ),
              if (state.alerts.isEmpty)
                AppCard(child: Text(l10n.homeNoAlerts))
              else
                ...state.alerts
                    .take(3)
                    .map(
                      (a) => AlertSummaryCard(
                        a,
                        onTap: () => context.go('/alerts'),
                      ),
                    ),
            ],
          ),
        ),
      ],
    );
  }
}
