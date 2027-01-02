import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../widgets/ui/bumi_glove_mode_tile.dart';
import '../../core/db/local_database.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/data_as_of.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/discard_dialog.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/status_chip.dart';
import '../../core/theme/theme_mode_provider.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_lang_toggle.dart';
import '../../widgets/ui/bumi_sync_banner.dart';
import '../auth/offline_pin_tile.dart';
import '../notifications/push_widgets.dart';
import '../farm_context/farm_compare_screen.dart';
import '../farm_context/farm_context_provider.dart';
import '../farm_context/role_label.dart';
import '../field_coach/drills/drill_data.dart';
import '../field_coach/drills/drill_engine.dart';
import '../field_coach/drills/drill_progress_store.dart';
import '../shell/mobile_shell.dart';
import '../work/conflict_compare.dart';
import '../work/field_work_controller.dart';
import 'display_name_card.dart';
import '../livestock/parasite_control_cue.dart';

/// Dedicated Profile, Sync Queue & Offline Status screen (Tab 4).
class ProfileScreen extends ConsumerWidget {
  const ProfileScreen({super.key});

  String _recordLabel(AppLocalizations l10n, String type) => switch (type) {
    'work_order_start' => l10n.syncItemStart,
    'work_order_checklist' => l10n.syncItemChecklist,
    'work_order_complete' => l10n.syncItemComplete,
    'field_report' => l10n.syncItemReport,
    'fire_patrol' || 'fire_finish' => l10n.firePatrol,
    'fire_stop' => l10n.fireStop,
    'field_reading' => l10n.actionDailyReading,
    'irrigation_event' => l10n.actionActualIrrigation,
    'irrigation_plan' => l10n.actionIrrigationPlan,
    'crop_observation' => l10n.actionScouting,
    'harvest_report' => l10n.actionHarvest,
    'palm_harvest' => l10n.actionPalmHarvest,
    'livestock_event' => l10n.fieldOpsLivestockSection,
    'livestock_head_event' => l10n.syncItemHeadEvent,
    'livestock_birth' => l10n.syncItemBirth,
    'equipment_log' => l10n.actionEquipment,
    'digester_feed' => l10n.actionDigesterFeed,
    'gas_log' => l10n.actionGasLog,
    'crop_treatment' => l10n.actionCropTreatment,
    consumptionType => l10n.actionConsumption,
    goodsReceiptType => l10n.receiptTitle,
    handoverReceiptType => l10n.handoverTitle,
    stockCountType => l10n.countTitle,
    workOrderCreateType => l10n.syncItemWorkOrderCreate,
    soilTestType => l10n.syncItemSoilTest,
    lineAttributeType => l10n.syncItemLineAttribute,
    powerLimitType => l10n.syncItemPowerLimit,
    powerLoadType => l10n.syncItemPowerLoad,
    reservationType => l10n.syncItemReservation,
    internalTransferType => l10n.syncItemInternalTransfer,
    'aqua_reading' => l10n.syncItemAquaReading,
    'aqua_prep_log' => l10n.syncItemAquaPrepLog,
    'aqua_event' => l10n.syncItemAquaEvent,
    'contractor_progress' => l10n.contractorProgressRecord,
    parasiteAckType => l10n.syncItemParasiteAck,
    'truck_load' || 'mill_ticket' => l10n.harvestMillTicket,
    fieldDrillSharingType => l10n.syncItemDrillSharing,
    fieldDrillBadgesType => l10n.syncItemDrillBadges,
    gateCheckInType => l10n.syncItemGateCheckIn,
    _ => type,
  };

  String _reason(AppLocalizations l10n, SyncRecord r) {
    final detail = (r.conflictDetail ?? '').replaceFirst(
      RegExp(r'^\[\w+\] '),
      '',
    );
    return detail == stockUnconfirmed ? l10n.stockUnconfirmed : detail;
  }

  String _lastSyncText(
    BuildContext context,
    AppLocalizations l10n,
    DateTime? at,
  ) {
    if (at == null) return l10n.syncNeverSynced;
    final local = at.toLocal();
    final time = MaterialLocalizations.of(context).formatTimeOfDay(
      TimeOfDay.fromDateTime(local),
      alwaysUse24HourFormat: true,
    );
    return l10n.syncLastSynced(time);
  }

