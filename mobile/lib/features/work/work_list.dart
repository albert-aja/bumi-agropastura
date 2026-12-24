import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import 'work_models.dart';

String workStatusLabel(AppLocalizations l10n, String status) =>
    switch (status) {
      'in_progress' => l10n.workStatusInProgress,
      'completed' => l10n.workStatusCompleted,
      'cancelled' => l10n.workStatusCancelled,
      _ => l10n.workStatusAssigned,
    };

String shortDate(BuildContext context, DateTime d) =>
    MaterialLocalizations.of(context).formatShortDate(d);

class WorkOrderTile extends StatelessWidget {
  const WorkOrderTile(this.order, {super.key});

  final WorkOrder order;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final overdue = order.isOverdue(DateTime.now());
    final status = switch (order.status) {
      'in_progress' => Tone.warning,
      'completed' => Tone.ok,
      _ => Tone.neutral,
    };
    return AppCard(
      onTap: () => context.push('/work/${order.id}'),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          IconBadge(
            order.status == 'completed'
                ? Icons.check
                : Icons.assignment_outlined,
            tone: overdue
                ? Tone.critical
                : status == Tone.neutral
                ? Tone.info
                : status,
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  order.title,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                if (order.dueDate != null)
                  Text(
                    l10n.workDue(shortDate(context, order.dueDate!)),
                    style: const TextStyle(color: AppColors.muted),
                  ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: [
                    StatusChip(
                      label: workStatusLabel(l10n, order.status),
                      tone: status,
                    ),
                    if (overdue)
                      StatusChip(label: l10n.workOverdue, tone: Tone.critical),
                    if (order.priority == 'high')
                      StatusChip(
                        label: l10n.workPriorityHigh,
                        tone: Tone.critical,
                      ),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
