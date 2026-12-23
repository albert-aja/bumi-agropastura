import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';

/// All work orders of the active farm, open ones first.
class TasksScreen extends ConsumerWidget {
  const TasksScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final orders = ref.watch(fieldWorkProvider).orders;
    final sorted = [...orders.where((o) => o.isOpen), ...orders.where((o) => !o.isOpen)];

    return RefreshIndicator(
      onRefresh: () => ref.read(fieldWorkProvider.notifier).sync(),
      child: ListView(
        padding: const EdgeInsets.all(16),
        physics: const AlwaysScrollableScrollPhysics(),
        children: [
          Text(
            l10n.tasksTitle,
            style: Theme.of(context).textTheme.headlineSmall?.copyWith(
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 12),
          if (sorted.isEmpty) Text(l10n.tasksEmpty),
          ...sorted.map(WorkOrderTile.new),
        ],
      ),
    );
  }
}
