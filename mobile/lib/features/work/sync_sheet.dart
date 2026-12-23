import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/app_localizations.dart';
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
    'livestock_event' => l10n.fieldOpsLivestockSection,
    'equipment_log' => l10n.actionEquipment,
    _ => type,
  };

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final controller = ref.read(fieldWorkProvider.notifier);
    final records = work.records.where((r) => r.syncStatus == 'conflict').toList();
    final photos = work.attachments.where((a) => a.status == 'rejected').toList();

    return ListView(
      shrinkWrap: true,
      padding: const EdgeInsets.all(16),
      children: [
        Text(l10n.syncTitle, style: Theme.of(context).textTheme.titleLarge),
        if (records.isEmpty && photos.isEmpty) Text(l10n.syncNoProblems),
        for (final r in records)
          ListTile(
            title: Text(_label(l10n, r.recordType)),
            // the sync engine prefixes its policy name; the user only needs the reason
            subtitle: Text((r.conflictDetail ?? '').replaceFirst(RegExp(r'^\[\w+\] '), '')),
            trailing: TextButton(
              onPressed: () => controller.discardRecord(r.localId),
              child: Text(l10n.syncDiscard),
            ),
          ),
        for (final a in photos)
          ListTile(
            title: Text(l10n.syncItemPhoto),
            subtitle: Text(a.lastError ?? ''),
            trailing: TextButton(
              onPressed: () => controller.discardAttachment(a),
              child: Text(l10n.syncDiscard),
            ),
          ),
        const SizedBox(height: 8),
        FilledButton.icon(
          onPressed: controller.sync,
          icon: const Icon(Icons.sync),
          label: Text(l10n.syncNow),
        ),
      ],
    );
  }
}
