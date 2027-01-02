import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/db/local_database.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/discard_dialog.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_sync_banner.dart';
import '../tasks/create_work_order_screen.dart';
import '../ops/ops_forms.dart';
import '../ops/ops_screen.dart';
import '../farm_context/farm_context_provider.dart';
import '../home/today_logic.dart';
import 'conflict_compare.dart';
import 'field_work_controller.dart';
import '../livestock/parasite_control_cue.dart';

/// The form and filled-in answers that send a refused entry again; null when no form can.
({OpsAction action, Map<String, String> initial})? resendTarget(SyncRecord r) {
  final body = r.payload['body'] is Map ? Map<String, Object?>.from(r.payload['body']! as Map) : const <String, Object?>{};
  final isLivestock = r.recordType == 'livestock_event';
  final isVaccinationPath = isLivestock && r.payload['path'] == '/livestock/vaccinations';
  final eventType = isVaccinationPath ? 'vaccination' : (body['type'] as String?);
  final action = isLivestock
      ? switch (eventType) {
          'birth' || 'mortality' => OpsAction.birthDeath,
          'weighing' || 'weight' => OpsAction.weight,
          'output' => OpsAction.output,
          'movement' => OpsAction.movement,
          'health' || 'treatment' || 'vaccination' => OpsAction.health,
          _ => OpsAction.feed,
        }
      : switch (r.recordType) {
          'field_reading' => OpsAction.reading,
          'irrigation_event' => OpsAction.irrigation,
          'irrigation_plan' => OpsAction.irrigationPlan,
          'crop_observation' => OpsAction.scouting,
          'crop_treatment' => OpsAction.cropTreatment,
          'harvest_report' => OpsAction.harvest,
          'palm_harvest' => OpsAction.palmHarvest,
          'livestock_head_event' => OpsAction.headEvent,
          'livestock_birth' => OpsAction.birth,
          _ => null,
        };
  if (action == null) return null;
  final group = r.payload['group'];
  return (
    action: action,
    initial: <String, String>{
      for (final k in const ['zoneId', 'groupId', 'equipmentId', 'blockId', 'lotId'])
        if (body[k] is String && (body[k]! as String).isNotEmpty) k: body[k]! as String,
      // a herd event names its herd in the queue group, not in the body
      if (isLivestock) ...{
        if (group is String && group.isNotEmpty) 'groupId': group,
        if (isVaccinationPath) 'type': 'vaccination',
        if (isVaccinationPath && body['vaccine'] != null) 'item': '${body['vaccine']}',
        for (final k in const [
          'type',
          'animalId',
          'head',
          'note',
          'itemId',
          'item',
          'quantity',
          'uom',
          'product',
          'toPenId',
          'disease',
          'dose',
          'batchNo',
          'vaccineExpiresOn',
          'givenOn',
          'givenBy',
          'withdrawalDays',
          'untaggedHeads',
        ])
          if (body[k] != null) k: '${body[k]}',
      },
    },
  );
}

/// Outbound sync queue, conflicts, and photo uploads. The user decides on conflicts.
class SyncSheet extends ConsumerWidget {
  const SyncSheet({super.key});

  String _label(AppLocalizations l10n, String type) => switch (type) {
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
    'truck_load' => l10n.harvestTruckLoad,
    'mill_ticket' => l10n.harvestMillTicket,
    'crop_treatment' => l10n.actionCropTreatment,
    'livestock_event' => l10n.fieldOpsLivestockSection,
    'livestock_head_event' => l10n.syncItemHeadEvent,
    'livestock_birth' => l10n.syncItemBirth,
    'equipment_log' => l10n.actionEquipment,
    'digester_feed' => l10n.actionDigesterFeed,
    'gas_log' => l10n.actionGasLog,
    consumptionType => l10n.actionConsumption,
    goodsReceiptType => l10n.receiptTitle,
    handoverReceiptType => l10n.handoverTitle,
    stockCountType => l10n.countTitle,
    workOrderCreateType => l10n.syncItemWorkOrderCreate,
    fieldDrillSharingType => l10n.syncItemDrillSharing,
    fieldDrillBadgesType => l10n.syncItemDrillBadges,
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
    gateCheckInType => l10n.syncItemGateCheckIn,
    _ => type,
  };

