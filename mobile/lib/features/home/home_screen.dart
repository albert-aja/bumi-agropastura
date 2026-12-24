import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/kpi_card.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/app_card.dart';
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
      return EmptyState(icon: Icons.lock_outline, message: l10n.farmNoAccess);
    }

    final mine = myWork(
      ref.watch(fieldWorkProvider).orders,
      state.userId,
      DateTime.now(),
    );
    const side = EdgeInsets.symmetric(horizontal: AppSpace.screen);

    return ListView(
      padding: const EdgeInsets.only(bottom: AppSpace.screen),
      children: [
        Container(
          padding: const EdgeInsets.fromLTRB(AppSpace.screen, 8, AppSpace.screen, 52),
          decoration: const BoxDecoration(
            color: AppColors.side,
            borderRadius: BorderRadius.vertical(bottom: Radius.circular(30)),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                l10n.homeGreeting,
                style: Theme.of(context).textTheme.headlineSmall?.copyWith(color: AppColors.card),
              ),
              Text(
                '${farm.name} • ${_roleLabel(l10n, farm.role)}',
                style: const TextStyle(color: AppColors.track),
              ),
            ],
          ),
        ),
        Transform.translate(
          offset: const Offset(0, -38),
          child: Padding(
            padding: side,
            child: KpiCard(
              items: [
                (label: l10n.homePendingQueue, value: state.queuedCount, tone: Tone.neutral),
                (
                  label: l10n.homeConflicts,
                  value: state.conflictCount,
                  tone: state.conflictCount > 0 ? Tone.critical : Tone.neutral,
                ),
                (
                  label: l10n.homeOpenAlerts,
                  value: state.alerts.length,
                  tone: state.alerts.isNotEmpty ? Tone.warning : Tone.neutral,
                ),
                (label: l10n.homeZonesCount, value: state.zonesCount, tone: Tone.neutral),
              ],
            ),
          ),
        ),
        Padding(
          padding: side,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (state.authRefreshRequired)
                ErrorBanner(message: l10n.homeAuthPauseBanner, tone: Tone.warning, icon: Icons.lock_clock),
              SectionHeader(l10n.myWorkTitle, actionLabel: l10n.seeAll, onAction: () => context.go('/tasks')),
              if (mine.isEmpty) AppCard(child: Text(l10n.myWorkEmpty)),
              ...mine.map(WorkOrderTile.new),
              SectionHeader(l10n.homeRecentAlerts, actionLabel: l10n.seeAll, onAction: () => context.go('/alerts')),
              if (state.alerts.isEmpty)
                AppCard(child: Text(l10n.homeNoAlerts))
              else
                ...state.alerts.take(3).map(
                  (a) => ListRowCard(
                    icon: Icons.warning_amber_rounded,
                    title: a.code,
                    subtitle: a.message,
                    onTap: () => context.go('/alerts'),
                  ),
                ),
            ],
          ),
        ),
      ],
    );
  }
}
