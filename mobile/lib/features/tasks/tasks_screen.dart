import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_skeleton.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';

enum _TaskFilter { all, open, overdue, done }

/// All work orders of the active farm, filterable with open ones first.
class TasksScreen extends ConsumerStatefulWidget {
  const TasksScreen({super.key});

  @override
  ConsumerState<TasksScreen> createState() => _TasksScreenState();
}

class _TasksScreenState extends ConsumerState<TasksScreen> {
  _TaskFilter _filter = _TaskFilter.all;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final orders = ref.watch(fieldWorkProvider).orders;
    final lastSyncedAt = ref.watch(sessionControllerProvider).lastSyncedAt;
    final now = DateTime.now();
    final sorted = [
      ...orders.where((o) => o.isOpen),
      ...orders.where((o) => !o.isOpen),
    ];
    final openCount = orders.where((o) => o.isOpen).length;
    final overdueCount = orders.where((o) => o.isOverdue(now)).length;
    final doneCount = orders.where((o) => o.status == 'completed').length;

    final filtered = switch (_filter) {
      _TaskFilter.all => sorted,
      _TaskFilter.open => sorted.where((o) => o.isOpen).toList(),
      _TaskFilter.overdue => sorted.where((o) => o.isOverdue(now)).toList(),
      _TaskFilter.done =>
        sorted.where((o) => o.status == 'completed').toList(),
    };

    return RefreshIndicator(
      onRefresh: () => ref.read(fieldWorkProvider.notifier).sync(),
      child: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        physics: const AlwaysScrollableScrollPhysics(),
        children: [
          PageTitle(l10n.tasksTitle),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children: [
                for (final (f, label, count) in [
                  (_TaskFilter.all, l10n.tasksFilterAll, orders.length),
                  (_TaskFilter.open, l10n.tasksFilterOpen, openCount),
                  (_TaskFilter.overdue, l10n.tasksFilterOverdue, overdueCount),
                  (_TaskFilter.done, l10n.tasksFilterDone, doneCount),
                ]) ...[
                  ChoiceChip(
                    materialTapTargetSize: MaterialTapTargetSize.padded,
                    label: Text('$label ($count)'),
                    selected: _filter == f,
                    onSelected: (_) => setState(() => _filter = f),
                  ),
                  const SizedBox(width: 8),
                ],
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          if (lastSyncedAt == null && orders.isEmpty && ref.watch(sessionControllerProvider).isOnline && !ref.watch(sessionControllerProvider).syncFailed)
            BumiCardSkeletonList(label: l10n.uiLoading)
          else if (filtered.isEmpty)
            EmptyState(icon: Icons.checklist_outlined, message: l10n.tasksEmpty)
          else
            ...filtered.map(WorkOrderTile.new),
        ],
      ),
    );
  }
}
