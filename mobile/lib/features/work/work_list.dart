import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import 'field_work_controller.dart';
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

class WorkOrderTile extends ConsumerWidget {
  const WorkOrderTile(this.order, {super.key});

  final WorkOrder order;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final overdue = order.isOverdue(DateTime.now());
    final statusTone = switch (order.status) {
      'in_progress' => Tone.warning,
      'completed' => Tone.ok,
      _ => Tone.neutral,
    };
    final accent = overdue
        ? context.colors.critical
        : order.status == 'in_progress'
        ? context.colors.warning
        : order.status == 'completed'
        ? context.colors.ok
        : context.colors.sage;
    final zoneName = order.zoneId == null
        ? null
        : ref
                  .watch(fieldWorkProvider.select((s) => s.zones))
                  .where((z) => z['id'] == order.zoneId)
                  .firstOrNull?['name']
              as String?;

    return BumiCard(
      accentColor: accent,
      onTap: () => context.push('/work/${order.id}'),
      padding: const EdgeInsets.all(14),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  order.title,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                if (order.dueDate != null) ...[
                  const SizedBox(height: 2),
                  Text(
                    l10n.workDue(shortDate(context, order.dueDate!)),
                    style: TextStyle(
                      color: context.colors.secondary,
                      fontSize: 13,
                    ),
                  ),
                ],
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: [
                    BumiStatusBadge(
                      label: workStatusLabel(l10n, order.status),
                      tone: statusTone,
                      showDot: true,
                    ),
                    if (zoneName != null && zoneName.isNotEmpty)
                      BumiStatusBadge(
                        label: zoneName,
                        tone: Tone.brand,
                        icon: Icons.grid_view_outlined,
                      ),
                    if (overdue)
                      BumiStatusBadge(
                        label: l10n.workOverdue,
                        tone: Tone.critical,
                      ),
                    if (order.priority == 'high')
                      BumiStatusBadge(
                        label: l10n.workPriorityHigh,
                        tone: Tone.critical,
                      ),
                  ],
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          Icon(
            order.status == 'completed'
                ? Icons.check_circle
                : Icons.chevron_right,
            color: order.status == 'completed'
                ? context.colors.ok
                : context.colors.muted,
          ),
        ],
      ),
    );
  }
}
