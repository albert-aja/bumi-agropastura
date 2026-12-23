import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';

import '../../l10n/app_localizations.dart';
import 'work_models.dart';

String workStatusLabel(AppLocalizations l10n, String status) => switch (status) {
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
    return Card(
      child: ListTile(
        minVerticalPadding: 14,
        title: Text(order.title, style: const TextStyle(fontWeight: FontWeight.w700)),
        subtitle: Text(
          [
            workStatusLabel(l10n, order.status),
            if (order.dueDate != null) l10n.workDue(shortDate(context, order.dueDate!)),
            if (overdue) l10n.workOverdue,
            if (order.priority == 'high') l10n.workPriorityHigh,
          ].join(' · '),
          style: overdue ? const TextStyle(color: Color(0xFFB91C1C)) : null,
        ),
        trailing: const Icon(Icons.chevron_right),
        onTap: () => context.push('/work/${order.id}'),
      ),
    );
  }
}
