import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';
import '../work/work_models.dart';

class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  String _roleLabel(AppLocalizations l10n, String role) => switch (role) {
    'owner' => l10n.roleOwner,
    'manager' => l10n.roleManager,
    'supervisor' => l10n.roleSupervisor,
    _ => l10n.roleFieldOperator,
  };

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final farm = state.activeFarm;

    if (farm == null) {
      return Center(child: Text(l10n.farmNoAccess));
    }

    final mine = myWork(
      ref.watch(fieldWorkProvider).orders,
      state.userId,
      DateTime.now(),
    );

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        if (state.authRefreshRequired)
          Card(
            color: const Color(0xFFFFF7ED),
            child: ListTile(
              leading: const Icon(Icons.lock_clock, color: Color(0xFF9A3412)),
              title: Text(l10n.homeAuthPauseBanner),
            ),
          ),
        Text(
          l10n.homeGreeting,
          style: Theme.of(context).textTheme.headlineSmall?.copyWith(
            fontWeight: FontWeight.w800,
          ),
        ),
        const SizedBox(height: 4),
        Text('${farm.name} • ${_roleLabel(l10n, farm.role)}'),
        const SizedBox(height: 16),
        Text(
          l10n.myWorkTitle,
          style: Theme.of(context).textTheme.titleMedium?.copyWith(
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 8),
        if (mine.isEmpty) Text(l10n.myWorkEmpty),
        ...mine.map(WorkOrderTile.new),
        const SizedBox(height: 16),
        Row(
          children: [
            _MetricCard(
              label: l10n.homePendingQueue,
              value: '${state.queuedCount}',
              color: const Color(0xFFB45309),
            ),
            const SizedBox(width: 8),
            _MetricCard(
              label: l10n.homeConflicts,
              value: '${state.conflictCount}',
              color: const Color(0xFFB91C1C),
            ),
          ],
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            _MetricCard(
              label: l10n.homeOpenAlerts,
              value: '${state.alerts.length}',
              color: const Color(0xFF9A3412),
            ),
            const SizedBox(width: 8),
            _MetricCard(
              label: l10n.homeZonesCount,
              value: '${state.zonesCount}',
              color: const Color(0xFF14532D),
            ),
          ],
        ),
        const SizedBox(height: 20),
        Text(
          l10n.homeQuickActions,
          style: Theme.of(context).textTheme.titleMedium?.copyWith(
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 8),
        FilledButton.icon(
          style: FilledButton.styleFrom(
            minimumSize: const Size.fromHeight(52),
            backgroundColor: const Color(0xFF14532D),
          ),
          onPressed: () => context.go('/field-ops'),
          icon: const Icon(Icons.add_task),
          label: Text(l10n.navFieldOps),
        ),
        const SizedBox(height: 20),
        Text(
          l10n.homeRecentAlerts,
          style: Theme.of(context).textTheme.titleMedium?.copyWith(
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 8),
        if (state.alerts.isEmpty)
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Text(l10n.homeNoAlerts),
            ),
          )
        else
          ...state.alerts.take(3).map(
            (a) => Card(
              child: ListTile(
                leading: const Icon(Icons.warning_amber_rounded),
                title: Text(a.code),
                subtitle: Text(a.message),
                onTap: () => context.go('/alerts'),
              ),
            ),
          ),
      ],
    );
  }
}

class _MetricCard extends StatelessWidget {
  const _MetricCard({
    required this.label,
    required this.value,
    required this.color,
  });

  final String label;
  final String value;
  final Color color;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              value,
              style: Theme.of(context).textTheme.headlineMedium?.copyWith(
                fontWeight: FontWeight.w900,
                color: color,
              ),
            ),
            const SizedBox(height: 4),
            Text(label),
          ],
        ),
      ),
    ),
  );
}