  String _sentLabel(AppLocalizations l10n, SyncRecord r) =>
      r.recordType == 'livestock_event' && (r.payload['body'] as Map?)?['type'] == 'feeding'
      ? l10n.actionFeedLog
      : _label(l10n, r.recordType);

  /// The zone, herd, pond or work order the record was about, when it is cached.
  String? _target(SyncRecord r, FieldWorkState work) {
    final id = r.payload['group'];
    for (final z in work.zones) {
      if (z['id'] == id) return '${z['name'] ?? z['code']}';
    }
    for (final g in work.groups) {
      if (g['id'] == id) return '${g['name']}';
    }
    for (final list in [work.waterUnits, work.aquaCohorts, work.equipment]) {
      for (final e in list) {
        if (e['id'] == id) return '${e['code'] ?? e['name']}';
      }
    }
    return work.order('$id')?.title;
  }

  /// The sync engine prefixes its policy name; localize known codes and network errors.
  String _reason(AppLocalizations l10n, SyncRecord r) {
    final detail = (r.conflictDetail ?? '').replaceFirst(
      RegExp(r'^\[\w+\] '),
      '',
    );
    return _localizeSyncMessage(l10n, detail);
  }

  String _localizePhotoError(AppLocalizations l10n, String raw) => switch (raw) {
    'ACCESS_DENIED' => l10n.photoErrAccessDenied,
    'file missing on device' => l10n.photoErrFileMissing,
    _ => _localizeSyncMessage(l10n, raw),
  };

  String _localizeSyncMessage(AppLocalizations l10n, String raw) {
    if (raw == stockUnconfirmed) return l10n.stockUnconfirmed;
    if (raw == 'error:offline') return l10n.syncErrOffline;
    if (raw == 'error:timeout') return l10n.syncErrTimeout;
    if (raw == 'error:session_expired') return l10n.syncErrSessionExpired;
    final parts = raw.split(': ');
    final code = parts.first.trim();
    final rest = parts.length > 1 ? parts.sublist(1).join(': ').trim() : '';
    final translated = switch (code) {
      'VALIDATION_ERROR' => l10n.apiErrValidation,
      'CONFLICT' => l10n.apiErrConflict,
      'DUPLICATE_CODE' => l10n.apiErrDuplicateCode,
      'INSUFFICIENT_STOCK' => l10n.apiErrInsufficientStock,
      'LOT_HELD' => l10n.apiErrLotHeld,
      'PHI_HOLD_ACTIVE' => l10n.apiErrPhiHold,
      'WITHDRAWAL_HOLD_ACTIVE' => l10n.apiErrWithdrawalHold,
      'INVALID_STATE_TRANSITION' => l10n.apiErrInvalidTransition,
      'EQUIPMENT_RETIRED' => l10n.apiErrEquipmentRetired,
      'INTERNAL_ERROR' => l10n.apiErrInternal,
      _ => null,
    };
    if (translated != null) {
      return rest.isEmpty ? translated : '$translated ($rest)';
    }
    return raw;
  }

  bool _canEditRefused(String recordType) => switch (recordType) {
        workOrderCreateType ||
        'field_reading' ||
        'irrigation_event' ||
        'irrigation_plan' ||
        'crop_observation' ||
        'crop_treatment' ||
        'harvest_report' ||
        'palm_harvest' ||
        'livestock_event' ||
        'livestock_head_event' ||
        'livestock_birth' => true,
        _ => false,
      };

