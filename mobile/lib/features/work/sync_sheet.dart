import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/db/local_database.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import 'conflict_compare.dart';
import 'field_work_controller.dart';

/// Refused changes, with the server's reason. The user decides; nothing is overwritten.
class SyncSheet extends ConsumerWidget {
  const SyncSheet({super.key});

  String _label(AppLocalizations l10n, String type) => switch (type) {
    'work_order_start' => l10n.syncItemStart,
    'work_order_checklist' => l10n.syncItemChecklist,
    'work_order_complete' => l10n.syncItemComplete,
    'field_report' => l10n.syncItemReport,
    'field_reading' => l10n.actionDailyReading,
    'irrigation_event' => l10n.actionActualIrrigation,
    'irrigation_plan' => l10n.actionIrrigationPlan,
    'crop_observation' => l10n.actionScouting,
    'harvest_report' => l10n.actionHarvest,
    'crop_treatment' => l10n.actionCropTreatment,
    'livestock_event' => l10n.fieldOpsLivestockSection,
    'equipment_log' => l10n.actionEquipment,
    consumptionType => l10n.actionConsumption,
    _ => type,
  };

  /// The sync engine prefixes its policy name; the user only needs the reason.
  String _reason(AppLocalizations l10n, SyncRecord r) {
    final detail = (r.conflictDetail ?? '').replaceFirst(RegExp(r'^\[\w+\] '), '');
    return detail == stockUnconfirmed ? l10n.stockUnconfirmed : detail;
  }

  /// Side by side: what was sent and what the server holds now.
  void _compare(BuildContext context, AppLocalizations l10n, SyncRecord r, FieldWorkState work) {
    Widget section(String title, List<(String, String)> rows) => Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(title, style: const TextStyle(fontWeight: FontWeight.w800)),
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
    final work = ref.watch(fieldWorkProvider);
    final controller = ref.read(fieldWorkProvider.notifier);
    final records = work.records.where((r) => r.syncStatus == 'conflict').toList();
    final photos = work.attachments.where((a) => a.status == 'rejected').toList();

    return ListView(
      shrinkWrap: true,
      padding: const EdgeInsets.fromLTRB(AppSpace.screen, 0, AppSpace.screen, AppSpace.screen),
      children: [
        PageTitle(l10n.syncTitle),
        if (records.isEmpty && photos.isEmpty)
          EmptyState(icon: Icons.cloud_done_outlined, message: l10n.syncNoProblems),
        for (final r in records)
          ListRowCard(
            title: _label(l10n, r.recordType),
            subtitle: _reason(l10n, r),
            onTap: () => _compare(context, l10n, r, work),
            trailing: SecondaryButton(
              label: l10n.syncDiscard,
              danger: true,
              onPressed: () => controller.discardRecord(r.localId),
            ),
          ),
        for (final a in photos)
          ListRowCard(
            icon: Icons.photo_camera_outlined,
            title: l10n.syncItemPhoto,
            subtitle: a.lastError ?? '',
            trailing: SecondaryButton(
              label: l10n.syncDiscard,
              danger: true,
              onPressed: () => controller.discardAttachment(a),
            ),
          ),
        const SizedBox(height: 8),
        PrimaryButton(label: l10n.syncNow, icon: Icons.sync, onPressed: controller.sync),
      ],
    );
  }
}