  void _compare(
    BuildContext context,
    AppLocalizations l10n,
    SyncRecord r,
    FieldWorkState work,
  ) {
    Widget section(String title, List<(String, String)> rows) => Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
        if (rows.isEmpty) Text(l10n.compareNothing),
        for (final (label, value) in rows) Text('$label: $value'),
        const SizedBox(height: 12),
      ],
    );
    showDialog<void>(
      context: context,
      builder: (dialog) => AppDialog(
        title: _recordLabel(l10n, r.recordType),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            section(l10n.compareSent, sentRows(l10n, r, work)),
            section(l10n.compareServer, serverRows(l10n, r, work)),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialog).pop(),
            child: Text(l10n.commonClose),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final controller = ref.read(fieldWorkProvider.notifier);
    final farm = state.activeFarm;
    final conflicts = work.records
        .where((r) => r.syncStatus == 'conflict')
        .toList();
    final pending = work.records
        .where((r) => r.syncStatus != 'conflict')
        .toList();
    final photos = work.attachments;
    final shortUser = state.userId == null
        ? '—'
        : state.userId!.length > 12
        ? '${state.userId!.substring(0, 8)}…'
        : state.userId!;

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        PageTitle(l10n.profileTitle),
        DisplayNameCard(name: state.displayName, online: state.isOnline),
        const SizedBox(height: 8),
        SectionHeader(l10n.profileSyncSection),
        BumiCard(
          accentColor: state.conflictCount > 0 || state.authRefreshRequired
              ? context.colors.critical
              : state.queuedCount > 0
              ? context.colors.warning
              : context.colors.ok,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 8,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  BumiSyncBanner(
                    isOnline: state.isOnline,
                    queuedCount: state.queuedCount,
                    conflictCount: state.conflictCount,
                    authRequired: state.authRefreshRequired,
                    syncFailed: state.syncFailed,
                    lastSyncedAt: state.lastSyncedAt,
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                _lastSyncText(context, l10n, state.lastSyncedAt),
                style: TextStyle(color: context.colors.secondary, fontSize: 13),
              ),
              DataAsOf(state.dataAsOf),
              if (state.othersCount > 0)
                Text(
                  l10n.othersUnsent(state.othersCount),
                  style: TextStyle(color: context.colors.secondary, fontSize: 13),
                ),
              const SizedBox(height: 12),
              Row(
                children: [
                  Expanded(
                    child: _MetricBox(
                      label: l10n.homePendingQueue,
                      value: '${pending.length}',
                      tone: pending.isNotEmpty ? Tone.warning : Tone.ok,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _MetricBox(
                      label: l10n.homeConflicts,
                      value: '${conflicts.length}',
                      tone: conflicts.isNotEmpty ? Tone.critical : Tone.ok,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _MetricBox(
                      label: l10n.profilePendingPhotos,
                      value: '${photos.length}',
                      tone: photos.isNotEmpty ? Tone.warning : Tone.ok,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              PrimaryButton(
                label: l10n.syncNowButton,
                icon: Icons.sync,
                onPressed: controller.sync,
              ),
            ],
          ),
        ),
        if (conflicts.isNotEmpty) ...[
          Text(
            l10n.syncQueueConflictsSection,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 8),
          for (final r in conflicts)
            BumiCard(
              accentColor: context.colors.critical,
              onTap: () => _compare(context, l10n, r, work),
              padding: const EdgeInsets.all(14),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          _recordLabel(l10n, r.recordType),
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                        const SizedBox(height: 2),
                        Text(
                          _reason(l10n, r),
                          style: TextStyle(color: context.colors.secondary),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(width: 8),
                  SecondaryButton(
                    label: l10n.syncDiscard,
                    danger: true,
                    onPressed: () async {
                      if (await confirmDiscard(context, kind: _recordLabel(l10n, r.recordType), at: r.createdAt)) {
                        await controller.discardRecord(r.localId);
                      }
                    },
                  ),
                ],
              ),
            ),
        ],
        if (pending.isNotEmpty) ...[
          Text(
            l10n.syncQueuePendingSection,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 8),
          for (final r in pending)
            BumiCard(
              accentColor: context.colors.warning,
              padding: const EdgeInsets.all(14),
              child: Row(
                children: [
                  const IconBadge(
                    Icons.cloud_upload_outlined,
                    tone: Tone.warning,
                    size: 40,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          _recordLabel(l10n, r.recordType),
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        Text(
                          r.lastError?.isNotEmpty == true
                              ? r.lastError!
                              : l10n.syncRetryHint,
                          style: TextStyle(
                            color: context.colors.muted,
                            fontSize: 12,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
        ],
        if (photos.isNotEmpty) ...[
          Text(
            l10n.syncQueuePhotosSection,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 8),
          for (final a in photos)
            BumiCard(
              accentColor: a.status == 'rejected'
                  ? context.colors.critical
                  : context.colors.warning,
              padding: const EdgeInsets.all(14),
              child: Row(
                children: [
                  IconBadge(
                    Icons.photo_camera_outlined,
                    tone: a.status == 'rejected' ? Tone.critical : Tone.warning,
                    size: 40,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          l10n.syncItemPhoto,
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        const SizedBox(height: 2),
                        StatusChip(
                          label: a.status == 'rejected'
                              ? l10n.photoRejectedBadge
                              : l10n.photoUploadingBadge,
                          tone: a.status == 'rejected'
                              ? Tone.critical
                              : Tone.warning,
                        ),
                        if (a.status == 'rejected' && a.lastError?.isNotEmpty == true) ...[
                          const SizedBox(height: 4),
                          Text(
                            switch (a.lastError!) {
                              'ACCESS_DENIED' => l10n.photoErrAccessDenied,
                              'file missing on device' => l10n.photoErrFileMissing,
                              final other => other,
                            },
                            style: TextStyle(
                              color: context.colors.secondary,
                              fontSize: 12,
                            ),
                          ),
                        ],
                        if (a.byteSize > 0)
                          Text(
                            l10n.fileSizeKb((a.byteSize / 1024).ceil()),
                            style: TextStyle(
                              color: context.colors.muted,
                              fontSize: 12,
                            ),
                          ),
                      ],
                    ),
                  ),
                  if (a.status == 'rejected') ...[
                    const SizedBox(width: 8),
                    SecondaryButton(
                      label: l10n.syncDiscard,
                      danger: true,
                      onPressed: () async {
                        if (await confirmDiscard(context, kind: l10n.discardPhoto, at: a.createdAt)) {
                          await controller.discardAttachment(a);
                        }
                      },
                    ),
                  ],
                ],
              ),
            ),
        ],
        SectionHeader(l10n.profileAccountSection),
        BumiCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const IconBadge(Icons.person_outline, tone: Tone.brand),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          farm?.name ?? l10n.farmNoAccess,
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                        if (farm != null)
                          Text(
                            farm.code,
                            style: TextStyle(
                              color: context.colors.muted,
                              fontSize: 12,
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                runSpacing: 6,
                children: [
                  if (farm != null)
                    StatusChip(
                      label: roleLabel(l10n, farm.role),
                      tone: Tone.brand,
                      icon: Icons.verified_user_outlined,
                    ),
                  StatusChip(
                    label: state.isOfflineUnlocked
                        ? l10n.profileShiftOfflineBadge
                        : l10n.profileShiftOnlineBadge,
                    tone: state.isOfflineUnlocked ? Tone.warning : Tone.ok,
                  ),
                ],
              ),
              const SizedBox(height: 10),
              Text(
                '${l10n.profileUserId}: $shortUser',
                style: TextStyle(color: context.colors.muted, fontSize: 12),
              ),
              if (state.farms.length > 1) ...[
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 12),
                  child: Divider(),
                ),
                Text(
                  l10n.farmSwitcherTitle,
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                    color: context.colors.muted,
                  ),
                ),
                const SizedBox(height: 6),
                for (final f in state.farms)
                  InkWell(
                    borderRadius: BorderRadius.circular(10),
                    onTap: () => ref
                        .read(sessionControllerProvider.notifier)
                        .selectFarm(f.id),
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(minHeight: 48),
                      child: Row(
                        children: [
                          Icon(
                            f.id == farm?.id
                                ? Icons.radio_button_checked
                                : Icons.radio_button_off,
                            color: f.id == farm?.id
                                ? context.colors.brand
                                : context.colors.muted,
                            size: 20,
                          ),
                          const SizedBox(width: 10),
                          Expanded(child: Text(f.name)),
                        ],
                      ),
                    ),
                  ),
              ],
            ],
          ),
        ),
        if (canCompareFarms(state))
          BumiCard(
            onTap: () => context.push('/farms/compare'),
            child: Row(
              children: [
                const IconBadge(Icons.compare_arrows, tone: Tone.brand),
                const SizedBox(width: 12),
                Expanded(child: Text(l10n.compareFarmsTitle)),
                const Icon(Icons.chevron_right),
              ],
            ),
          ),
        SectionHeader(l10n.profilePreferencesSection),
        BumiCard(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
          child: Row(
            children: [
              Icon(Icons.language, color: context.colors.sage),
              const SizedBox(width: 12),
              Expanded(
                child: Text(
                  l10n.profileLanguageLabel,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
              ),
              BumiLangToggle(
                locale: state.locale,
                onToggle: () =>
                    ref.read(sessionControllerProvider.notifier).toggleLocale(),
              ),
            ],
          ),
        ),
        const BumiCard(child: PushTile()),
        BumiCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Icon(Icons.dark_mode_outlined, color: context.colors.sage),
                  const SizedBox(width: 12),
                  Text(
                    l10n.themeLabel,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ],
              ),
              const SizedBox(height: 10),
              SegmentedButton<ThemeMode>(
                showSelectedIcon: false,
                segments: [
                  ButtonSegment(
                    value: ThemeMode.system,
                    label: Text(l10n.themeSystem),
                  ),
                  ButtonSegment(
                    value: ThemeMode.light,
                    label: Text(l10n.themeLight),
                  ),
                  ButtonSegment(
                    value: ThemeMode.dark,
                    label: Text(l10n.themeDark),
                  ),
                ],
                selected: {ref.watch(themeModeProvider)},
                onSelectionChanged: (picked) =>
                    ref.read(themeModeProvider.notifier).set(picked.first),
              ),
            ],
          ),
        ),
        SectionHeader(l10n.profileOfflineStorageSection),
        BumiCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Expanded(
                    child: _MetricBox(
                      label: l10n.profileCachedZones,
                      value: '${work.zones.length}',
                      tone: Tone.info,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _MetricBox(
                      label: l10n.profileCachedTasks,
                      value: '${work.orders.length}',
                      tone: Tone.brand,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  Expanded(
                    child: _MetricBox(
                      label: l10n.profileCachedStock,
                      value: '${work.stock.length}',
                      tone: Tone.neutral,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: _MetricBox(
                      label: l10n.profileCachedEquipment,
                      value: '${work.equipment.length}',
                      tone: Tone.neutral,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              const OfflinePinTile(),
              const BumiGloveModeTile(),
              TextButton.icon(
                onPressed: () => context.push('/switch-person'),
                icon: const Icon(Icons.switch_account_outlined),
                label: Text(l10n.switchPersonTitle),
              ),
            ],
          ),
        ),
        const SizedBox(height: 8),
        BumiCard(
          onTap: () => context.push('/care-guide'),
          child: Row(
            children: [
              Icon(Icons.menu_book_outlined, color: context.colors.brand),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      l10n.profileCareGuideTitle,
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                    Text(
                      l10n.profileCareGuideSubtitle,
                      style: TextStyle(color: context.colors.muted, fontSize: 12),
                    ),
                  ],
                ),
              ),
              Icon(Icons.chevron_right, color: context.colors.muted),
            ],
          ),
        ),
        const SizedBox(height: 8),
        Builder(
          builder: (context) {
            final drills = getFieldDrills(l10n)
                .where((d) => d.pack == DrillPack.core)
                .toList();
            final progress = ref.watch(drillProgressProvider);
            final earned = countEarnedBadges(
              progress,
              drills.map((d) => d.id),
            );
            return BumiCard(
              onTap: () => context.push('/field-drills'),
              child: Row(
                children: [
                  Icon(
                    Icons.workspace_premium_outlined,
                    color: context.colors.brand,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          l10n.fdProfileTileTitle,
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        Text(
                          l10n.fdProfileTileSubtitle,
                          style: TextStyle(
                            color: context.colors.muted,
                            fontSize: 12,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Text(
                    l10n.fdProfileBadgeCount(earned, drills.length),
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                      color: context.colors.brand,
                      fontFeatures: BumiTheme.tabularFigures,
                    ),
                  ),
                  const SizedBox(width: 6),
                  Icon(Icons.chevron_right, color: context.colors.muted),
                ],
              ),
            );
          },
        ),
        const SizedBox(height: 8),
        SecondaryButton(
          label: l10n.logoutMenu,
          icon: Icons.logout,
          danger: true,
          onPressed: () => confirmAndSignOut(context, ref),
        ),
        const SizedBox(height: AppSpace.screen),
      ],
    );
  }
}

class _MetricBox extends StatelessWidget {
  const _MetricBox({
    required this.label,
    required this.value,
    required this.tone,
  });

  final String label;
  final String value;
  final Tone tone;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
    decoration: BoxDecoration(
      color: context.colors.subtle,
      borderRadius: BorderRadius.circular(10),
      border: Border.all(color: context.colors.border),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          value,
          style: Theme.of(
            context,
          ).textTheme.titleLarge?.copyWith(color: tone.textColor(context)),
        ),
        const SizedBox(height: 2),
        Text(
          label,
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(color: context.colors.secondary, fontSize: 12),
        ),
      ],
    ),
  );
}