  Future<void> _editAndResend(BuildContext context, AppLocalizations l10n, SyncRecord r) async {
    final body = r.payload['body'] is Map ? Map<String, Object?>.from(r.payload['body']! as Map) : const <String, Object?>{};
    final reason = _reason(l10n, r);
    final nav = Navigator.of(context);
    if (r.recordType == workOrderCreateType) {
      await nav.push(MaterialPageRoute<void>(
        builder: (_) => CreateWorkOrderScreen(
          initialTitle: body['title'] as String?,
          initialDescription: body['description'] as String?,
          initialPriority: body['priority'] as String?,
          initialZoneId: body['zoneId'] as String?,
          replaceLocalId: r.localId,
          refusalReason: reason,
        ),
      ));
      return;
    }
    final target = resendTarget(r);
    if (target == null) return;
    await nav.push(MaterialPageRoute<void>(
      builder: (_) => OpsScreen(
        action: target.action,
        initial: target.initial,
        replaceLocalId: r.localId,
        refusalReason: reason,
      ),
    ));
  }
  /// Side by side: what was sent and what the server holds now.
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
        title: _label(l10n, r.recordType),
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
    final conflicts = work.records
        .where((r) => r.syncStatus == 'conflict')
        .toList();
    final pending = work.records
        .where((r) => r.syncStatus != 'conflict')
        .toList();
    final photos = work.attachments;
    final farm = state.activeFarm;
    final sent = farm == null
        ? const <SyncRecord>[]
        : sentToday(work.sent, farmId: farm.id, timezone: farm.timezone, now: DateTime.now());

    final lastSync = state.lastSyncedAt == null
        ? l10n.syncNeverSynced
        : l10n.syncLastSynced(
            MaterialLocalizations.of(context).formatTimeOfDay(
              TimeOfDay.fromDateTime(state.lastSyncedAt!.toLocal()),
              alwaysUse24HourFormat: true,
            ),
          );

