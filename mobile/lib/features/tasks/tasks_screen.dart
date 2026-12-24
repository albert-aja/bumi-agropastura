import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/states.dart';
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
        padding: const EdgeInsets.all(AppSpace.screen),
        physics: const AlwaysScrollableScrollPhysics(),
        children: [
          PageTitle(l10n.tasksTitle),
        if (sorted.isEmpty) EmptyState(icon: Icons.checklist_outlined, message: l10n.tasksEmpty),
          ...sorted.map(WorkOrderTile.new),
        ],
      ),
    );
  }
}
