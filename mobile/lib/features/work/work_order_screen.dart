import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_work_controller.dart';
import 'work_list.dart';

class WorkOrderScreen extends ConsumerStatefulWidget {
  const WorkOrderScreen({super.key, required this.orderId});

  final String orderId;

  @override
  ConsumerState<WorkOrderScreen> createState() => _WorkOrderScreenState();
}

class _WorkOrderScreenState extends ConsumerState<WorkOrderScreen> {
  final _note = TextEditingController();
  bool _busy = false;

  @override
  void dispose() {
    _note.dispose();
    super.dispose();
  }

  /// Queues one action (ignoring double taps), then tries to sync in the background.
  Future<void> _run(Future<void> Function(FieldWorkController c) action) async {
    if (_busy) return;
    setState(() => _busy = true);
    final controller = ref.read(fieldWorkProvider.notifier);
    try {
      await action(controller);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
    controller.sync();
  }

  Future<void> _addPhoto() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    try {
      final photo = await ref.read(photoCaptureProvider)();
      if (photo == null) return;
      await _run((c) => c.queuePhoto('work_order', widget.orderId, photo));
    } catch (_) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.photoFailed)));
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final userId = ref.watch(sessionControllerProvider.select((s) => s.userId));
    final role = ref.watch(sessionControllerProvider.select((s) => s.activeFarm));
    final order = work.order(widget.orderId);

    if (order == null) {
      return Scaffold(
        appBar: AppBar(title: Text(l10n.workDetailTitle)),
        body: EmptyState(icon: Icons.search_off, message: l10n.workNotFound),
      );
    }

    final allowed = order.isMine(userId) || (role?.isSupervisorOrAbove ?? false);
    final editable = allowed && order.status == 'in_progress';
    final photos = work.photosFor(order.id);

    return Scaffold(
      appBar: AppBar(title: Text(l10n.workDetailTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          Text(order.title, style: Theme.of(context).textTheme.headlineSmall),
          const SizedBox(height: 4),
          const SizedBox(height: 8),
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: [
              StatusChip(
                label: workStatusLabel(l10n, order.status),
                tone: order.status == 'in_progress'
                    ? Tone.warning
                    : order.status == 'completed'
                    ? Tone.ok
                    : Tone.neutral,
              ),
              if (order.priority == 'high') StatusChip(label: l10n.workPriorityHigh, tone: Tone.critical),
            ],
          ),
          const SizedBox(height: 8),
          if (order.startedAt != null)
            Text(l10n.workStartedAt(_time(context, order.startedAt!))),
          if (order.completedAt != null)
            Text(l10n.workCompletedAt(_time(context, order.completedAt!))),
          if (order.description != null) ...[
            const SizedBox(height: 12),
            Text(order.description!),
          ],
          if (!allowed) ...[const SizedBox(height: 12), Text(l10n.workNotYours)],
          if (order.checklist.isNotEmpty) ...[
            const SizedBox(height: 16),
            Text(l10n.workChecklist, style: Theme.of(context).textTheme.titleMedium),
            AppCard(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Column(
                children: [
                  for (final item in order.checklist)
                    CheckboxListTile(
                      value: item.done,
                      title: Text(item.label),
                      subtitle: item.required ? null : Text(l10n.workOptional),
                      controlAffinity: ListTileControlAffinity.leading,
                      onChanged: editable && !_busy
                          ? (v) => _run((c) => c.setItem(order.id, item.id, v ?? false))
                          : null,
                    ),
                ],
              ),
            ),
          ],
          if (editable) ...[
            const SizedBox(height: AppSpace.gap),
            TextField(
              controller: _note,
              maxLength: 2000,
              maxLines: 3,
              decoration: InputDecoration(labelText: l10n.workNoteLabel),
            ),
          ],
          if (allowed) ...[
            const SizedBox(height: 12),
            SecondaryButton(
              label: l10n.photoAdd,
              icon: Icons.photo_camera_outlined,
              onPressed: _busy ? null : _addPhoto,
            ),
          ],
          if (photos > 0) Text(l10n.photoQueued(photos)),
          const SizedBox(height: 8),
          SecondaryButton(
            label: l10n.actionIssueReport,
            icon: Icons.report_problem_outlined,
            onPressed: () => context.push('/report?kind=report&workOrderId=${order.id}'),
          ),
        ],
      ),
      bottomNavigationBar: allowed && order.status == 'assigned'
          ? BottomActionBar(
              child: PrimaryButton(
                label: l10n.workStart,
                icon: Icons.play_arrow,
                onPressed: _busy ? null : () => _run((c) => c.start(order.id)),
              ),
            )
          : editable
          ? BottomActionBar(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (!order.requiredDone) Text(l10n.workRequiredOpen),
                  const SizedBox(height: 8),
                  PrimaryButton(
                    label: l10n.workComplete,
                    icon: Icons.check,
                    onPressed: order.requiredDone && !_busy
                        ? () => _run((c) => c.complete(order.id, _note.text))
                        : null,
                  ),
                ],
              ),
            )
          : null,
    );
  }

  String _time(BuildContext context, DateTime t) {
    final local = t.toLocal();
    final time = MaterialLocalizations.of(context)
        .formatTimeOfDay(TimeOfDay.fromDateTime(local), alwaysUse24HourFormat: true);
    return '${shortDate(context, local)} $time';
  }
}