    return ListView(
      shrinkWrap: true,
      padding: const EdgeInsets.fromLTRB(
        AppSpace.screen,
        0,
        AppSpace.screen,
        AppSpace.screen,
      ),
      children: [
        PageTitle(l10n.syncTitle, subtitle: lastSync),
        if (LocalDatabase.lastRecoveryBackupPath != null)
          BumiCard(
            accentColor: context.colors.warning,
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.dbRecoveryTitle,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 4),
                Text(
                  l10n.dbRecoveryBody,
                  style: TextStyle(color: context.colors.secondary),
                ),
                const SizedBox(height: 8),
                Align(
                  alignment: AlignmentDirectional.centerEnd,
                  child: TextButton(
                    onPressed: () {
                      LocalDatabase.clearRecoveryNotice();
                      controller.load();
                    },
                    child: Text(l10n.dbRecoveryDismiss),
                  ),
                ),
              ],
            ),
          ),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: BumiSyncBanner(
            isOnline: state.isOnline,
            queuedCount: state.queuedCount,
            conflictCount: state.conflictCount,
            authRequired: state.authRefreshRequired,
            syncFailed: state.syncFailed,
            lastSyncedAt: state.lastSyncedAt,
          ),
        ),
        const SizedBox(height: AppSpace.gap),
        Text(
          l10n.syncCacheFreshness(lastSync),
          style: TextStyle(color: context.colors.muted, fontSize: 12),
        ),
        const SizedBox(height: AppSpace.gap),
        if (conflicts.isEmpty && pending.isEmpty && photos.isEmpty)
          EmptyState(
            icon: Icons.cloud_done_outlined,
            message: l10n.syncQueueEmpty,
          ),
        if (conflicts.isNotEmpty) ...[
          Padding(
            padding: const EdgeInsets.only(bottom: 6),
            child: Text(
              l10n.syncQueueConflictsSection,
              style: Theme.of(context).textTheme.titleSmall,
            ),
          ),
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
                          _label(l10n, r.recordType),
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        Text(
                          _reason(l10n, r),
                          style: TextStyle(color: context.colors.secondary),
                        ),
                        if (!_canEditRefused(r.recordType))
                          Padding(
                            padding: const EdgeInsets.only(top: 4),
                            child: Text(
                              l10n.syncEditUnsupported,
                              style: TextStyle(color: context.colors.muted, fontSize: 12),
                            ),
                          ),
                      ],
                    ),
                  ),
                  const SizedBox(width: 8),
                  Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: [
                      if (_canEditRefused(r.recordType)) ...[
                        SecondaryButton(
                          label: l10n.syncEditResend,
                          onPressed: () => _editAndResend(context, l10n, r),
                        ),
                        const SizedBox(height: 6),
                      ],
                      SecondaryButton(
                        label: l10n.syncDiscard,
                        danger: true,
                        onPressed: () async {
                          if (await confirmDiscard(context, kind: _label(l10n, r.recordType), at: r.createdAt)) {
                            await controller.discardRecord(r.localId);
                          }
                        },
                      ),
                    ],
                  ),
                ],
              ),
            ),
        ],
        if (pending.isNotEmpty) ...[
          Padding(
            padding: const EdgeInsets.only(top: 4, bottom: 6),
            child: Text(
              l10n.syncQueuePendingSection,
              style: Theme.of(context).textTheme.titleSmall,
            ),
          ),
          for (final r in pending)
            BumiCard(
              accentColor: context.colors.warning,
              padding: const EdgeInsets.all(14),
              child: Row(
                children: [
                  const IconBadge(
                    Icons.cloud_upload_outlined,
                    tone: Tone.warning,
                    size: 38,
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          _label(l10n, r.recordType),
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        Text(
                          r.lastError?.isNotEmpty == true
                              ? _localizeSyncMessage(l10n, r.lastError!)
                              : l10n.syncRetryHint,
                          style: TextStyle(
                            color: context.colors.muted,
                            fontSize: 12,
                          ),
                        ),
                      ],
                    ),
                  ),
                  if (r.retryCount >= 1) ...[
                    const SizedBox(width: 8),
                    SecondaryButton(
                      label: l10n.syncDiscard,
                      danger: true,
                      onPressed: () async {
                        if (await confirmDiscard(context, kind: _label(l10n, r.recordType), at: r.createdAt)) {
                          await controller.discardRecord(r.localId);
                        }
                      },
                    ),
                  ],
                ],
              ),
            ),
        ],
        if (photos.isNotEmpty) ...[
          Padding(
            padding: const EdgeInsets.only(top: 4, bottom: 6),
            child: Text(
              l10n.syncQueuePhotosSection,
              style: Theme.of(context).textTheme.titleSmall,
            ),
          ),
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
                    size: 38,
                  ),
                  const SizedBox(width: 10),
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
                            _localizePhotoError(l10n, a.lastError!),
                            style: TextStyle(
                              color: context.colors.secondary,
                              fontSize: 12,
                            ),
                          ),
                        ],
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
        const SizedBox(height: 8),
        PrimaryButton(
          label: l10n.syncNow,
          icon: Icons.sync,
          onPressed: controller.syncNow,
        ),
        const SizedBox(height: AppSpace.section),
        Text(l10n.sentTodayTitle, style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 6),
        if (sent.isEmpty)
          Text(l10n.sentTodayEmpty, style: TextStyle(color: context.colors.muted)),
        for (final r in sent)
          ListTile(
            contentPadding: EdgeInsets.zero,
            minTileHeight: 48,
            title: Text(_sentLabel(l10n, r)),
            subtitle: Text(
              [
                ?_target(r, work),
                MaterialLocalizations.of(context).formatTimeOfDay(
                  TimeOfDay.fromDateTime(r.lastSyncedAt!.toLocal()),
                  alwaysUse24HourFormat: true,
                ),
              ].join(' · '),
              style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
            ),
            trailing: StatusChip(label: l10n.sentSynced, tone: Tone.ok, icon: Icons.check),
          ),
      ],
    );
  }
}
